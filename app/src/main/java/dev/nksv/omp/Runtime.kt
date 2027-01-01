package dev.nksv.omp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred

data class Setup(
 private val name:String="",val percent:Int=0,val issue:UiText?=null,val ready:Boolean=false,
 val part:InstallPart=InstallPart.Environment,val bytesDone:Long=0,val bytesTotal:Long=0,val bytesPerSecond:Long=0,
 val step:UiText?=null
){
 val error get()=issue?.text.orEmpty()
 val label get()=when{
  issue!=null->bi("Установка приостановлена","Installation paused")
  ready->bi("Готово","Ready")
  step!=null->step.text
  part==InstallPart.Omp&&percent>=86->bi("Проверка OMP","Checking OMP")
  else->name
 }
 val active get()=!ready&&issue==null&&(step!=null||name.isNotBlank())
}

fun erase(dir:File){
 if(!Files.isSymbolicLink(dir.toPath()) && dir.isDirectory)dir.listFiles()?.forEach(::erase)
 dir.delete()
}

class PocketRuntime(val ctx:Context){
 private val parent=File(ctx.noBackupFilesDir,"runtime").apply{mkdirs()}
 internal val arch by lazy{GuestArch.select(BuildConfig.POCKET_ABI,android.os.Build.SUPPORTED_64_BIT_ABIS)}
 private val version by lazy{"${BuildConfig.ALPINE_VERSION}-$BUNDLED_OMP-${arch.abi}"}
 internal val root get()=File(parent,"linux-$version")
 internal val downloads=File(parent,"downloads")
 internal val toolCaches=File(ctx.noBackupFilesDir,"tools-cache")
 internal var packagesBusy by mutableStateOf(false)
 internal var installedTools by mutableStateOf<Set<ToolSet>>(emptySet())
 internal var packageIssue by mutableStateOf<UiText?>(null)
 internal val packageError get()=packageIssue?.text.orEmpty()
 internal fun canResume()=installed()||File(parent,"previous/.installed").isFile||File(parent,"installing").isFile
 private fun bumpRevision(){File(parent,"revision").writeText(uuid())}
 private val temp=File(ctx.cacheDir,"proot").apply{mkdirs()}
 private val instances=File(parent,"instances").apply{mkdirs()}
 val workspace=File(ctx.filesDir,"projects").apply{mkdirs()}
 val user=File(ctx.noBackupFilesDir,"home").apply{mkdirs()}
 val updates=RuntimeUpdates(::installOmp)
 private val bootVersion by lazy{OmpBinary(root).linkedVersion()?:BUNDLED_OMP}
 val ompVersion:String get()=updates.version?:bootVersion
 fun folder(id:String)=File(workspace,id).apply{mkdirs()}
 fun installed()=File(root,".installed").isFile&&File(root,"usr/local/bin/omp").length()>0
 internal fun imageDetails():Pair<String?,Long?>{
  val alpine=runCatching{
   val release=File(root,"etc/alpine-release")
   if(installed()&&safeProjectEntry(root,release)&&release.length() in 1..48L)
    release.readText().trim().takeIf{it.matches(Regex("""\d+\.\d+\.\d+"""))} else null
  }.getOrNull()
  val size=if(installed())storageSize(root) else null
  return alpine to size
 }
 @Synchronized fun prepare(force:Boolean,show:(Setup)->Unit){
  val stage=File(parent,"next")
  val old=File(parent,"previous")
  val marker=File(old,".installed")
  if(!root.exists() && marker.length()==version.length.toLong() && marker.readText()==version){
   check(old.renameTo(root)){bi("Не удалось восстановить предыдущую среду","Could not restore the previous environment")}
  }
  if(installed()&&!force){
   updates.reset(OmpBinary(root).recover())
   installedTools=installedToolsIn(root)
   File(parent,"installing").delete()
   show(Setup(percent=100,ready=true))
   return
  }
  File(parent,"installing").writeText(version)
  erase(stage)
  check(stage.mkdirs()){bi("Не удалось подготовить каталог Linux","Could not prepare the Linux folder")}
  try {
   downloadBase(stage,show){
    apk(stage,basePackages,true){label,progress->show(Setup(step=label,percent=5+progress,part=InstallPart.Packages))}
    File(stage,".base-packages").writeText(packageSizes(stage).keys.joinToString("\n"))
   }
   packageIssue=null
   val extras=toolProfile(ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE).getString("tool.profile",null).orEmpty())
   if(extras.isNotEmpty()){
    show(Setup(step=UiText("Дополнительные пакеты","Optional packages"),percent=94,part=InstallPart.Packages))
    try{apk(stage,extras.flatMap{it.names},true){label,progress->show(Setup(step=label,percent=94+progress/2,part=InstallPart.Packages))}}
    catch(e:Exception){packageIssue=installMessage(e,InstallPart.Packages)}
   }
   show(Setup(step=UiText("Проверка OMP и Git","Checking OMP and Git"),percent=97,part=InstallPart.Check))
   writeDNS(stage)
   val proc=launch(stage,user,listOf("/bin/sh","-ec","printf 'ok' > /tmp/health && test -r /tmp/health && git --version && omp --version"),emptyMap(),true)
   val log=StringBuffer()
   val read=thread(isDaemon=true){runCatching{ proc.inputStream.bufferedReader().useLines{lines->lines.forEach { log.append(it.take(500)).append('\n') }} }}
   if(!proc.waitFor(150,TimeUnit.SECONDS)){proc.destroyForcibly();error(bi("Время запуска OMP истекло","OMP startup timed out"))}
   read.join(2000)
   check(proc.exitValue()==0 && log.contains(BUNDLED_OMP) && log.contains("git version")){log.toString().takeLast(460).ifBlank{bi("Сбой запуска OMP. Код ","OMP failed to start with code ")+proc.exitValue()}}
   File(stage,".installed").writeText(version)
   erase(old)
   if(root.exists())check(root.renameTo(old))
   if(!stage.renameTo(root)){old.renameTo(root); error(bi("Не удалось активировать среду","Could not activate the environment"))}
   updates.reset(BUNDLED_OMP)
   installedTools=installedToolsIn(root)
   bumpRevision()
   File(parent,"installing").delete()
   erase(downloads)
   erase(old)
   parent.listFiles()?.filter{it.name.startsWith("linux-")&&it.name!=root.name}?.forEach(::erase)
   show(Setup(percent=100,ready=true))
  } catch(e:Exception){erase(stage);throw e}
 }
 private fun apk(where:File,names:List<String>,add:Boolean,show:(UiText,Int)->Unit={_,_->}){
  pkgScratch{scratch->
   val home=File(scratch,"home").also{check(it.mkdir())}
   val args=listOf("/usr/bin/env","-u","LD_LIBRARY_PATH","-u","PROOT_LOADER","-u","PROOT_TMP_DIR",
    "/sbin/apk","--no-network","--no-cache","--repositories-file","/work/repositories")
   installPackages(where,scratch,arch,names,add,show){command->
    runApk(launch(where,scratch,args+command,emptyMap(),true,home=home))
   }
  }
 }
 @Synchronized internal fun modifyTools(changes:Set<ToolSet>,add:Boolean){
  check(installed()&&changes.isNotEmpty())
  try{apk(root,changes.flatMap{it.names},add)}
  finally{
   bumpRevision()
   installedTools=installedToolsIn(root)
  }
 }
 @Synchronized private fun installOmp(release:OmpRelease,progress:(Int)->Unit){
  check(installed()){bi("Среда ещё не готова.","Environment is not ready yet.")}
  OmpBinary(root).install(release,progress){path->
   progress(100)
   val scratch=Files.createTempDirectory(ctx.cacheDir.toPath(),"omp-check-").toFile()
   try{
    val args=listOf("/usr/bin/env","-u","LD_LIBRARY_PATH","-u","PROOT_LOADER","-u","PROOT_TMP_DIR",path,"--version")
    val proc=launch(root,scratch,args,emptyMap(),home=scratch)
    try{
     proc.outputStream.close()
     check(proc.waitFor(120,TimeUnit.SECONDS)){bi("Новая версия OMP не запустилась за две минуты.","The new OMP version failed to start within two minutes.")}
     check(proc.exitValue()==0){bi("Новая версия OMP не запустилась. Код ${proc.exitValue()}.","The new OMP version exited with code ${proc.exitValue()}.")}
     val output=proc.inputStream
     val bytes=ByteArray(128)
     var count=0
     while(count<bytes.size){
      val n=output.read(bytes,count,bytes.size-count)
      if(n<0)break
      count+=n
     }
     check(count<bytes.size){bi("Не удалось прочитать версию OMP.","Could not read the OMP version.")}
     String(bytes,0,count,Charsets.UTF_8)
    }finally{
     if(proc.isAlive)proc.destroyForcibly()
     proc.errorStream.close()
     proc.inputStream.close()
    }
   }finally{erase(scratch)}
  }
  bumpRevision()
 }
 private fun dnsServers():List<InetAddress>{
  val cm=ctx.getSystemService(ConnectivityManager::class.java)
  return runCatching{cm.activeNetwork?.let{cm.getLinkProperties(it)?.dnsServers}}.getOrNull().orEmpty()
 }
 private fun writeDNS(where:File,servers:List<InetAddress> = dnsServers()){
  val file=File(where,"etc/resolv.conf")
  val text=servers.mapNotNull{it.hostAddress?.substringBefore('%')}.distinct().take(3).joinToString("\n",postfix="\n"){"nameserver $it"}
  // A native retry may resolve the provider during a handoff. Never expose a
  // truncated file or write through a link left at the guest-visible path.
  val tmp=File.createTempFile("resolver-",".tmp",file.parentFile)
  try{
   tmp.writeText(text)
   Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
  }finally{tmp.delete()}
 }
 private fun launch(where:File,work:File,args:List<String>,keys:Map<String,String>,merge:Boolean=false,home:File=user,login:LoginRoute?=null,binds:List<String> = emptyList()):Process{
  val lib=ctx.applicationInfo.nativeLibraryDir
  val cmd=mutableListOf("$lib/libproot.so","--kill-on-exit","--link2symlink","-0","-r",where.path,
    "-b","/dev","-b","/proc","-b","/sys","-b",home.path+":/home/pocket","-b",work.path+":/work","-w","/work")
  if(login!=null){
   // This is the one login selected for chat or explicitly chosen for web search.
   val agent=File(ctx.noBackupFilesDir,"accounts/${login.id}/agent").apply{mkdirs()}
   cmd.addAll(listOf("-b",agent.path+":/opt/pocket-agent"))
  }
  for(bind in binds){cmd.add("-b");cmd.add(bind)}
  cmd.addAll(args)
  val pb=ProcessBuilder(cmd).directory(ctx.filesDir).redirectErrorStream(merge)
  pb.environment().apply{
   clear()
   put("LD_LIBRARY_PATH",lib);put("PROOT_LOADER","$lib/libproot-loader.so");put("PROOT_TMP_DIR",temp.path)
   put("HOME","/home/pocket");put("USER","pocket");put("LANG","C.UTF-8");put("SHELL","/bin/bash")
   put("PATH","/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");put("TMPDIR","/tmp")
   put("TERM","dumb");put("NO_COLOR","1");put("PI_NO_DESKTOP_NOTIFY","1"); put("PI_DISABLE_WARM_PYTHON","1")
   if(login!=null)put("PI_CODING_AGENT_DIR","/opt/pocket-agent")
   put("TZ",java.util.TimeZone.getDefault().id);putAll(keys)
  }
  return pb.start()
 }
 private val rpc=listOf("/usr/bin/env","-u","LD_LIBRARY_PATH","-u","PROOT_LOADER","-u","PROOT_TMP_DIR","/usr/local/bin/omp",
  "--mode","rpc-ui","--no-title","--no-extensions","--no-lsp","--no-pty","--no-context-files","--no-rules","--no-skills")
 fun authProcess(route:LoginRoute):Process{
  check(installed()){bi("Среда ещё не готова","Environment is not ready yet")}
  writeDNS(root)
  val home=File(ctx.noBackupFilesDir,"accounts/${route.id}/home").apply{mkdirs()}
  val work=File(home,"empty").apply{mkdirs()}
  // OMP 19.8 exits before RPC ready on an empty profile without an explicit catalog
  // selector. This ephemeral process handles only login, logout and inventory, never prompts.
  return launch(root,work,rpc+listOf("--offline","--no-tools","--no-session","--model","openai/gpt-4o"),emptyMap(),home=home,login=route)
 }
 internal fun withRunHome(block:(File)->Unit)=openRunHome().use{block(it.dir)}
 internal class RunHome(val dir:File,val release:()->Unit):Closeable{
  override fun close()=release()
 }
 internal fun openRunHome():RunHome{
  val dir=Files.createTempDirectory(instances.toPath(),"turn-").toFile()
  try{
   File(dir,"etc").mkdirs()
   val initial=dnsServers()
   writeDNS(dir,initial)
   // Follow only Android's default network (including a VPN) while this process
   // lives. Let OMP retry the provider call in its existing tool context.
   val manager=ctx.getSystemService(ConnectivityManager::class.java)
   val callback=object:ConnectivityManager.NetworkCallback(){
    private var closed=false
    private var current=initial
    @Synchronized override fun onLinkPropertiesChanged(network:Network,properties:LinkProperties){
     val servers=properties.dnsServers
     if(closed||servers==current)return
     try{
      writeDNS(dir,servers)
      current=servers.toList()
     }catch(_:IOException){/* Keep the last complete file. */}
    }
    // A callback already queued by Android can arrive after unregister.
    @Synchronized fun close(){closed=true}
   }
   val watching=runCatching{manager.registerDefaultNetworkCallback(callback)}.isSuccess
   return RunHome(File(dir,"home").apply{mkdirs()}){
    callback.close()
    if(watching)runCatching{manager.unregisterNetworkCallback(callback)}
    erase(dir)
   }
  }catch(e:Throwable){erase(dir);throw e}
 }
 internal fun session(c:Connection,chatId:String,workspaceId:String,home:File):Process {
  check(installed()){bi("Среда ещё не готова","Environment is not ready yet")}
  val dir=home.parentFile!!
  val binds=mutableListOf<String>()
  fun persist(relative:String){
   val saved=File(user,relative).apply{mkdirs()}
   File(home,relative).mkdirs()
   binds.add("${saved.path}:/home/pocket/$relative")
  }
  // Match existing session paths inside Linux, without sharing policy, custom
  // endpoints, temporary files or resolv.conf between concurrent processes.
  binds.add("${dir.path}/etc/resolv.conf:/etc/resolv.conf")
  binds.add(File(dir,"tmp").apply{mkdirs()}.path+":/tmp")
  // Cache package artifacts per workspace; never share profile files or credentials.
  val cache=File(toolCaches,workspaceId)
  check(cache.mkdirs()||cache.isDirectory)
  check(cache.canonicalFile==File(toolCaches.canonicalFile,workspaceId)&&!Files.isSymbolicLink(toolCaches.toPath()))
  File(home,".cache/bivak").mkdirs()
  binds.add("${cache.path}:/home/pocket/.cache/bivak")
  persist("chats/$chatId")
  if(c.access.enableMemory)persist("memory/$workspaceId")
  val login=sessionLogin(c.model,c.access.search)
  c.providerConfig()?.let{provider->
   val config=File(home,".omp/agent/models.yml")
   config.parentFile!!.mkdirs()
   config.writeText(json("providers" to json(c.vendor.id to provider)).toString())
   // PI_CODING_AGENT_DIR supersedes ~/.omp/agent. Make the selected endpoint
   // visible there for this run only, without saving it in the login profile.
   if(login!=null)binds.add("${config.path}:/opt/pocket-agent/models.yml")
  }
  val access=c.access
  val policy=File(home,"approval.yml")
  val model=c.model.runtimeKey
  policy.writeText(access.overlay(workspaceId,model).toString())
  val args=rpc.toMutableList()
  args.addAll(access.search?.networkArgs?:SearchRoute.offlineArgs)
  args.addAll(listOf("--session-id",chatId,"--session-dir","/home/pocket/chats/$chatId","--model",model))
  // The restricted engine disables native memory. In memory mode also exclude every
  // discovered MCP server: an ephemeral unconfigured allowlist is scoped to this run.
  if(access.enableMemory)args.addAll(listOf("--only-mcp",uuid())) else args.add("--no-tools")
  args.addAll(c.options.args)
  args.addAll(listOf("--config","/home/pocket/approval.yml","--tools",access.tools(c.options.tools).joinToString(","),"--approval-mode",access.mode.mode))
  if(access.mode==Approval.Full)args.add("--auto-approve")
  if(c.level!="inherit")args.addAll(listOf("--thinking",c.level))
  return launch(root,folder(workspaceId),args,c.keys+mapOf("PIP_CACHE_DIR" to "/home/pocket/.cache/bivak/pip","npm_config_cache" to "/home/pocket/.cache/bivak/npm"),home=home,login=login,binds=binds)
 }
}

// Keep OMP's native model metadata and auth. Its 19.8.9 snapshot uses the
// older Together .xyz host and the NanoGPT website instead of the API host.
internal fun Connection.providerConfig():JSONObject?=when(vendor.id){
 "nanogpt"->json("baseUrl" to "https://api.nano-gpt.com/api/v1")
 "together"->json("baseUrl" to "https://api.together.ai/v1")
 customVendor.id->json("api" to "openai-completions","baseUrl" to base,"models" to limits.models(ids)).apply{
  if(customVendor.env in keys){put("apiKey",customVendor.env);put("authHeader",true)} else put("auth","none")
 }
 else->null
}

// One OpenAI-compatible endpoint can serve several model IDs.
data class ServerLimits(val contextWindow:Int=CustomContextWindow,val maxTokens:Int=8_192){
 init{require(maxTokens in 1 until contextWindow)}
 internal fun models(ids:List<String>)=JSONArray(ids.map{json("id" to it,"name" to it,
  "reasoning" to false,"contextWindow" to contextWindow,"maxTokens" to maxTokens)})
 companion object{
  fun parse(context:String?,reply:String?):ServerLimits?{
   val window=context?.trim()?.toIntOrNull()?:return null
   val answer=reply?.trim()?.toIntOrNull()?:return null
   return if(answer in 1 until window)ServerLimits(window,answer) else null
  }
 }
}

class Connection(val vendor:Vendor,val model:Model,val level:String,val keys:Map<String,String>,val access:Access,val base:String,val ids:List<String>,val options:AgentOptions,val limits:ServerLimits=ServerLimits())

// readLine() checks the limit too late for a very large tool result without a newline.
internal class RpcLines(private val input:Reader,private val limit:Int=1_100_000){
 private val buffer=CharArray(DEFAULT_BUFFER_SIZE)
 private var start=0
 private var end=0
 fun next():String?{
  if(end<0)return null
  var pending:StringBuilder?=null
  while(true){
   if(start==end){
    end=input.read(buffer);start=0
    if(end<0)return pending?.toString()
   }
   val from=start
   while(start<end&&buffer[start]!='\n')start++
   val size=start-from
   check(size<=limit-(pending?.length?:0)){bi("Слишком большой ответ OMP","OMP response too large")}
   if(start<end){
    start++
    return pending?.append(buffer,from,size)?.toString()?:String(buffer,from,size)
   }
   if(pending==null)pending=StringBuilder()
   pending.append(buffer,from,size)
  }
 }
}

// Keep the reader (including buffered bytes), stderr drain and stdin together
// across turns. Reopening readers would silently consume part of the next frame.
internal class RpcWorker(val p:Process):Closeable{
 val reader=RpcLines(p.inputStream.reader())
 val writer=p.outputStream.bufferedWriter()
 var ready=false
  val logs=StringBuffer()
  val errReader=thread(isDaemon=true){runCatching{
   p.errorStream.reader().use{stream->
    val block=CharArray(DEFAULT_BUFFER_SIZE)
    while(true){
     val n=stream.read(block)
     if(n<0)break
     if(logs.length<3072)logs.append(block,0,minOf(n,3072-logs.length))
    }
   }
  }}
 override fun close(){
  runCatching{writer.close()}
  if(p.isAlive&&!p.waitFor(3,TimeUnit.SECONDS))p.destroyForcibly().waitFor()
  runCatching{p.inputStream.close()}
  runCatching{p.errorStream.close()}
 }
}

class Pipe {
 @Volatile private var output:BufferedWriter?=null
 @Volatile private var process:Process?=null
 val stopped=AtomicBoolean(false)
 private val startedInput=CompletableDeferred<Boolean>()
 internal suspend fun awaitInput()=startedInput.await()
 internal fun endInput(){startedInput.complete(false)}
 private var accepting=false
 @Synchronized private fun allowInput(){
  accepting=true
  startedInput.complete(true)
 }
 private val outstanding=mutableSetOf<String>()
 // Register and write under the same lock used to close a settled session. A late
 // tap must either reach this process or stay in its draft, never start another run.
 @Synchronized internal fun submit(frame:JSONObject):Boolean{
  if(!accepting||stopped.get()||output==null)return false
  val id=frame.getString("id")
  if(!outstanding.add(id))return false
  try{write(frame)}catch(e:IOException){outstanding.remove(id);throw e}
  return true
 }
 @Synchronized private fun settle():Boolean{
  if(outstanding.isNotEmpty())return false
  accepting=false
  return true
 }
 @Synchronized fun write(obj:JSONObject){
  val w=output?:return
  w.write(obj.toString());w.newLine();w.flush()
 }
 fun cancel(){
  stopped.set(true)
  endInput()
  val p=process?:return
  thread(isDaemon=true){runCatching{write(json("type" to "abort","id" to "cancel"))}}
  thread(isDaemon=true){if(!p.waitFor(3,TimeUnit.SECONDS))p.destroyForcibly()}
 }
 fun run(start:()->Process,request:JSONObject,handler:(JSONObject)->Unit) {
  if(stopped.get())return
  RpcWorker(start()).use{exchange(it,request,false,handler)}
 }
 internal fun exchange(worker:RpcWorker,request:JSONObject,reuse:Boolean,handler:(JSONObject)->Unit):Boolean{
  val p=worker.p
  process=p
  var finished=false
  var sent=false
  val compact=request.optString("type")=="compact"
  // Named compaction modes acknowledge the slash command before the journal is saved.
  val slashCompact=request.optString("type")=="prompt"&&request.optString("message").takeWhile{!it.isWhitespace()&&it!=':'}=="/compact"
  var settled=false
  var primaryReturned=false
  var localAck=false
  var hasOutput=false
  var error=""
  val logs=worker.logs
  val errReader=worker.errReader
  var released=false
  var fenceTimer:Thread?=null
  val started=AtomicBoolean(false)
  val timer=thread(isDaemon=true){try{Thread.sleep(150000); if(!started.get())p.destroyForcibly()}catch(_:InterruptedException){}}
  try {
   val writer=worker.writer
   output=writer
   if(stopped.get()){p.destroyForcibly();return false}
   if(worker.ready){sent=true;write(request)}
   val barrier="settle-"+uuid()
   var draining=false
   val r=worker.reader
    while(true){
     val line=r.next()?:break
     val a=runCatching{JSONObject(line)}.getOrNull()?:continue
     val t=a.optString("type")
     // The last stats response may arrive after session_settled, while stdout drains.
     if(t=="response"&&a.optString("id")=="usage"){
      if(a.optBoolean("success"))handler(a)
      continue
     }
     if(draining){
      if(t=="response"&&a.optString("id")==barrier){
       // A command issued *after* settlement fences off trailing stats and
       // session_settled frames. Never replay a prompt after a broken fence.
       released=a.optBoolean("success")&&a.optJSONObject("data")?.optBoolean("isSettled")==true&&!stopped.get()
       break
      }
      continue
     }
     if(finished)continue
     when(t){
      "ready"->if(!sent){
       sent=true;worker.ready=true
       write(json("type" to "set_event_filter","id" to "stream","events" to JSONObject.NULL,"messageUpdates" to "delta"))
       write(json("type" to "set_subagent_subscription","id" to "agents","level" to "progress"))
       write(request)
      }
      "agent_start"->{
       settled=false
       if(!compact&&!slashCompact)allowInput()
       handler(a)
      }
      "response"->if(a.optString("id")=="turn"){
       started.set(true)
       if(!a.optBoolean("success")){error=a.optString("error",bi("OMP отклонил запрос","OMP rejected the request"));finished=true}
       else if(compact||a.optJSONObject("data")?.optBoolean("agentInvoked",true)==false) {
        localAck=true
        if(!slashCompact||hasOutput){handler(a);finished=true}
       }else if(!slashCompact)allowInput()
      }else{
       val id=a.optString("id")
       if(synchronized(this){id in outstanding}){
        handler(a)
        if(!a.optBoolean("success")||a.optJSONObject("data")?.optBoolean("agentInvoked",true)==false){
         synchronized(this){outstanding.remove(id)}
         if(settled)finished=settle()
        }
       }
      }
      "command_output"->{
       handler(a)
       hasOutput=true
       if(slashCompact&&localAck)finished=true
      }
      "session_settled"->if(sent&&(!reuse||primaryReturned)&&!compact&&!slashCompact){settled=true;finished=settle()}
      "prompt_result"->if(!compact&&!slashCompact){
       // A yield can precede OMP's automatic recovery. Settle the attempt with the collector.
       handler(a)
       val id=a.optString("id")
       if(id=="turn"||id.isEmpty())primaryReturned=true
       synchronized(this){outstanding.remove(id)}
       // All results of a shared yield can say settled. The original prompt is
       // often reported last, even when a follow-up was consumed last.
       settled=primaryReturned&&a.optBoolean("sessionSettled")
       if(settled)finished=settle()
      }
      else->handler(a)
     }
     if(!stopped.get()&&(t=="agent_start"||t=="auto_compaction_end"||
       t=="message_end"&&a.optJSONObject("message")?.optString("role")=="assistant"||
       finished&&localAck)){
      write(json("type" to "get_session_stats","id" to "usage"))
     }
     if(finished&&reuse&&!compact&&!slashCompact&&!localAck&&primaryReturned&&error.isBlank()&&!stopped.get()){
      draining=true
      fenceTimer=thread(isDaemon=true){
       try{Thread.sleep(5000);p.destroyForcibly()}catch(_:InterruptedException){}
      }
      write(json("type" to "get_state","id" to barrier))
      continue
     }
     if(finished){
      output=null
      runCatching {writer.close()}
      thread(isDaemon=true){if(!p.waitFor(35,TimeUnit.SECONDS))p.destroyForcibly()}
     }
    }
   if(released)return true
   if(draining)return false
   errReader.join(1000)
   if(!stopped.get()){
    if(error.isNotBlank())error(error)
    if(!finished || !p.waitFor(10,TimeUnit.SECONDS) || p.exitValue()!=0)
     error(logs.toString().takeLast(600).ifBlank{bi("Процесс OMP прервался до сохранения сессии","OMP stopped before saving the session")})
   }
  } finally{
   endInput()
   timer.interrupt();fenceTimer?.interrupt();output=null
   synchronized(this){accepting=false;outstanding.clear()}
   if(!released&&p.isAlive)p.destroyForcibly().waitFor()
   process=null
  }
  return false
 }
}
