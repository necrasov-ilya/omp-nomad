package dev.nksv.omp

import org.json.JSONObject
import org.junit.Test
import java.io.ByteArrayOutputStream

class DeliveryTest {
 @Test fun queuedTurnsKeepSeparateDurationsInOneTask(){
  val chat=ThreadData(time=1_000L)
  val run=LiveRun(chat,1)
  check(run.finishTurn(Line("agent","Первый"),61_000L).took==60_000L)
  check(run.turnStartedAt==61_000L&&run.startedAt==1_000L)
  check(run.finishTurn(Line("agent","Следующий"),65_000L).took==4_000L)
 }

 @Test fun queuedInputCanBeOvertakenAndPreservesEarlierAnswer(){
  val inbox=Inbox()
  val queue=Input("Второй",listOf(Attachment("notes.txt")),Delivery.Queue)
  val steer=Input("Сначала",emptyList(),Delivery.Steer)
  for(input in listOf(queue,steer)){
   val frame=input.prepare(json("message" to input.text))
   check(frame.getString("id")==input.id)
   check(frame.getString("streamingBehavior")==if(input==queue)"followUp" else "steer")
   inbox.add(input,frame)
  }
  check(inbox.takeUser(json("content" to "Исходный"))==null)
  check(inbox.takeUser(JSONObject("""{"content":[{"type":"text","text":"Сначала"}]}"""))===steer)
  check(inbox.takeUser(json("content" to queue.text))===queue)
  check(inbox.takeUser(json("content" to queue.text))==null)
  val chat=ThreadData(lines=listOf(Line("user","Исходный"),Line("agent")))
  val next=chat.continueWith(Line("agent"),steer,Line("agent"))
  val answer=Line("agent","Сделал")
  val all=next.continueWith(answer,queue,Line("agent"))
  check(all.lines.map{it.who}==listOf("user","user","agent","user","agent"))
  check(all.lines[2]==answer&&all.lines[3].attachments==queue.files)
 }
 @Test fun onlyReleaseWithinTheTrackChoosesAMode(){
  check(deliveryAt(0f,0f)==null)
  check(deliveryAt(2f,56f)==Delivery.Steer)
  check(deliveryAt(-80f,112f)==Delivery.Queue)
  check(deliveryAt(-290f,112f)==null)
  check(deliveryAt(0f,195f)==null)
 }
 private class Replay(frames:String):Process(){
  val commands=ByteArrayOutputStream()
  private val stream=frames.trimIndent().byteInputStream()
  override fun getOutputStream()=commands
  override fun getInputStream()=stream
  override fun getErrorStream()="".byteInputStream()
  override fun waitFor()=0
  override fun exitValue()=0
  override fun destroy(){}
 }
 @Test fun sessionStaysOpenAcrossEarlySettleAndMultipleAcknowledgements(){
  val proc=Replay("""
   {"type":"ready"}
   {"type":"response","id":"turn","success":true}
   {"type":"agent_start"}
   {"type":"prompt_result","id":"turn","status":"completed","sessionSettled":true}
   {"type":"session_settled"}
   {"type":"response","id":"other","success":true}
   {"type":"response","id":"extra","success":true}
   {"type":"prompt_result","id":"other","status":"completed","sessionSettled":true}
   {"type":"message_end","message":{"role":"assistant"}}
   {"type":"prompt_result","id":"extra","status":"completed","sessionSettled":true}
   {"type":"response","id":"usage","success":true}
  """)
  val pipe=Pipe()
  val ids=mutableListOf<String>()
  fun push(id:String,mode:Delivery)=pipe.submit(json("type" to "prompt","id" to id,"streamingBehavior" to mode.wire,"message" to "Ещё"))
  check(!push("early",Delivery.Steer))
  pipe.run({proc},json("id" to "turn","type" to "prompt","message" to "А")){
   when(it.getString("type")){
    "agent_start"->{
     check(push("other",Delivery.Queue))
     check(!push("other",Delivery.Queue))
     check(push("extra",Delivery.Steer))
    }
    "response","prompt_result"->ids+=it.getString("id")
   }
  }
  check(ids==listOf("turn","other","extra","other","extra","usage"))
  check(!push("late",Delivery.Steer))
  val modes=proc.commands.toString("UTF-8").lineSequence().filter{it.contains("streamingBehavior")}
   .map{JSONObject(it).getString("streamingBehavior")}.toList()
  check(modes==listOf("followUp","steer"))
 }
 @Test fun lastResultOfSharedYieldBelongsToOriginalPrompt(){
  val proc=Replay("""
   {"type":"ready"}
   {"type":"agent_start"}
   {"type":"response","id":"extra","success":true}
   {"type":"prompt_result","id":"extra","status":"completed","sessionSettled":true}
   {"type":"prompt_result","id":"turn","status":"completed","sessionSettled":true}
   {"type":"session_settled"}
  """)
  val pipe=Pipe()
  val received=mutableListOf<String>()
  pipe.run({proc},json("id" to "turn","type" to "prompt","message" to "Шаг")){
   if(it.optString("type")=="agent_start")check(pipe.submit(json("id" to "extra")))
   if(it.optString("type")=="prompt_result")received+=it.getString("id")
  }
  check(received==listOf("extra","turn"))
 }
 @Test fun rejectionOfLastQueuedRequestDoesNotBlockShutdown(){
  val proc=Replay("""
   {"type":"ready"}
   {"type":"agent_start"}
   {"type":"session_settled"}
   {"type":"response","id":"late","success":false,"error":"closed"}
  """)
  val pipe=Pipe()
  var rejected=false
  pipe.run({proc},json("id" to "turn","type" to "prompt","message" to "Новая задача")){
   if(it.optString("type")=="agent_start")check(pipe.submit(json("id" to "late")))
   if(it.optString("id")=="late")rejected=!it.getBoolean("success")
  }
  check(rejected)
 }
}
