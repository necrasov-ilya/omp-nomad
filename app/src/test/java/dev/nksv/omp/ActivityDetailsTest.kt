package dev.nksv.omp

import org.json.JSONObject
import org.junit.Test

class ActivityDetailsTest {
 @Test fun phrasesHaveDistinctBilingualDecksAndDoNotRepeatEarly(){
  for(english in listOf(true,false)){
   val all=WorkPhase.entries.flatMap{phase->
    check(phase.russian.size==30&&phase.english.size==30)
    (0 until 30).map{phase.phrase(4242,it,english)}
   }
   check(all.toSet().size==150)
  }
 }
 @Test fun toolSummariesUseArgumentsWithoutEchoingTheEntireCommand(){
  val key="dont-print"
  val git=summary(Step("call","bash",json("command" to "git diff $key").toString()))
  check(git in setOf("Изучаю изменения","Reviewing changes"))
  check(!summary(Step("code","eval",json("code" to key).toString())).contains(key))
  check(summary(Step("code","eval","{}")).contains("JavaScript"))
  check(summary(Step("read","read",json("path" to "/work/agent/README.md").toString())).endsWith("README.md"))
  check(summary(Step("shell","bash",json("command" to "./gradlew assembleDebug").toString())) in setOf("Собираю приложение","Building the app"))
 }
 @Test fun agentEventsFollowTheParentToolAndExcludePrivateMetadata(){
  val c=Collector(Line("agent"))
  c.take(json("type" to "tool_execution_start","toolName" to "task","toolCallId" to "root"))
  c.take(json("type" to "subagent_lifecycle","payload" to json("id" to "1","agent" to "Reviewer","status" to "started","parentToolCallId" to "root")))
  c.take(json("type" to "subagent_progress","payload" to json("agent" to "Reviewer","task" to "Check branches","parentToolCallId" to "root",
   "progress" to json("id" to "1","stage" to "reading","status" to "running","durationMs" to 1234,"resolvedModel" to "GPT","sessionFile" to "/private/config"))))
  val live=c.line.steps.single().agents.single()
  check(live.active&&live.model=="GPT"&&live.millis==1234L)
  check(!live.asJson().toString().contains("/private"))
  c.take(json("type" to "subagent_lifecycle","payload" to json("id" to "1","agent" to "Reviewer","status" to "completed")))
  c.take(json("type" to "tool_execution_end","toolName" to "task","toolCallId" to "root"))
  val saved=Line.read(JSONObject(c.line.asJson().toString()))
  val step=saved.steps.single()
  check(step.elapsed>0)
  check(step.agents.single().let{!it.active&&it.task=="Check branches"})
 }
 @Test fun fastAnswerBurstsUseSlowerAndBoundedHaptics(){
  check(tickPeriod(1)<tickPeriod(16)&&tickPeriod(16)<tickPeriod(50))
  check(tickPeriod(1200)<100)
 }
}
