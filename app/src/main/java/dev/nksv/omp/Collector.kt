package dev.nksv.omp

import org.json.JSONException
import org.json.JSONObject

// Responses API may return a progress update and the answer in one message, with
// no tool between them. The signature can also be a legacy opaque ID.
private fun JSONObject.isCommentary():Boolean{
 val signature=optString("textSignature")
 if(!signature.startsWith('{'))return false
 return try{JSONObject(signature).optString("phase")=="commentary"}catch(_:JSONException){false}
}

private val transportCode=Regex("""\b(ECONNRESET|ETIMEDOUT|ECONNREFUSED|ENETUNREACH|EHOSTUNREACH|ENOTFOUND|EAI_AGAIN)\b""",RegexOption.IGNORE_CASE)
private fun connectionIssue(error:String):String?{
 val reason=error.take(1024)
 val code=transportCode.find(reason)?.value?.uppercase()
 val message=when(code){
  "ECONNRESET"->bi("Соединение с моделью прервалось","Connection to the model was interrupted")
  "ETIMEDOUT"->bi("Модель не ответила вовремя","The model timed out")
  "ECONNREFUSED"->bi("Сервер отклонил соединение","The server rejected the connection")
  "ENETUNREACH","EHOSTUNREACH"->bi("Сервер модели недоступен","Model server unavailable")
  "ENOTFOUND","EAI_AGAIN"->bi("Не удалось определить адрес сервера","Could not resolve the server address")
  else->return if(reason.contains("socket connection was closed",true)||reason.contains("connection reset by peer",true)||
   reason.contains("stream closed before a finish_reason",true)||reason.contains("stream stalled",true)||
   reason.contains("stream ended unexpectedly",true)||reason.contains("socket hang up",true))
   bi("Соединение с моделью прервалось.","Connection to the model was interrupted.") else null
 }
 return "$message ($code)."
}

internal fun runErrorMessage(reason:String,hasActions:Boolean=false):String{
 val issue=connectionIssue(reason)?:return reason
 val next=if(hasActions)bi("Часть действий могла выполниться. Перед повтором проверьте журнал.","Some actions may have completed. Check activity before retrying.")
  else bi("Проверьте подключение и повторите запрос.","Check your connection and try again.")
 return "$issue $next"
}

// One Pocket reply can contain many assistant messages, tool calls and automatic retries.
// Only the trailing text is a candidate for the answer. Earlier text belongs on the timeline.
class Collector(initial:Line,private val showThinking:Boolean=false){
 private var result=initial
 private val started=mutableMapOf<String,Long>()
 private val body=StringBuilder(initial.body)
 private val thoughts=mutableListOf<Thought>()
 private var roundStart=0
 private var roundOffset=0
 // Progress comments must never consume the budget for the actual answer.
 private val answerLimit=400_000
 private var narrationLeft=400_000
 private var thoughtLeft=100_000
 private val block=StringBuilder()
 private var thinking=false
 private var retrying=false
 private var retryProgress=bi("Повторяю","Retrying")
 private var continuing=false
 // The final message contains only this attempt's text, even when a tool
 // has already moved the streamed text (including this prefix) to the timeline.
 private var committed=""
 private var failedAttempt=false
 var failure="";private set
 val progress get()=when{
  retrying->retryProgress
  continuing->bi("Восстанавливаю связь","Reconnecting")
  failedAttempt->bi("Работаю","Working")
  result.steps.lastOrNull()?.phase=="run"->if(result.steps.last().name=="web_search")bi("Ищу в сети","Searching the web") else bi("Выполняю","Running")
  thinking->bi("Рассуждаю","Thinking")
  body.isNotEmpty()->bi("Пишу ответ","Writing a response")
  else->bi("Работаю","Working")
 }
 val line:Line get(){
  val parts=if(block.isEmpty())thoughts.toList() else thoughts+Thought(block.toString(),result.steps.size)
  return result.copy(body=body.toString(),thoughts=parts)
 }
 private fun record(text:String,after:Int,narration:Boolean){
  val part=text.trim().take(if(narration)narrationLeft else thoughtLeft)
  if(part.isEmpty())return
  thoughts.add(Thought(part,after,narration))
  if(narration)narrationLeft-=part.length else thoughtLeft-=part.length
 }
 private fun finishThinking(content:String=""){
  if(!thinking)return
  if(showThinking)record(content.ifBlank{block.toString()},result.steps.size,false)
  block.clear();thinking=false
 }
 private fun narrate(){
  if(body.isEmpty())return
  record(body.toString(),result.steps.size,true)
  body.clear()
 }
 private fun rewind(){
  while(thoughts.size>roundStart){
   val part=thoughts.removeAt(thoughts.lastIndex)
   if(part.narration)narrationLeft+=part.text.length else thoughtLeft+=part.text.length
  }
 }
 private fun begin(){
  if(failedAttempt||retrying){
   // OMP continues committed text in place after a stream stall. A normal
   // auto_retry_start replaces only the failed attempt, never an older prefix.
   if(continuing)committed=body.toString()
   else{
    body.clear().append(committed)
    if(result.steps.size==roundOffset)rewind()
   }
   block.clear();thinking=false
   failedAttempt=false;retrying=false;continuing=false
  }else{
   finishThinking();narrate();committed=""
  }
  roundStart=thoughts.size
  roundOffset=result.steps.size
 }
 private fun update(event:JSONObject){
  if(retrying||failedAttempt)begin()
  when(event.optString("type")){
   "text_delta"->{
    finishThinking()
    body.append(event.optString("delta").take(answerLimit-body.length))
   }
   "thinking_start","thinking_delta","thinking_end"->{
    val type=event.optString("type")
    if(type=="thinking_start")finishThinking()
    if(!thinking){if(!committed.contentEquals(body))narrate();thinking=true}
    if(type=="thinking_delta"&&showThinking)block.append(event.optString("delta").take(thoughtLeft-block.length))
    if(type=="thinking_end")finishThinking(event.optString("content"))
   }
   "toolcall_start"->{finishThinking();narrate()}
  }
 }
 private fun finishMessage(msg:JSONObject){
  finishThinking()
  val blocks=msg.optJSONArray("content").objects{it}
  val reason=msg.optString("stopReason")
  val callsTool=reason=="toolUse"||blocks.any{it.optString("type")=="toolCall"}||result.steps.size>roundOffset
  val hasText=blocks.any{it.optString("type")=="text"&&it.optString("text").isNotBlank()}
  val lastThought=blocks.indexOfLast{it.optString("type")=="thinking"||it.optString("type")=="redactedThinking"}
  if(hasText||lastThought>=0){
   // The final envelope replaces streamed blocks. Some providers omit thoughts or text
   // there, and tool starts can already have been delivered before this envelope.
   val streamed=thoughts.subList(roundStart,thoughts.size).toList()
   rewind()
   if(hasText)body.clear()
   var prefix=committed
   for(part in streamed){
    val replaced=if(part.narration)hasText else lastThought>=0
    if(!replaced)record(part.text,part.after,part.narration)
   }
   var offset=roundOffset
   var index=0
   for((i,b) in blocks.withIndex()){
    val type=b.optString("type")
    if(type=="toolCall"){
     if(offset<result.steps.size)offset++
     continue
    }
    val narration=type=="text"||b.optBoolean("narration")
    var text=when(type){
     "text"->b.optString("text")
     "thinking"->if(narration||showThinking)b.optString("thinking") else continue
     else->continue
    }
    if(text.isBlank())continue
    if(type=="text"&&prefix.isNotEmpty()){
     text=prefix+text
     prefix=""
    }
    if(type=="text"&&!callsTool&&i>lastThought&&!b.isCommentary()){
     if(body.isNotEmpty()&&body.length<answerLimit)body.append('\n')
     body.append(text.take(answerLimit-body.length))
    }else{
     val delta=streamed.getOrNull(index++)
     if(delta?.narration==narration)offset=maxOf(offset,delta.after)
     record(text,offset,narration)
    }
   }
  }
  if(callsTool)narrate()
  failedAttempt=reason=="error"
  failure=if(failedAttempt)msg.optString("errorMessage").ifBlank{bi("Ошибка провайдера","Provider error")} else ""
  result=result.copy(tokens=result.tokens+(msg.optJSONObject("usage")?.optInt("totalTokens")?:0))
 }
 fun take(j:JSONObject){
  val msg=j.optJSONObject("message")
  when(j.optString("type")){
   "message_start"->if(msg?.optString("role")=="assistant")begin()
   "message_update"->j.optJSONObject("assistantMessageEvent")?.let(::update)
   "message_end"->if(msg?.optString("role")=="assistant")finishMessage(msg)
   "agent_end"->{
    // OMP 19.8.9 sends a non-terminal end, then a new agent_start without a
    // retry event when it asks the provider to continue exactly where it stopped.
    continuing=failedAttempt&&!retrying&&!j.optBoolean("isTerminal",true)&&!j.optBoolean("yielded")&&
     body.length>committed.length&&connectionIssue(failure)!=null
   }
   "auto_retry_start"->{
    continuing=false;retrying=true
    if(failure.isBlank())failure=j.optString("errorMessage")
    val attempt=j.optInt("attempt")
    val limit=j.optInt("maxAttempts")
    retryProgress=if(attempt in 1..limit&&connectionIssue(failure)!=null)bi("Восстанавливаю связь · $attempt/$limit","Reconnecting · $attempt/$limit") else bi("Повторяю","Retrying")
   }
   "auto_retry_end"->{
    retrying=false
    failure=if(j.optBoolean("success"))"" else j.optString("finalError").ifBlank{failure.ifBlank{bi("Ошибка провайдера","Provider error")}}
   }
   "prompt_result"->when(j.optString("status")){
    "error"->failure=j.optJSONObject("error")?.optString("message").orEmpty().ifBlank{failure.ifBlank{bi("Ошибка модели","Model error")}}
    "completed"->failure=""
   }
   "subagent_lifecycle","subagent_progress"->j.optJSONObject("payload")?.let{result=result.copy(steps=result.steps.agentEvent(it))}
   "tool_execution_start"->{
    started[j.optString("toolCallId")]=System.nanoTime()
    finishThinking();narrate()
    result=result.copy(steps=result.steps+Step(j.optString("toolCallId"),j.optString("toolName"),j.optJSONObject("args")?.toString(2)?.take(10000)?:""))
   }
   "tool_execution_end"->{
    val payload=j.optJSONObject("result")
    val text=payload?.optJSONArray("content").objects{it.optString("text")}.joinToString("\n").take(20000)
    result=result.copy(steps=result.steps.map{step->
     if(step.id!=j.optString("toolCallId"))return@map step
     val plan=if(step.name=="todo")payload?.optJSONObject("details")?.optJSONArray("phases").objects(PlanPhase::read) else emptyList()
     val details=if(step.name=="web_search")payload?.optJSONObject("details") else null
     val provider=details?.optJSONObject("response")?.optString("provider").orEmpty()
     // OMP returns failed searches as a normal tool result with details.error.
     val failed=j.optBoolean("isError")||!details?.optString("error").isNullOrBlank()
     val elapsed=started.remove(step.id)?.let{((System.nanoTime()-it)/1_000_000L).coerceAtLeast(1L)}?:0L
     step.copy(elapsed=elapsed,output=text,phase=if(failed)"error" else "done",provider=provider,plan=plan)
    })
   }
   "command_output"->body.append(j.optString("text").take(answerLimit-body.length))
   "response"->{
    val data=j.optJSONObject("data")
    if(j.optString("command")=="get_session_stats"||j.optString("id")=="usage"){
     val usage=data?.optJSONObject("contextUsage")?.let(ContextUsage::read)?:return
     result=result.copy(usage=usage)
    }else if(body.isBlank()){
     val message=if(j.optString("command")=="compact")data?.optString("summary").orEmpty().ifBlank{bi("Контекст сжат","Context compacted")}
      else data?.optString("message").orEmpty().ifBlank{bi("Команда выполнена","Command completed")}
     body.clear().append(message.take(answerLimit))
    }
   }
  }
 }
}
