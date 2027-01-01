package dev.nksv.omp

import androidx.compose.runtime.*
import org.json.JSONObject

internal fun nextSlot(runs:Collection<LiveRun>):Int {
 val used=runs.mapTo(HashSet()){it.slot}
 return (1..used.size+1).first{it !in used}
}

// Owned by the main thread. The RPC reader submits events to the originating run,
// never to whichever chat is on screen when the event gets delivered.
internal class LiveRun(chat:ThreadData,val slot:Int,val model:Model?=null,val token:String=uuid()){
 val id=chat.id
 val workspace=chat.workspaceId
 val startedAt=chat.time
 // A project send creates its chat screen after the first two rows exist.
 // Hand that screen the entry once, even if the run outlives the screen.
 var enteringReply:String?=null
 // Android times the whole task. The chat times each delivered turn separately.
 var turnStartedAt by mutableLongStateOf(startedAt);private set
 fun finishTurn(line:Line,now:Long=System.currentTimeMillis()):Line{
  val elapsed=(now-turnStartedAt).coerceAtLeast(0L)
  turnStartedAt=now
  return line.copy(took=elapsed)
 }
 // The UI owns only a mirror; the runtime owns stdin, approval order and cancellation.
 var dispatched=false
 var queued=false
 var runtimeStop:(()->Unit)?=null
 val runtimeOwned get()=runtimeStop!=null
 fun mirror(request:JSONObject?,turn:Long,stopped:Boolean){
  if(pending?.optString("id")!=request?.optString("id")){
   pending=request
   deferred=false
  }
  turnStartedAt=turn
  if(stopped)stopping=true
 }
 val pipe=Pipe()
 val inbox=Inbox()
 var submitting by mutableStateOf<Input?>(null)
 var waiting by mutableStateOf(listOf<Input>())
 var reply:Line?=null
 var checkpointAt:Long?=null
 var progress by mutableStateOf(bi("Запускаю","Starting"))
 private val queue=ArrayDeque<JSONObject>()
 var pending by mutableStateOf<JSONObject?>(null);private set
 var deferred by mutableStateOf(false)
 var stopping by mutableStateOf(false);private set
 val label get()=when{
  stopping->bi("Остановка…","Stopping…")
  pending!=null->bi("Нужен ответ","Input needed")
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
  runtimeStop?.invoke()?:pipe.cancel()
 }
}

// Every token replaces just the last line. Share a single immutable history
// across snapshots, without chaining lists or retaining previous replies.
internal class ReplyLines(val history:List<Line>,private val reply:Line):AbstractList<Line>(),RandomAccess{
 override val size get()=history.size+1
 override fun get(index:Int)=if(index==history.size)reply else history[index]
 override fun equals(other:Any?):Boolean{
  if(other is ReplyLines&&other.history===history)return reply==other.reply
  return super.equals(other)
 }
 override fun hashCode()=super.hashCode()
}

internal fun ThreadData.withReply(line:Line):ThreadData{
 require(lines.isNotEmpty())
 val history=(lines as? ReplyLines)?.history?:lines.dropLast(1)
 return copy(lines=ReplyLines(history,line))
}
