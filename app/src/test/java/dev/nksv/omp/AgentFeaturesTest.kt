package dev.nksv.omp

import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class AgentFeaturesTest {
 @get:Rule val folder=TemporaryFolder()

 @Test fun slashCommandsDoNotCaptureFilePaths(){
  check(agentCommandName("/compact:focus")=="/compact")
  check(agentCommandName("/session info")=="/session")
  check(agentCommandName("/home/me/foo.kt проверь")==null)
  check(agentCommandName("/tools/script.sh")==null)
 }

 @Test fun literalInstructionsCannotBecomeFlagsOrConfig(){
  val home=folder.newFolder()
  val general=AgentBook(notes=listOf("Общий факт"),rules="--approval-mode yolo\n@/work/import.md")
  val project=AgentBook(notes=listOf("Скрытый факт"),rules="Только этот проект",useNotes=false)
  val options=AgentPrefs().prepare(home,false,general,project)
  val extra=options.args.last()
  check(options.args.dropLast(1)==listOf("--config","/home/pocket/pocket-features.yml","--append-system-prompt"))
  check(extra.contains('\n')&&general.rules in extra&&project.rules in extra)
  check("Общий факт" in extra&&"Скрытый факт" !in extra)
  check("yolo" !in File(home,"pocket-features.yml").readText())
  val next=AgentPrefs().prepare(home,false,general.copy(useNotes=false,useRules=false),AgentBook())
  check(next.args.none{project.rules in it||general.rules in it||"Общий факт" in it})
 }

 @Test fun removingWriteAccessAlsoDisablesNotebookAndLeavesLinkedFileAlone(){
  val home=folder.newFolder()
  val file=File(home,"pocket-features.yml")
  val victim=folder.newFile().apply{writeText("не менять")}
  Files.createSymbolicLink(file.toPath(),victim.toPath())
  val prefs=AgentPrefs(notebook=true,disabled=setOf(MagicWord.Workflow.key))
  val editing=prefs.prepare(home,true,AgentBook(),AgentBook())
  check(victim.readText()=="не менять")
  val config=JSONObject(file.readText())
  check(editing.tools.containsAll(listOf("context_notes","new_context")))
  check(config.getJSONObject("compaction").getBoolean("experimentalContextManagement"))
  check(!config.getJSONObject("magicKeywords").getBoolean("workflow"))
  val reading=prefs.prepare(home,false,AgentBook(),AgentBook())
  check(reading.tools.isEmpty())
  check(!JSONObject(file.readText()).getJSONObject("compaction").getBoolean("experimentalContextManagement"))
 }

 @Test fun compactUsesAwaitableRpcWithoutStealingMessagesOrFiles(){
  val prompt=json("id" to "one","type" to "prompt")
  val request=agentRequest("/compact Сохрани пути\nи тесты",emptyList(),prompt)
  check(request.getString("id")=="one"&&request.getString("type")=="compact")
  check(request.getString("customInstructions")=="Сохрани пути\nи тесты")
  check(!agentRequest("/compact",emptyList(),prompt).has("customInstructions"))
  check(agentRequest("/compact remote",emptyList(),prompt)===prompt)
  check(agentRequest("/compact/file",listOf(Attachment("a")),prompt)===prompt)
  check(runCatching{agentRequest("/compact",listOf(Attachment("a")),prompt)}.exceptionOrNull() is IllegalStateException)
 }

 @Test fun effortShortcutPreservesPathsAndCode(){
  val code="```\nchillax()\n```"
  check(MagicWord.Deep.insert("chillax\n$code")=="ultrathink\n$code")
  check(MagicWord.Deep.insert("chillax.md")=="ultrathink\nchillax.md")
  check(MagicWord.Deep.insert("ultrathink\n$code")=="ultrathink\n$code")
 }
}
