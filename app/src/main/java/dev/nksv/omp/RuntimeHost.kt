package dev.nksv.omp

import android.os.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** All mutable scheduling state is confined to the :runtime main thread.
 * Process IO and checkpoint IO use separate dispatchers. No UI object is
 * required to run an accepted task, service a prompt or finish a save. */
internal class RuntimeHost(
 private val vm:Pocket,
 private val scope:CoroutineScope,
 private val idle:()->Unit,
 private val changed:()->Unit
){
 private val sessions=linkedMapOf<String,Turn>()
 private val queue=ArrayDeque<Turn>()
 private var unlimited=false
 private val workers=RuntimeWorkers(vm.engine)
 private val disk=Dispatchers.IO.limitedParallelism(1)
 private val checkpoints=RuntimeCheckpoints(vm.ctx)
 // Cleanup is run once by the worker process, never by a recreated UI.
 private val orphanCleanup=scope.launch(disk){
  java.io.File(vm.ctx.noBackupFilesDir,"runtime/instances").listFiles().orEmpty()
   .filter{it.name.startsWith("turn-")}.forEach(::erase)
 }
 private var client:RuntimeLink?=null
 private val messenger=Messenger(Handler(Looper.getMainLooper()){message->
  val remote=message.obj as? ParcelFileDescriptor?:return@Handler true
  val old=client
  lateinit var next:RuntimeLink
  next=RuntimeLink(remote,{if(client===next)accept(it)},{
   if(client===next){client=null;vm.visible=false;changed()}
  })
  client=next
  old?.close()
  next.start()
  next.send(json("type" to "hello","tokens" to JSONArray(sessions.keys.toList())))
  sessions.values.forEach{it.publish(sync=true)}
  true
 })
 val binder:IBinder get()=messenger.binder
 fun trim()=workers.drop()
 fun close(){
  client?.close()
  sessions.values.forEach{it.run.stop()}
  workers.shutdown()
 }
 private var timer:Job?=null
 private fun drain(){
  timer?.cancel()
  var count=sessions.size-queue.size
  val limit=vm.ctx.runtimeCapacity(unlimited)
  if(limit<=1)trim()
  while(queue.isNotEmpty()){
   val next=if(count>=limit)queue.firstOrNull{it.run.stopping}?:break else queue.first()
   queue.remove(next)
   count++
   next.run.queued=false
   scope.launch{next.perform()}
  }
  if(queue.isNotEmpty())timer=scope.launch{delay(1500);drain()}
 }
 private fun reject(token:String,error:String,start:Boolean=false){
  client?.send(json("type" to "rejected","start" to start,"token" to token,"error" to error))
 }
 private fun accept(frame:JSONObject){
  val token=frame.optString("token")
  val task=sessions[token]
  when(frame.getString("type")){
   "visibility"->{
    Language.english=frame.getBoolean("english")
    vm.visible=frame.getBoolean("visible");vm.notificationRevision=frame.getInt("revision")
    if(vm.visible)sessions.values.forEach{it.publish(sync=true)}
    changed()
   }
   "mode"->{unlimited=frame.getBoolean("unlimited");drain()}
   "drop"->workers.drop(frame.optString("id").ifBlank{null})
   "start"->{
    if(task!=null){task.publish(sync=true);return}
    val id=frame.getString("id")
    if(id in vm.runs){
     reject(token,bi("Чат уже выполняет задачу","This chat already has a running task"),true)
     return
    }
    unlimited=frame.getBoolean("unlimited")
    val turn=Turn(frame)
    vm.runs[id]=turn.run
    sessions[token]=turn
    queue.addLast(turn)
    turn.publish(boundary=true)
    drain()
   }
   "stop"->if(task!=null){task.run.stop();task.publish();drain()}
   "answer"->task?.answer(frame)
   "input"->if(task!=null)task.submit(frame.input()) else reject(token,bi("Задача завершилась","Task finished"))
  }
 }

 private inner class Turn(val request:JSONObject){
  val data=request.getJSONObject("config")
  val config=runtimeConfig(data)
  val model=config.model
  val session=ThreadData(id=request.getString("id"),sharedFolder=request.getString("workspace"),
   time=request.getLong("started"),running=true)
  val run=LiveRun(session,request.getInt("slot"),model,request.getString("token")).apply{
   queued=true
   progress=bi("В очереди","Queued")
  }
  val origin=request.getString("origin")
  val row=Line("agent",id=request.getString("row"),model=model.name)
  private var previous=listOf<Line>()
  private var lastSave=0L
  private var lastLabel=""
  private var lastRequest:String?=null
  private var finished=false
  private var saveFailed=false

  // Capture immutable rows here, stringify them off the main thread.
  fun publish(boundary:Boolean=false,sync:Boolean=false):Job?{
   val now=SystemClock.elapsedRealtime()
   val rows=previous+(run.reply?:row)
   val waiting=run.waiting
   val pending=run.pending
   val label=run.progress
   val stopped=run.stopping
   val turn=run.turnStartedAt
   val done=finished
   if(lastLabel!=run.label||lastRequest!=pending?.optString("id")){
    lastLabel=run.label;lastRequest=pending?.optString("id");changed()
   }
   val save=boundary||done||now-lastSave>=2000L
   fun encode(includePending:Boolean)=json("type" to "state","token" to run.token,"id" to run.id,
    "origin" to origin,"slot" to run.slot,"progress" to label,"turn" to turn,
    "model" to data.getJSONArray("model"),"rows" to JSONArray(rows.map{it.asJson()}),
    "pending" to pending?.takeIf{includePending},"finished" to done,"stopped" to stopped,
    "waiting" to JSONArray(waiting.map{it.frame()}))
   if(!done&&(vm.visible||sync||save||pending!=null))client?.send{encode(true)}
   if(!save)return null
   lastSave=now
   return scope.launch(disk){
    saveFailed=runCatching{checkpoints.write(encode(false))}.isFailure
   }
  }

  fun answer(frame:JSONObject){
   if(run.pending?.optString("id")!=frame.optString("id"))return
   run.advance();publish(sync=true)
   scope.launch(Dispatchers.IO){
    runCatching{run.pipe.write(frame.getJSONObject("reply"))}.onFailure{run.pipe.cancel()}
   }
  }
  fun submit(input:Input){
   scope.launch{
    val success=runCatching{
     run.pipe.awaitInput()&&withContext(Dispatchers.IO){
      val prompt=input.prepare(vm.makePrompt(input.text.trim(),input.files,model,vm.engine.folder(run.workspace)))
      run.inbox.add(input,prompt)
      run.pipe.submit(prompt)
     }
    }.getOrDefault(false)
    if(!success){
     run.inbox.remove(input.id)
     reject(run.token,bi("Сообщение осталось в черновике","Message kept in drafts"))
    }
   }
  }

  suspend fun perform(){
   val thinking=data.getBoolean("thinking")
   var state=Collector(row,thinking)
   val keys=config.keys.values
   var err=""
   try{
    orphanCleanup.join()
    if(run.stopping)return
    run.progress=bi("Запускаю","Starting")
    publish()
    withContext(Dispatchers.IO){
     val text=request.getString("text")
     val files=request.getJSONArray("files").readFiles()
     val prompt=agentRequest(text,files,vm.makePrompt(text,files,model,vm.engine.folder(run.workspace),request.getBoolean("delegate")))
     var last=0L
     workers.exchange(run,data,config,prompt){frame->
      val type=frame.optString("type")
      val id=frame.optString("id")
      if(type=="response"&&id!="turn"&&id!="usage"){
       val input=run.inbox.find(id)?:return@exchange
       if(frame.optBoolean("success")&&frame.optJSONObject("data")?.optBoolean("agentInvoked",true)!=false){
        scope.launch{run.waiting=run.waiting+input;publish(boundary=true)}
       }else{
        run.inbox.remove(id)
        val reason=keys.fold(frame.optString("error",bi("OMP не принял сообщение","OMP rejected the message")).take(300)){msg,key->msg.sanitize(key)}
        scope.launch{reject(run.token,runErrorMessage(reason))}
       }
       return@exchange
      }
      if(type=="message_start"){
       val message=frame.optJSONObject("message")
       if(message?.optString("role")=="user"){
        val input=run.inbox.takeUser(message)
        if(input!=null){
         val prior=state.line.redact(keys)
         val next=Line("agent",model=model.name)
         state=Collector(next,thinking)
         scope.launch{
          run.waiting=run.waiting-input
          previous=ThreadData(lines=previous+prior).continueWith(run.finishTurn(prior),input,next).lines.dropLast(1)
          run.reply=next;publish(boundary=true)
         }
        }
       }
      }
      if(type=="extension_ui_request"){
       when(frame.optString("method")){
        "select","confirm","editor","input","form","cancel"->scope.launch{run.receive(frame);publish(sync=true)}
        "setStatus","setTitle","notify","setWidget","set_editor_text"->Unit
        else->run.pipe.write(json("type" to "extension_ui_response","id" to frame.optString("id"),"cancelled" to true))
       }
      }
      state.take(frame)
      val now=SystemClock.uptimeMillis()
      if(now-last>=55||type.startsWith("subagent_")||type=="tool_execution_start"||type=="tool_execution_end"||type=="message_end"||
       type=="agent_start"||type=="auto_retry_start"||type=="response"){
       last=now
       val reply=state.line.redact(keys)
       val progress=state.progress
       scope.launch{
        if(!run.stopping&&!finished){
         run.reply=reply;run.progress=progress
         publish(boundary=type=="message_end"||type=="tool_execution_end")
        }
       }
      }
     }
    }
   }catch(e:Exception){err=e.message?.take(900)?:bi("Нет ответа от OMP","No response from OMP")}
   finally{
    run.pipe.endInput()
    val stopped=run.pipe.stopped.get()
    val line=state.line
    val info=if(stopped)bi("Остановлено","Stopped") else runErrorMessage(err.ifBlank{state.failure},line.steps.isNotEmpty())
    run.reply=run.finishTurn(line).copy(note=info,
     steps=line.steps.map{if(it.phase=="run")it.copy(phase="interrupted")else it}).redact(keys)
    finished=true
    publish(boundary=true)?.join()
    sessions.remove(run.token);vm.runs.remove(run.id)
    val rows=previous+run.reply!!
    client?.send{
     json("type" to "state","token" to run.token,"id" to run.id,"origin" to origin,"slot" to run.slot,
      "progress" to run.progress,"turn" to run.turnStartedAt,"model" to data.getJSONArray("model"),
      "rows" to JSONArray(rows.map{it.asJson()}),"finished" to true,"stopped" to stopped,
      "waiting" to JSONArray(run.waiting.map{it.frame()}))
    }
    RunService.finished(vm.ctx,run.id,vm.visible,stopped,info.isNotBlank()||saveFailed)
    changed();drain()
    if(sessions.isEmpty())idle()
   }
  }
 }
}
