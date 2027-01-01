package dev.nksv.omp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.app.ActivityManager
import android.content.*
import android.os.*
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Binder transfers one end of a full-duplex socket to the non-exported
 * service. Large replies, project rules and follow-ups never go through
 * Binder's per-process transaction buffer. Disconnect closes the transport,
 * never the running task. A disconnected command is never replayed.
 */
internal class RuntimeLink(
 private val fd:ParcelFileDescriptor,
 private val receive:(JSONObject)->Unit,
 private val lost:()->Unit
){
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
 private val out=Channel<()->JSONObject>(64)
 fun send(frame:JSONObject)=send{frame}
 fun send(frame:()->JSONObject):Boolean{
  if(out.trySend(frame).isSuccess)return true
  close()
  return false
 }
 fun start(){
  val input=ParcelFileDescriptor.AutoCloseInputStream(fd.dup()).bufferedReader()
  val output=ParcelFileDescriptor.AutoCloseOutputStream(fd.dup()).bufferedWriter()
  scope.launch{
   try{input.use{
    while(isActive){
     val record=it.readLine()?:break
     val frame=JSONObject(record)
     withContext(Dispatchers.Main.immediate){receive(frame)}
    }
   }}catch(_:Exception){}finally{close()}
  }
  scope.launch{
   try{output.use{
    for(record in out){it.write(record().toString());it.newLine();it.flush()}
   }}catch(_:Exception){}finally{close()}
  }
 }
 @Synchronized fun close(){
  if(!out.close())return
  runCatching{Os.shutdown(fd.fileDescriptor,OsConstants.SHUT_RDWR)}
  runCatching{fd.close()}
  scope.cancel()
  Handler(Looper.getMainLooper()).post(lost)
 }
}

internal fun Input.frame()=json("text" to text,"files" to files.asFiles(),"mode" to mode.name,"id" to id)
internal fun JSONObject.input()=Input(getString("text"),getJSONArray("files").readFiles(),
 Delivery.valueOf(getString("mode")),getString("id"))

/** The UI is the only writer of message history. The runtime keeps a
 * separate, redacted replacement for the tail after a particular user row.
 * This makes acknowledgements idempotent and preserves title/pin edits. */
internal class RuntimeCheckpoints(ctx:Context){
 private val dir=File(ctx.noBackupFilesDir,"turns")
 private fun record(token:String)=AtomicFile(File(dir,java.util.UUID.fromString(token).toString()+".json"))
 fun write(frame:JSONObject){
  val file=record(frame.getString("token"))
  val stream=file.startWrite()
  try{stream.write(frame.toString().toByteArray());file.finishWrite(stream)}
  catch(e:Exception){file.failWrite(stream);throw e}
 }
 // AtomicFile.openRead() may remove an in-progress .new transaction.
 // Exclude all live writers before opening their files.
 fun read(active:Set<String>)=dir.listFiles().orEmpty().filter{it.extension=="json"&&it.nameWithoutExtension !in active}.mapNotNull{file->
  runCatching{JSONObject(String(record(file.nameWithoutExtension).readFully()))}.getOrNull()
 }
 fun remove(token:String)=record(token).delete()
}

internal fun ThreadData.applyRuntimeTail(origin:String,rows:List<Line>,live:Boolean):ThreadData?{
 val start=lines.indexOfLast{it.id==origin&&it.who=="user"}
 if(start<0||rows.lastOrNull()?.who!="agent")return null
 // A delayed checkpoint must not replace another user turn started since.
 val ids=rows.mapTo(hashSetOf()){it.id}
 if(lines.drop(start+1).any{it.who=="user"&&it.id !in ids})return null
 return copy(lines=lines.take(start+1)+rows,running=live)
}

internal class RuntimeClient(private val vm:Pocket):ServiceConnection{
 private val ctx=vm.ctx
 private var link:RuntimeLink?=null
 private val intent=Intent(ctx,RunService::class.java)
 private var bound=false
 private var ready=false
 private var generation=0L
 private var retry:Job?=null
 private var release:Job?=null
 fun whenIdle(){
  release?.cancel()
  release=vm.scope.launch{
   delay(60_000)
   if(bound&&!vm.busy)lost(retryConnection=false)
  }
 }
 private var pending=CompletableDeferred<Boolean>()
 private val checkpoints=RuntimeCheckpoints(ctx)
 var exitReason:String? by androidx.compose.runtime.mutableStateOf(null)
 fun bind(){
  if(bound)return
  bound=runCatching{ctx.bindService(intent,this,Context.BIND_AUTO_CREATE)}.getOrDefault(false)
  if(!bound)lost()
 }
 private fun lost(retryConnection:Boolean=true){
  val last=link
  link=null;ready=false
  generation++
  last?.close()
  pending.complete(false)
  pending=CompletableDeferred()
  if(bound)runCatching{ctx.unbindService(this)}
  bound=false
  retry?.cancel()
  if(!retryConnection)return
  retry=vm.scope.launch{
   delay(750)
   if(!bound&&(vm.visible||vm.runs.values.any{it.runtimeOwned}))bind()
  }
 }
 override fun onBindingDied(name:ComponentName)=lost()
 override fun onServiceDisconnected(name:ComponentName)=lost()
 override fun onNullBinding(name:ComponentName)=lost()
 override fun onServiceConnected(name:ComponentName,service:IBinder){
  val epoch=++generation
  link?.close()
  runCatching{
   val (local,remote)=ParcelFileDescriptor.createSocketPair()
   val client=RuntimeLink(local, {if(generation==epoch)receive(it)}, {if(generation==epoch)lost()})
   link=client
   remote.use{Messenger(service).send(Message.obtain(null,1,it))}
   client.start()
   visibility()
  }.onFailure{lost()}
 }
 fun visibility(){
  link?.send(json("type" to "visibility","visible" to vm.visible,"revision" to vm.notificationRevision,"english" to Language.english))
  if(vm.visible&&!bound&&vm.runs.values.any{it.runtimeOwned})bind()
 }
 fun mode(){link?.send(json("type" to "mode","unlimited" to vm.unlimitedRuns))}
 fun drop(id:String?=null){link?.send(json("type" to "drop","id" to id))}
 fun command(run:LiveRun,type:String,data:JSONObject=JSONObject()):Boolean{
  if(!ready||link?.send(data.put("type",type).put("token",run.token))!=true){
   vm.toast(bi("Связь со средой прервалась","Runtime connection lost"))
   return false
  }
  return true
 }
 fun attach(run:LiveRun){
  run.runtimeStop={command(run,"stop");Unit}
 }
 suspend fun launch(run:LiveRun,frame:JSONObject){
  bind()
  check(withTimeoutOrNull(7000){pending.await()}==true) {bi("Среда не отвечает","Runtime did not respond")}
  if(run.stopping)error(bi("Остановлено","Stopped"))
  check(command(run,"start",frame.put("unlimited",vm.unlimitedRuns)))
 }
 private fun receive(frame:JSONObject){
  when(frame.getString("type")){
   "hello"->{
    ready=true
    val running=frame.getJSONArray("tokens").texts().toSet()
    val missing=vm.runs.values.filter{it.runtimeOwned&&it.dispatched&&it.token !in running}
    val epoch=generation
    vm.scope.launch{
     val stale=withContext(Dispatchers.IO){checkpoints.read(running)}
     if(epoch!=generation)return@launch
     stale.forEach{
      if(!it.optBoolean("finished"))it.put("interrupted",true)
      update(it)
     }
     missing.filter{vm.runs[it.id]===it}.forEach{vm.interruptedRuntime(it)}
     pending.complete(true)
     if(running.isEmpty()&&!vm.busy)whenIdle()
     if(missing.isNotEmpty()||stale.any{it.optBoolean("interrupted")})exitReason=withContext(Dispatchers.IO){lastExit()}
    }
   }
   "state"->update(frame)
   "rejected"->vm.runs.values.find{it.token==frame.optString("token")}?.let{run->
    if(frame.optBoolean("start"))vm.interruptedRuntime(run)
    else run.submitting=null
    vm.toast(frame.getString("error"))
   }
  }
 }
 private fun lastExit():String?{
  if(Build.VERSION.SDK_INT<30)return null
  return runCatching{
   val exit=ctx.getSystemService(ActivityManager::class.java)
    .getHistoricalProcessExitReasons(ctx.packageName,0,20).firstOrNull{it.processName.endsWith(":runtime")}?:return null
   val reason=when(exit.reason){
    android.app.ApplicationExitInfo.REASON_LOW_MEMORY->bi("Недостаточно памяти","Low memory")
    android.app.ApplicationExitInfo.REASON_USER_REQUESTED->bi("Остановлено пользователем","Stopped by user")
    android.app.ApplicationExitInfo.REASON_ANR->bi("Среда не отвечала","Runtime unresponsive")
    android.app.ApplicationExitInfo.REASON_CRASH,android.app.ApplicationExitInfo.REASON_CRASH_NATIVE->bi("Сбой среды","Runtime crash")
    else->"Android · "+exit.reason
   }
   reason+" · "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(exit.timestamp))
  }.getOrNull()
 }
 private fun update(frame:JSONObject){
  val token=frame.getString("token")
  val id=frame.getString("id")
  val interrupted=frame.optBoolean("interrupted")
  val live=!interrupted&&!frame.optBoolean("finished")
  val chat=vm.chats.firstOrNull{it.id==id}
  val existing=vm.runs[id]
  if(chat==null||existing!=null&&existing.token!=token){
   if(!live)vm.scope.launch(Dispatchers.IO){checkpoints.remove(token)}
   return
  }
  val rows=frame.getJSONArray("rows").objects{Line.read(it,live)}
  val current=chat.applyRuntimeTail(frame.getString("origin"),rows,live)
  if(current==null){
   if(!live)vm.scope.launch(Dispatchers.IO){checkpoints.remove(token)}
   return
  }
  val run=existing?:LiveRun(current,frame.getInt("slot"),frame.getJSONArray("model").readModels().first(),token).also{
   attach(it);it.dispatched=true
   vm.runs[id]=it
  }
  val waiting=frame.getJSONArray("waiting").objects{it.input()}
  run.submitting?.let{input->
   if(rows.any{it.id==input.id}||waiting.any{it.id==input.id})vm.accepted(run,input)
  }
  run.waiting=waiting
  run.progress=frame.optString("progress")
  run.mirror(frame.optJSONObject("pending"),frame.getLong("turn"),frame.optBoolean("stopped"))
  run.reply=rows.last()
  vm.applyRuntime(current,run,live,interrupted){
   checkpoints.remove(token)
  }
 }
}
