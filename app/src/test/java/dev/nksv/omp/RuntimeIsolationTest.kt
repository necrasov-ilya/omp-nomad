package dev.nksv.omp

import org.json.JSONObject
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream

class RuntimeIsolationTest {
 @Test fun autoReservesAndroidWatermarkAndUnlimitedRemovesTheCap(){
  val gib=1L shl 30
  check(runtimeCapacity(8,8*gib,gib,false,false)==7)
  check(runtimeCapacity(8,2*gib,gib,false,false)==2)
  check(runtimeCapacity(8,gib,gib,true,false)==1)
  check(runtimeCapacity(1,0,gib,true,true)==Int.MAX_VALUE)
  val runs=listOf(1,2,3,5,6).map{LiveRun(ThreadData(),it)}
  check(nextSlot(runs)==4)
  check(nextSlot(runs.drop(1))==1)
 }
 @Test fun restoredActionsAreLiveOnlyAfterTheServiceConfirmsOwnership(){
  val msg=Line("agent",steps=listOf(Step("id","read","{}")))
  check(Line.read(msg.asJson()).steps.single().phase=="interrupted")
  check(Line.read(msg.asJson(),true)==msg)
  val run=LiveRun(ThreadData(),1)
  val approval=json("id" to "prompt1","method" to "confirm")
  run.mirror(approval,123,false)
  run.deferred=true
  run.mirror(JSONObject(approval.toString()),123,false)
  check(run.pending===approval&&run.deferred)
  run.mirror(null,126,false)
  check(run.pending==null&&!run.deferred&&run.turnStartedAt==126L)
 }
 @Test fun replayOfTheSameSnapshotPreservesEditsAndNeverAppendsDuplicateMessages(){
  val origin=Line("user","Проверь")
  val partial=Line("agent","Смотрю")
  val old=ThreadData(lines=listOf(origin,partial),pinned=true,title="После переименования")
  val next=Line("user","Ещё один файл")
  val rows=listOf(partial.copy(body="Готово"),next,Line("agent","Второй ответ"))
  val completed=checkNotNull(old.applyRuntimeTail(origin.id,rows,false))
  check(completed.pinned&&completed.title==old.title)
  check(completed.lines==listOf(origin)+rows)
  check(completed.applyRuntimeTail(origin.id,rows,false)==completed)
  val later=completed.copy(lines=completed.lines+Line("user","Другой запрос")+Line("agent"))
  check(later.applyRuntimeTail(origin.id,rows,false)==null)
  check(later.applyRuntimeTail(uuid(),rows,false)==null)
 }
 @Test fun followUpRetainsIdentityAcrossIpc(){
  val input=Input("Второй вопрос",listOf(Attachment("photo.jpg",true)),Delivery.Queue)
  val restored=JSONObject(input.frame().toString()).input()
  check(restored.id==input.id&&input.mode==restored.mode&&input.line==restored.line)
 }
 @Test fun launchPolicyAndAuthAreReconstructedWithoutReadingStalePreferences(){
  val model=Model("openai","gpt-6","GPT",vision=true)
  val data=json("model" to org.json.JSONArray(modelRows(listOf(model))),"keys" to json("OPENAI_API_KEY" to "sample"),
   "level" to "high","editing" to true,"advanced" to true,"approval" to "Manual","memory" to false,
   "context" to 64000,"reply" to 8000,"base" to "","ids" to org.json.JSONArray(),
   "args" to org.json.JSONArray(listOf("--config","guest.yml")),"tools" to org.json.JSONArray(),
   "search" to json("title" to "Exa","selector" to "web/exa","keyless" to true,"full" to false))
  val cfg=runtimeConfig(JSONObject(data.toString()))
  check(cfg.model==model&&cfg.level=="high"&&cfg.access.mode==Approval.Manual)
  check(cfg.keys["OPENAI_API_KEY"]=="sample"&&cfg.access.search?.selector=="web/exa")
  check(cfg.options.args==listOf("--config","guest.yml"))
 }

 // Loopback OMP with a trailing settlement frame and a per-turn get_state barrier.
 // Both prompts must reuse the same stream and each must arrive exactly once.
 private class Echo:Process(){
  val reads=PipedInputStream()
  val frames=PipedOutputStream(reads)
  val prompts=mutableListOf<String>()
  var live=true
  init{write(json("type" to "ready"))}
  fun write(frame:JSONObject){frames.write((frame.toString()+"\n").toByteArray());frames.flush()}
  val commands=object:ByteArrayOutputStream(){
   override fun flush(){
    val commands=toString("UTF-8").lineSequence().filter{it.isNotBlank()}.map(::JSONObject).toList()
    reset()
    for(frame in commands)when(frame.getString("type")){
     "prompt"->{
      prompts+=frame.getString("message")
      this@Echo.write(json("type" to "response","id" to "turn","success" to true))
      this@Echo.write(json("type" to "prompt_result","id" to "turn","sessionSettled" to true))
      this@Echo.write(json("type" to "session_settled"))
     }
     "get_state"->this@Echo.write(json("type" to "response","id" to frame.getString("id"),"success" to true,
       "data" to json("isSettled" to true)))
    }
   }
   override fun close(){live=false;frames.close()}
  }
  override fun getOutputStream()=commands
  override fun getInputStream()=reads
  override fun getErrorStream()="".byteInputStream()
  override fun waitFor()=0
  override fun exitValue()=if(live)throw IllegalThreadStateException() else 0
  override fun destroy(){live=false;frames.close()}
 }
 @Test(timeout=5000) fun warmWorkerDeliversTwoPromptsWithoutReplayingTheFirst(){
  val process=Echo()
  var replies=0
  RpcWorker(process).use{worker->
   for(text in listOf("Один","Два")){
    check(Pipe().exchange(worker,json("type" to "prompt","id" to "turn","message" to text),true){
     if(it.optString("type")=="prompt_result")replies++
    })
    check(worker.ready&&process.isAlive)
   }
  }
  check(process.prompts==listOf("Один","Два")&&replies==2&&!process.isAlive)
 }
}
