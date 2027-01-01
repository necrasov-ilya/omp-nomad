package dev.nksv.omp

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Reserve Android's low-memory watermark before budgeting guest processes.
 * Always admit the first job: low-RAM phones should not wait in an empty queue. */
internal fun runtimeCapacity(cores:Int,available:Long,threshold:Long,low:Boolean,unlimited:Boolean):Int {
 if(unlimited)return Int.MAX_VALUE
 if(low)return 1
 val budget=((available-threshold).coerceAtLeast(0)/(384L*1024*1024)).coerceAtMost(Int.MAX_VALUE.toLong())
 return minOf(maxOf(1,cores-1),budget.toInt().coerceAtLeast(1))
}

internal fun Context.memoryStatus()=ActivityManager.MemoryInfo().also{
 getSystemService(ActivityManager::class.java).getMemoryInfo(it)
}

internal fun Context.runtimeCapacity(unlimited:Boolean)=memoryStatus().let{mem->
 runtimeCapacity(Runtime.getRuntime().availableProcessors(),mem.availMem,mem.threshold,mem.lowMemory,unlimited)
}

// Snapshot the *effective* UI configuration. Android SharedPreferences is not
// coherent across processes. Credentials travel only over a private socket,
// never via startService extras, disk checkpoints or a notification.
internal fun Pocket.launchConfig(run:LiveRun,level:String,fast:Boolean):suspend ()->JSONObject{
 val model=checkNotNull(run.model)
 val vendor=vendor(model.source)
 val access=Access(editing,approval,advancedTools,nativeMemory,searchRoute())
 val project=active.projectId?.let{File(engine.workspace,it)}
 val options=features.optionsFor(run.workspace,editing,project)
 val base=server
 val ids=customIds
 val limits=customLimits
 val thinking=showThinking
 return {
  val stage=java.nio.file.Files.createTempDirectory(ctx.cacheDir.toPath(),"options-").toFile()
  try{
   val opts=options(stage).withSpeed(model,fast)
   json("model" to JSONArray(modelRows(listOf(model))),"level" to level,
    "keys" to JSONObject(sessionKeys(vendor,access.search,vault::read)),
    "base" to base,"ids" to JSONArray(ids),"context" to limits.contextWindow,"reply" to limits.maxTokens,
    "editing" to access.editing,"approval" to access.approval.name,"advanced" to access.advanced,
    "memory" to access.memory,"thinking" to thinking,
    "search" to access.search?.let{json("title" to it.title,"selector" to it.selector,"keyless" to it.keyless,
     "full" to it.full,"account" to it.account)},
    "opts" to File(stage,"pocket-features.yml").readText(),
    "args" to JSONArray(opts.args),"tools" to JSONArray(opts.tools))
  }finally{erase(stage)}
 }
}

internal fun runtimeConfig(data:JSONObject):Connection {
 val model=data.getJSONArray("model").readModels().single()
 val search=data.optJSONObject("search")?.let{
  SearchRoute(it.getString("title"),it.getString("selector"),it.getBoolean("keyless"),
   full=it.getBoolean("full"),account=it.optString("account").ifBlank{null})
 }
 val keys=data.getJSONObject("keys")
 return Connection(vendor(model.source),model,data.getString("level"),keys.keys().asSequence().associateWith{keys.getString(it)},
  Access(data.getBoolean("editing"),Approval.valueOf(data.getString("approval")),
   data.getBoolean("advanced"),data.getBoolean("memory"),search),
  data.getString("base"),data.getJSONArray("ids").texts(),
  AgentOptions(data.getJSONArray("args").texts(),data.getJSONArray("tools").texts()),
  ServerLimits(data.getInt("context"),data.getInt("reply")))
}

/** Never share a live OMP across chats, work directories, policies or accounts.
 * A settled worker retains its DNS callback and private guest home until eviction. */
internal class RuntimeWorkers(private val engine:PocketRuntime){
 private val cleanup=CoroutineScope(SupervisorJob()+Dispatchers.IO)
 private class Worker(val signature:ByteArray,val home:PocketRuntime.RunHome,val rpc:RpcWorker){
  fun close(){try{rpc.close()}finally{home.close()}}
 }
 private val idle=linkedMapOf<String,Worker>()
 @Volatile private var closed=false
 private fun retire(worker:Worker){cleanup.launch{worker.close()}}
 @Synchronized fun drop(chat:String?=null){
  if(chat!=null)idle.remove(chat)?.let(::retire) else{
   idle.values.forEach(::retire)
   idle.clear()
  }
 }
 @Synchronized fun shutdown(){closed=true;drop()}
 @Synchronized private fun park(id:String,w:Worker){
  if(closed||engine.ctx.runtimeCapacity(false)<=1){retire(w);return}
  while(idle.size>=2)drop(idle.keys.first())
  idle[id]=w
  cleanup.launch{
   delay(45_000)
   synchronized(this@RuntimeWorkers){if(idle[id]===w)drop(id)}
  }
 }
 private fun open(signature:ByteArray,run:LiveRun,c:Connection,opts:String):Worker{
  val home=engine.openRunHome()
  try{
   File(home.dir,"pocket-features.yml").writeText(opts)
   return Worker(signature,home,RpcWorker(engine.session(c,run.id,run.workspace,home.dir)))
  }catch(e:Throwable){home.close();throw e}
 }
 fun exchange(run:LiveRun,data:JSONObject,c:Connection,prompt:JSONObject,handler:(JSONObject)->Unit){
  if(run.stopping)return
  val revision=File(engine.ctx.noBackupFilesDir,"runtime/revision")
  val signature=MessageDigest.getInstance("SHA-256").digest(
   (run.workspace+"\n"+(if(revision.isFile)revision.readText() else "")+"\n"+data.toString()).toByteArray())
  // OAuth profiles can be edited in another process without changing launch flags.
  val reusable=sessionLogin(c.model,c.access.search)==null&&prompt.optString("type")=="prompt"&&
   !prompt.optString("message").startsWith('/')&&!c.access.enableMemory
  val old=synchronized(this){idle.remove(run.id)}
  val worker=if(old!=null&&reusable&&old.signature.contentEquals(signature)&&old.rpc.p.isAlive)old else{
   old?.close()
   open(signature,run,c,data.getString("opts"))
  }
  var keep=false
  try{
   keep=run.pipe.exchange(worker.rpc,prompt,reusable,handler)&&!run.stopping
  }finally{
   if(keep)park(run.id,worker) else worker.close()
  }
 }
}
