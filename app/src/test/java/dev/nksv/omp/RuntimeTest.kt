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
  check(c.line.body=="Проверка"&&c.line.steps.single().phase=="run")
  c.take(json("type" to "tool_execution_end","toolCallId" to "15","isError" to false))
  check(c.line.steps.single().phase=="done")
  val history=ThreadData(lines=listOf(c.line))
  check(ThreadData.read(JSONObject(history.asJson().toString())).lines==history.lines)
  check(validBase("http://192.168.1.25:8000/v1"))
  check(!validBase("http://example.org/v1"))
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
