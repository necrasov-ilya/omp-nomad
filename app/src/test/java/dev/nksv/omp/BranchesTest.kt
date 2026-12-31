package dev.nksv.omp

import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class BranchesTest {
 @get:Rule val temp=TemporaryFolder()
 private val files=listOf(Attachment("photo.jpg",true),Attachment("file.md"))
 private val question=Line("user",requestBody("Сравни",files),attachments=files)
 private val answer=Line("agent","Слева")
 private val source=ThreadData(title="План",pinned=true,model="x",level="high",
  lines=listOf(Line("user","Сравни"),Line("agent","Справа"),question,answer,Line("user","После"),Line("agent","Финал")))

 @Test fun replayExcludesBothQuestionAndAnswerButKeepsOriginalAttachments(){
  val replay=source.branch(source.id,answer,true)!!
  check(replay.child.lines==source.lines.take(2))
  check(replay.retry?.requestParts()==("Сравни" to files))
  check(!replay.child.pinned&&replay.child.model=="x"&&replay.child.level=="high")
  check(replay.child.id!=source.id&&replay.child.parentId==source.id&&replay.child.forkAt==answer.id)
  check(source.branch(source.id,source.lines[1],true)!!.child.lines.isEmpty())
  check(source.copy(running=true).branch(source.id,answer,true)==null)
  check(source.branch(source.id,answer.copy(id=uuid()),false)==null)
 }

 @Test fun nestedBranchesKeepTheirWorkspaceAfterRestore(){
  val fork=source.branch(source.id,answer,false)!!.child
  check(fork.lines==source.lines.take(4)&&fork.inherited==4)
  val child=fork.branch(fork.id,answer,false)!!.child
  val restored=ThreadData.read(JSONObject(child.asJson().toString()))
  check(restored==child&&restored.workspaceId==source.id&&restored.parentId==fork.id)
  check(ThreadData.read(JSONObject(source.asJson().toString()))==source)
  val project=source.copy(projectId=uuid())
  check(project.branch(project.id,answer,false)!!.child.workspaceId==project.projectId)
 }

 @Test fun orchestrationMatchesItsNativeJournalWithoutChangingTheQuestion(){
  val chats=temp.newFolder()
  val user=question.copy(orchestrated=true)
  val thread=ThreadData(lines=listOf(user,answer))
  val restored=ThreadData.read(JSONObject(thread.asJson().toString()))
  check(restored.lines.first().orchestrated&&restored.lines.first().requestParts()==("Сравни" to files))
  check(restored.branch(restored.id,answer,true)!!.retry?.orchestrated==true)
  val prompt=promptBody("Сравни",files,true)
  check(prompt=="orchestrate ultrathink\n"+promptBody("Сравни",files))
  val dir=File(chats,thread.id).apply{mkdir()}
  File(dir,"2026_${thread.id}.jsonl").writeText(listOf(
   json("type" to "session","version" to 3,"id" to thread.id),
   json("type" to "message","message" to json("role" to "user","content" to prompt)),
   json("type" to "message","message" to json("role" to "assistant","content" to answer.body))
  ).joinToString("\n",postfix="\n"))
  check(restored.branch(restored.id,answer,false)!!.createSession(chats))
 }

 @Test fun nativeForkRetainsToolsAndSpillsAndDropsLaterTurns(){
  val chats=temp.newFolder()
  val original=File(chats,source.id).apply{mkdir()}
  val log=File(original,"2026_${source.id}.jsonl")
  val artifacts=File(original,log.nameWithoutExtension)
  val spill=File(artifacts,"local/1.log").apply{parentFile!!.mkdirs();writeText("details")}
  Files.createSymbolicLink(File(artifacts,"skip").toPath(),spill.toPath())
  val transcript=listOf(
   json("type" to "title"),json("type" to "session","version" to 3,"id" to source.id),
   json("type" to "message","message" to json("role" to "user","content" to "Сравни")),
   json("type" to "message","message" to json("role" to "toolResult","content" to "local://1.log")),
   json("type" to "message","message" to json("role" to "assistant","content" to "Справа")),
   json("type" to "message","message" to json("role" to "user","content" to promptBody("Сравни",files))),
   json("type" to "message","message" to json("role" to "assistant","content" to "Слева"))
  ).joinToString("\n")
  log.writeText(transcript)
  val fork=source.branch(source.id,answer,true)!!
  check(fork.createSession(chats))
  val copy=File(chats,fork.child.id).listFiles()!!.single{it.extension=="jsonl"}
  val header=JSONObject(copy.readLines().first())
  check(header["id"]==fork.child.id&&header["parentSession"]==source.id)
  val body=copy.readText()
  check("local:" in body&&"Справа" in body&&"Слева" !in body&&"photo.jpg" !in body)
  val copied=File(copy.parentFile,copy.nameWithoutExtension)
  check(File(copied,"local/1.log").readText()=="details")
  check(!Files.exists(File(copied,"skip").toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
  check(log.readText()==transcript)
 }

 @Test fun aJournalCutRightAfterTheQuestionRestoresTheDisplayedAnswer(){
  val chats=temp.newFolder()
  val original=File(chats,source.id).apply{mkdir()}
  val log=File(original,"2026_${source.id}.jsonl")
  log.writeText(listOf(
   json("type" to "session","version" to 3,"id" to source.id),
   json("type" to "message","message" to json("role" to "user","content" to "Сравни"))
  ).joinToString("\n",postfix="\n"))
  val fork=source.branch(source.id,answer,true)!!
  check(!fork.createSession(chats))
  val result=File(chats,fork.child.id).listFiles()!!.single().readText()
  check("Справа" in result&&"Слева" !in result)
 }

 @Test fun cutAtTheVisibleAnswerEvenIfAnotherTurnHasNoUserRecord(){
  val chats=temp.newFolder()
  val original=File(chats,source.id).apply{mkdir()}
  val log=File(original,"2026_${source.id}.jsonl")
  val commentary=json("type" to "text","text" to "Проверяю","textSignature" to """{"phase":"commentary"}""")
  val body=org.json.JSONArray().put(commentary).put(json("type" to "text","text" to "Справа"))
  log.writeText(listOf(
   json("type" to "session","version" to 3,"id" to source.id),
   json("type" to "message","message" to json("role" to "user","content" to "Сравни")),
   json("type" to "message","message" to json("role" to "assistant","content" to body)),
   json("type" to "custom","customType" to "session_activation"),
   json("type" to "message","message" to json("role" to "assistant","content" to "Слева"))
  ).joinToString("\n"))
  val fork=source.branch(source.id,answer,true)!!
  check(fork.createSession(chats))
  val result=File(chats,fork.child.id).listFiles()!!.single().readText()
  check("Проверяю" in result&&"Справа" in result&&"session_activation" !in result&&"Слева" !in result)
 }

 @Test fun missingNativeJournalRestoresOnlyTheSelectedPrefix(){
  val chats=temp.newFolder()
  val request=source.branch(source.id,answer,false)!!
  check(!request.createSession(chats))
  val entries=File(chats,request.child.id).listFiles()!!.single().readLines().map{JSONObject(it)}
  check(entries.size==5&&entries.first()["id"]==request.child.id)
  check(entries[4].getJSONObject("message")["role"]=="assistant")
  check(entries[4]["parentId"]==entries[3]["id"])
  check("photo.jpg" in entries[3].toString()&&"Финал" !in entries.toString())
 }
}
