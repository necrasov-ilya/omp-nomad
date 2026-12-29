package dev.nksv.omp

import androidx.compose.runtime.*
import org.json.JSONObject

internal const val RunLimit=3

// Owned by the main thread. The RPC reader submits events to the originating run,
// never to whichever chat is on screen when the event gets delivered.
internal class LiveRun(chat:ThreadData,val slot:Int){
 val id=chat.id
 val workspace=chat.workspaceId
 val startedAt=chat.time
 val token=uuid()
 val pipe=Pipe()
 var reply:Line?=null
 var progress by mutableStateOf("Запускаю OMP")
 private val queue=ArrayDeque<JSONObject>()
 var pending by mutableStateOf<JSONObject?>(null);private set
 var deferred by mutableStateOf(false)
 var stopping by mutableStateOf(false);private set
 val label get()=when{
  stopping->"Остановка…"
  pending!=null->"Нужен ответ"
  else->progress
 }
 fun receive(frame:JSONObject){
  if(stopping)return
  if(frame.optString("method")=="cancel"){
   val id=frame.optString("targetId")
   if(pending?.optString("id")==id)advance() else queue.removeAll{it.optString("id")==id}
  }else if(pending==null)pending=frame else queue.addLast(frame)
 }
 fun advance(){pending=queue.removeFirstOrNull();deferred=false}
 fun stop(){
  if(stopping)return
  stopping=true
  queue.clear();advance()
  pipe.cancel()
 }
}

internal fun ThreadData.withReply(line:Line)=copy(lines=lines.toMutableList().apply{set(lastIndex,line)})
