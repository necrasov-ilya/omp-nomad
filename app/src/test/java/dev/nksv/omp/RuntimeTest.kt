package dev.nksv.omp
import org.junit.Test
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.io.ByteArrayInputStream

class RuntimeTest{
 @Test fun unpack(){
  val tree=Files.createTempDirectory("pocket-test").toFile()
  val assets=File("src/main/assets")
  var progress=-1
  val links=mutableMapOf<String,String>()
  try{
   Image.unpack(File(assets,"alpine.opm").inputStream(),tree,File(assets,"image.sha256").readText().trim(),{to,name->links[name]=to}){
    check(it>=progress);progress=it
   }
   check(progress>90)
   check(File(tree,"usr/local/bin/omp").length()>300000000)
   check(File(tree,"usr/bin/git").canExecute())
   check(File(tree,"bin/bash").canExecute())
   check(links.isNotEmpty())
   check(runCatching{Image.unpack(ByteArrayInputStream(ByteArray(16)),tree,"0",{_,_->},{})}.isFailure)
  }finally{erase(tree)}
 }
 @Test fun files(){
  val tree=Files.createTempDirectory("pocket-test").toFile()
  try{
   val f=File(tree,"main.kt").apply{writeText("42")}
   val p=File(tree,"foo")
   Files.createSymbolicLink(p.toPath(),f.toPath())
   check(!safeProjectEntry(tree,p))
   check(!safeProjectEntry(tree,File(tree,"../etc")))
   check(safeProjectEntry(tree,f))
   check(projectEntries(tree)==listOf(f))
   check(safeFile("../outside.txt").contains('/').not())
  }finally{erase(tree)}
 }
 @Test fun events(){
  val c=Collector(Line("agent"))
  c.take(json("type" to "message_update","assistantMessageEvent" to json("type" to "text_delta","delta" to "Проверка")))
  c.take(json("type" to "tool_execution_start","toolCallId" to "15","args" to json("path" to "a"),"toolName" to "read"))
  check(c.line.body.isEmpty()&&c.line.thoughts==listOf(Thought("Проверка",0,true))&&c.line.steps.single().phase=="run")
  c.take(json("type" to "tool_execution_end","toolCallId" to "15","isError" to false))
  check(c.line.steps.single().phase=="done")
  val history=ThreadData(lines=listOf(c.line))
  check(ThreadData.read(JSONObject(history.asJson().toString())).lines==history.lines)
  check(validBase("http://192.168.1.25:8000/v1"))
  check(!validBase("http://example.org/v1"))
 }
 @Test fun retryReplacesOnlyTheFailedAttempt(){
  val c=Collector(Line("agent"),true)
  fun start()=c.take(json("type" to "message_start","message" to json("role" to "assistant")))
  fun delta(type:String,text:String)=c.take(json("type" to "message_update","assistantMessageEvent" to json("type" to type,"delta" to text)))
  start();delta("text_delta","Открою файл.")
  c.take(json("type" to "tool_execution_start","toolCallId" to "read","toolName" to "read"))
  c.take(json("type" to "message_end","message" to json("role" to "assistant","stopReason" to "toolUse",
   "content" to org.json.JSONArray().put(json("type" to "text","text" to "Открою файл.")).put(json("type" to "toolCall")))))
  c.take(json("type" to "tool_execution_end","toolCallId" to "read"))
  repeat(2){
   start();delta("thinking_delta","Этот фрагмент оборвался");delta("text_delta","Начало")
   c.take(json("type" to "message_end","message" to json("role" to "assistant","stopReason" to "error","errorMessage" to "ECONNRESET")))
   c.take(json("type" to "prompt_result","status" to "error","sessionSettled" to false,"error" to json("message" to "The socket connection was closed")))
   check(c.line.note.isEmpty()&&c.line.body=="Начало")
   c.take(json("type" to "auto_retry_start","attempt" to it+1))
   check(c.line.note.isEmpty()&&c.progress=="Повторяю")
  }
  start();delta("thinking_delta","Сверил");delta("text_delta","Начало ответа")
  c.take(json("type" to "message_end","message" to json("role" to "assistant","stopReason" to "stop")))
  check(c.failure.isEmpty())
  c.take(json("type" to "auto_retry_end","success" to true))
  val saved=Line.read(c.line.asJson())
  check(saved.note.isBlank()&&saved.body=="Начало ответа")
  check(saved.thoughts==listOf(Thought("Открою файл.",0,true),Thought("Сверил",1)))
  check(saved.steps.single().phase=="done")
 }
 @Test fun failuresBecomeFinalOnlyAtSettlement(){
  val c=Collector(Line("agent"))
  c.take(json("type" to "message_end","message" to json("role" to "assistant","stopReason" to "error","errorMessage" to "Обрыв")))
  check(c.failure=="Обрыв"&&c.line.note.isEmpty())
  c.take(json("type" to "auto_retry_end","success" to false,"finalError" to "Попытки исчерпаны"))
  check(c.failure=="Попытки исчерпаны")
  val rejected=Collector(Line("agent"))
  rejected.take(json("type" to "prompt_result","status" to "error","sessionSettled" to true,"error" to json("message" to "Превышен лимит")))
  check(rejected.failure=="Превышен лимит")
 }
 @Test fun contextIsPerSessionAndCanShrinkAfterCompaction(){
  val c=Collector(Line("agent"))
  fun stats(tokens:Int,window:Int)=c.take(json("type" to "response","command" to "get_session_stats",
   "data" to json("contextUsage" to json("tokens" to tokens,"contextWindow" to window))))
  stats(-1,65536);stats(125,0)
  check(c.line.usage==null&&c.line.body.isEmpty())
  stats(60000,65536)
  check(c.line.usage==ContextUsage(60000,65536))
  c.take(json("type" to "message_end","message" to json("role" to "assistant","usage" to json("totalTokens" to 38700))))
  stats(2100,65536)
  val saved=Line.read(JSONObject(c.line.asJson().toString()))
  check(saved.body.isEmpty()&&saved.tokens==38700&&saved.usage==ContextUsage(2100,65536))
 }
 @Test fun narrationAndToolDescriptionsNeverBecomePartOfTheFinalAnswer(){
  for(enabled in listOf(false,true)){
   val c=Collector(Line("agent"),enabled)
   fun message(vararg blocks:JSONObject){
    c.take(json("type" to "message_start","message" to json("role" to "assistant")))
    c.take(json("type" to "message_end","message" to json("role" to "assistant","content" to org.json.JSONArray(blocks.toList()))))
   }
   fun text(value:String)=json("type" to "text","text" to value)
   message(json("type" to "thinking","thinking" to "План"),text("Смотрю исходники."),json("type" to "toolCall"))
   check(c.line.body.isBlank())
   c.take(json("type" to "tool_execution_start","toolCallId" to "1","toolName" to "read"))
   message(text("Прочитал файл."))
   message(json("type" to "thinking","thinking" to "Добавлю пример.","narration" to true),json("type" to "toolCall"))
   c.take(json("type" to "tool_execution_start","toolCallId" to "2","toolName" to "write"))
   message(text("Сохраняю.").put("textSignature",json("v" to 1,"phase" to "commentary").toString()),
    text("Готово.").put("textSignature","legacy"),text("Путь: a.kt").put("textSignature",json("v" to 1,"phase" to "final_answer").toString()))
   val saved=Line.read(JSONObject(c.line.asJson().toString()))
   check(saved.body=="Готово.\nПуть: a.kt")
   check(saved.thoughts==buildList{
    if(enabled)add(Thought("План",0))
    add(Thought("Смотрю исходники.",0,true));add(Thought("Прочитал файл.",1,true));add(Thought("Добавлю пример.",1,true))
    add(Thought("Сохраняю.",2,true))
   })
  }
 }
 @Test fun independentThreadsShareOnlyTheirProject(){
  val p=Project("Папка / 1")
  val first=ThreadData(projectId=p.id,title="Один")
  val second=ThreadData(projectId=p.id,title="Два")
  val standalone=ThreadData()
  val restored=ThreadData.read(JSONObject(first.asJson().toString()))
  check(restored.id!=second.id && restored.workspaceId==second.workspaceId)
  check(restored.workspaceId==Project.read(p.asJson()).id)
  check(standalone.workspaceId==standalone.id && standalone.workspaceId!=first.workspaceId)
  check(ThreadData.read(json("id" to standalone.id)).workspaceId==standalone.id)
  check(runCatching{ThreadData.read(first.asJson().put("project","../other"))}.isFailure)
 }
 @Test fun thinkingIsOptionalAndNeverMixedIntoAnswer(){
  for(enabled in listOf(false,true)){
   val c=Collector(Line("agent"),enabled)
   fun update(type:String,value:String)=c.take(json("type" to "message_update","assistantMessageEvent" to json("type" to type,"delta" to value,"content" to value)))
   fun start()=c.take(json("type" to "message_start","message" to json("role" to "assistant")))
   fun end(vararg blocks:JSONObject)=c.take(json("type" to "message_end","message" to json("role" to "assistant","content" to org.json.JSONArray(blocks.toList()))))
   start()
   update("thinking_start","");update("thinking_delta","Ищу")
   check(c.line.thoughts==if(enabled)listOf(Thought("Ищу",0)) else emptyList<Thought>())
   update("thinking_end","Ищу файл")
   end(json("type" to "thinking","thinking" to "Ищу файл","thinkingSignature" to "secret"))
   start()
   end(json("type" to "redactedThinking","data" to "hidden"),json("type" to "thinking","thinking" to "Сверяю"),json("type" to "text","text" to "Готово"))
   val restored=Line.read(JSONObject(c.line.asJson().toString()))
   check(restored.body=="Готово")
   check(restored.thoughts==if(enabled)listOf(Thought("Ищу файл",0),Thought("Сверяю",0)) else emptyList<Thought>())
  }
 }
 @Test fun reasoningAndPlanStayInEventOrderAcrossArchiveReload(){
  val c=Collector(Line("agent"),true)
  fun reason(text:String){
   c.take(json("type" to "message_start","message" to json("role" to "assistant")))
   c.take(json("type" to "message_update","assistantMessageEvent" to json("type" to "thinking_delta","delta" to text)))
   c.take(json("type" to "message_end","message" to json("role" to "assistant","content" to org.json.JSONArray()
    .put(json("type" to "thinking","thinking" to text)).put(json("type" to "redactedThinking","data" to "private")))))
  }
  fun action(id:String,name:String,details:JSONObject){
   c.take(json("type" to "tool_execution_start","toolCallId" to id,"toolName" to name,"args" to json()))
   c.take(json("type" to "tool_execution_end","toolCallId" to id,"result" to json("details" to details)))
  }
  reason("Планирую")
  val phase=PlanPhase("Сборка",listOf(PlanTask("Проверить","completed"),PlanTask("Собрать","in_progress")))
  action("1","todo",json("phases" to org.json.JSONArray().put(phase.asJson())))
  reason("Проверяю входные данные")
  action("2","read",json())
  reason("Сверяю итог")
  val archive=c.line.asJson().toString()
  check("private" !in archive)
  val row=Line.read(JSONObject(archive))
  check(row.thoughts==listOf(Thought("Планирую",0),Thought("Проверяю входные данные",1),Thought("Сверяю итог",2)))
  check(row.steps.first().tasks()==listOf(phase))
  val legacy=Step("3","todo","","  Сборка:\n    - [X] Проверить\n    - [ ] Собрать (in progress)")
  check(legacy.tasks()==listOf(phase))
  check(Line.read(json("r" to "agent","thinking" to "Старая запись")).thoughts==listOf(Thought("Старая запись",-1)))
 }
 @Test fun localCommandsPreserveTheirResult(){
  val c=Collector(Line("agent"))
  c.take(json("type" to "command_output","text" to "usage"))
  c.take(json("type" to "response","command" to "prompt"))
  check(c.line.body=="usage")
  val compact=Collector(Line("agent"))
  compact.take(json("type" to "response","command" to "compact","data" to json("summary" to "summary")))
  check(compact.line.body=="summary")
 }
 @Test fun form(){
  val f=formFields("""<form><fieldset><legend>Тема</legend><label><input type="radio" name="theme" value="black">Чёрная</label><label><input type="radio" name="theme" value="light">Светлая</label></fieldset><textarea name="note"></textarea></form>""")
  check(f[0].choices[0].second=="Чёрная"&&f[0].title=="Тема"&&f.size==2)
 }
}
