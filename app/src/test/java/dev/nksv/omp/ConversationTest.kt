package dev.nksv.omp

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="ru-rRU-w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ConversationTest{
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun incomingPacketsShareHistoryAndLeavePreviousSnapshotsUnchanged(){
  val original=ThreadData(lines=List(250){Line("user","Сообщение $it")}+Line("agent"))
  val first=original.withReply(original.lines.last().copy(body="Один"))
  val history=(first.lines as ReplyLines).history
  var chat=first
  repeat(100){i->
   chat=chat.withReply(chat.lines.last().copy(body="Ответ $i"))
   check((chat.lines as ReplyLines).history===history)
  }
  check(original.lines.last().body.isEmpty()&&first.lines.last().body=="Один")
  check(chat.lines==history+chat.lines.last())
  check(chat.lines.hashCode()==chat.lines.toList().hashCode())
  check(ThreadData.read(chat.asJson()).lines==chat.lines)
 }

 @Test fun movingThroughFinishedHistoryDoesNotTriggerMoreScrolling(){
  val vm=Pocket(ui.activity)
  val lines=List(35){Line("user","Сообщение $it")}
  vm.active=ThreadData(lines=lines)
  ui.setContent{PocketTheme(vm.appearance){
   Conversation(vm,Modifier.height(420.dp),null){Spacer(Modifier.height(72.dp))}
  }}
  // Accessibility scrolls and list restoration need not dispatch a drag gesture.
  ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
  ui.mainClock.advanceTimeBy(1200)
  ui.onNodeWithText("Сообщение 2").assertIsDisplayed()
 }

 @Test fun aStreamingReplyLeavesTheToolbarAndInputAlone(){
  val vm=Pocket(ui.activity)
  val reply=Line("agent","Ответ")
  vm.active=ThreadData(lines=listOf(Line("user","Запрос"),reply),running=true)
  vm.runs[vm.active.id]=LiveRun(vm.active,1)
  var chrome=0
  var input=0
  ui.setContent{PocketTheme(vm.appearance){
   val turn=rememberNewTurn(vm)
   val id=vm.activeId
   val busy=vm.activeBusy
   val project=vm.project
   SideEffect{check(id==vm.active.id&&busy&&project==null);chrome++}
   Conversation(vm,Modifier.height(420.dp),turn){
    val local=!vm.activeRemote&&vm.collab.current==null
    val run=vm.activeRun
    SideEffect{check(local&&run!=null);input++}
    Spacer(Modifier.height(72.dp))
   }
  }}
  ui.waitForIdle()
  val before=chrome to input
  repeat(12){i->ui.runOnIdle{vm.active=vm.active.withReply(reply.copy(body="Ответ $i"))}}
  ui.onNodeWithText("Ответ 11").assertIsDisplayed()
  check(before==chrome to input){"Unrelated compositions $before -> $chrome, $input"}
 }

 @Test fun readingPositionSurvivesTabsAndBackgroundReplyCompletion(){
  val vm=Pocket(ui.activity)
  val reply=Line("agent","Содержимое\n".repeat(90))
  vm.active=ThreadData(lines=listOf(Line("user","Запрос"),reply),running=true)
  vm.runs[vm.active.id]=LiveRun(vm.active,1)
  ui.setContent{PocketTheme(vm.appearance){
   PocketScaffold(vm,true,{}){_,tab,_,_->
    if(tab==Tabs.Chat)Conversation(vm,Modifier.fillMaxSize(),null){Spacer(Modifier.height(72.dp))}
   }
  }}
  ui.onNode(hasScrollToIndexAction()).performTouchInput{swipeDown()}
  val text=ui.onNodeWithText("Содержимое",substring=true)
  val top=text.getUnclippedBoundsInRoot().top
  ui.runOnIdle{vm.tab=Tabs.Settings}
  ui.waitForIdle()
  ui.runOnIdle{
   vm.active=vm.active.withReply(reply.copy(body=reply.body+"Завершено\n".repeat(20)))
   vm.runs.clear()
   vm.tab=Tabs.Chat
  }
  ui.onNodeWithContentDescription("В конец").assertIsDisplayed()
  check(abs((text.getUnclippedBoundsInRoot().top-top).value)<1f)
 }

 @Test fun unfoldingLongJournalKeepsItsHeaderVisible(){
  val vm=Pocket(ui.activity)
  val reply=Line("agent","Краткий ответ",thoughts=listOf(Thought("Разбор шага\n".repeat(55),0,true)))
  vm.active=ThreadData(lines=listOf(Line("user","Поясни"),reply))
  ui.setContent{
   PocketTheme(vm.appearance){
    Conversation(vm,Modifier.height(580.dp),rememberNewTurn(vm)){Spacer(Modifier.height(86.dp))}
   }
  }
  val pill=ui.onNodeWithContentDescription("Ход решения")
  val start=pill.getUnclippedBoundsInRoot().top
  pill.performClick()
  ui.waitForIdle()
  pill.assertIsDisplayed()
  check(abs((pill.getUnclippedBoundsInRoot().top-start).value)<1f)
  ui.onNodeWithContentDescription("В конец").performClick()
  ui.onNodeWithText("Краткий ответ").assertIsDisplayed()
 }

 @Test fun smallDragPausesEvenWhenTheEditorShrinksAndAQueuedTurnArrives()=readHistory(true)
 @Test fun smallDragOnFinishedReplyDoesNotSnapBack()=readHistory(false)

 private fun readHistory(running:Boolean){
  val vm=Pocket(ui.activity)
  val reply=Line("agent","Первая строка\n"+"Текст ответа\n".repeat(55))
  vm.active=ThreadData(lines=listOf(Line("user","Запрос"),reply),running=running)
  vm.chats=listOf(vm.active)
  val run=LiveRun(vm.active,1)
  if(running)vm.runs[run.id]=run
  val shorter=mutableStateOf(false)
  ui.setContent{
   PocketTheme(vm.appearance){
    Conversation(vm,Modifier.height(580.dp),rememberNewTurn(vm)){compact->
     Spacer(Modifier.height(if(compact||shorter.value)48.dp else 104.dp).testTag(if(compact)"brief" else "full"))
    }
   }
  }
  val feed=ui.onNode(hasScrollToIndexAction())
  val text=ui.onNodeWithText("Первая строка",substring=true)
  val end=ui.onNodeWithContentDescription("В конец")
  fun top()=text.getUnclippedBoundsInRoot().top
  val start=top()
  feed.performTouchInput{swipe(center,center.copy(y=center.y+height*.04f),durationMillis=600)}
  end.assertIsDisplayed()
  ui.onNodeWithTag("full").assertExists()
  check(top()>start)
  ui.runOnIdle{shorter.value=true}
  end.assertIsDisplayed()
  val before=top()
  if(running){
   val more=reply.copy(body=reply.body+"Продолжение\n".repeat(6))
   ui.runOnIdle{vm.active=vm.active.withReply(more)}
   check(top()==before)
   ui.runOnIdle{vm.delivered(run,Input("Дальше",emptyList(),Delivery.Queue),more,Line("agent"))}
   end.assertIsDisplayed()
   check(top()==before)
  }
  ui.runOnIdle{shorter.value=false}
  end.assertIsDisplayed()
  feed.performTouchInput{swipeDown()}
  ui.onNodeWithTag("brief").assertExists()
  end.performClick()
  end.assertDoesNotExist()
  ui.onNodeWithTag("full").assertExists()
  feed.performTouchInput{swipe(center,center.copy(y=center.y+height*.3f),durationMillis=600)}
  end.assertIsDisplayed()
  feed.performTouchInput{swipeUp()}
  end.assertDoesNotExist()
  ui.onNodeWithTag("full").assertExists()
 }

 @Test fun keyboardAndInputResizeKeepTheTailPinnedWithinTheSameFrame(){
  val vm=Pocket(ui.activity)
  val reply=Line("agent","Строка текста\n".repeat(55))
  vm.active=ThreadData(lines=listOf(Line("user","Запрос"),reply),running=true)
  vm.runs[vm.active.id]=LiveRun(vm.active,1)
  val height=mutableStateOf(620.dp)
  val footer=mutableStateOf(80.dp)
  ui.setContent{
   PocketTheme(vm.appearance){
    Conversation(vm,Modifier.height(height.value),rememberNewTurn(vm)){
     Spacer(Modifier.height(footer.value).testTag("input"))
    }
   }
  }
  val text=ui.onNodeWithText("Строка текста",substring=true)
  val input=ui.onNodeWithTag("input")
  fun gap()=(input.getUnclippedBoundsInRoot().top-text.getUnclippedBoundsInRoot().bottom).value
  val baseline=gap()
  check(baseline in 8f..14f)
  ui.mainClock.autoAdvance=false
  for(h in listOf(578,526,450,396,350,380,462,548,620)){
   ui.runOnIdle{
    height.value=h.dp
    footer.value=if(h<500)112.dp else 80.dp
    Snapshot.sendApplyNotifications()
   }
   ui.mainClock.advanceTimeByFrame()
   val bounds=ui.onRoot().getUnclippedBoundsInRoot()
   check(abs((bounds.bottom-bounds.top).value-h)<1f)
   val distance=gap()
   check(abs(distance-baseline)<1f){"Height $h, bottom gap $distance, expected $baseline"}
  }
  ui.mainClock.autoAdvance=true
  ui.onNode(hasScrollToIndexAction()).performTouchInput{swipeDown()}
  val top=text.getUnclippedBoundsInRoot().top
  ui.runOnIdle{
   height.value=390.dp
   vm.active=vm.active.withReply(reply.copy(body=reply.body+"Продолжение\n".repeat(7)))
  }
  ui.onNodeWithContentDescription("В конец").assertIsDisplayed()
  check(text.getUnclippedBoundsInRoot().top==top)
 }

 @Test fun projectSendEntersEvenWhenTheChatWasNotMountedAndDoesNotReplay(){
  val vm=Pocket(ui.activity)
  val reply=Line("agent")
  val chat=ThreadData(projectId=uuid(),running=true,lines=listOf(Line("user","Из проекта"),reply))
  val run=LiveRun(chat,1).apply{enteringReply=reply.id}
  vm.runs[chat.id]=run
  vm.active=chat
  val shown=mutableStateOf(false)
  ui.setContent{
   PocketTheme(vm.appearance){
    if(shown.value)Conversation(vm,Modifier.height(560.dp),rememberNewTurn(vm)){Spacer(Modifier.height(80.dp))}
   }
  }
  ui.mainClock.autoAdvance=false
  fun show(value:Boolean){
   ui.runOnIdle{shown.value=value;Snapshot.sendApplyNotifications()}
   ui.mainClock.advanceTimeBy(64)
  }
  show(true)
  val row=ui.onNodeWithText("Из проекта")
  val start=row.getUnclippedBoundsInRoot()
  ui.mainClock.advanceTimeBy(200)
  val during=row.getUnclippedBoundsInRoot()
  ui.mainClock.advanceTimeBy(400)
  val end=row.getUnclippedBoundsInRoot()
  check(start.top>during.top&&during.top>end.top)
  show(false)
  show(true)
  check(row.getUnclippedBoundsInRoot()==end)
 }

 @Test fun onlyANewTurnEntersAndMotionOffSkipsIt(){
  val vm=Pocket(ui.activity)
  ui.setContent{
   PocketTheme(vm.appearance){
    Conversation(vm,Modifier.height(560.dp),rememberNewTurn(vm)){Spacer(Modifier.height(80.dp))}
   }
  }
  fun send(text:String){
   vm.active=vm.active.copy(lines=vm.active.lines+Line("user",text)+Line("agent"),running=true)
   vm.runs[vm.active.id]=LiveRun(vm.active,1)
   vm.goBottom++
  }
  val bubble=ui.onNodeWithText("Вопрос")
  ui.mainClock.autoAdvance=false
  fun change(block:()->Unit){
   ui.runOnIdle{block();Snapshot.sendApplyNotifications()}
   ui.mainClock.advanceTimeByFrame()
   ui.waitForIdle()
   ui.mainClock.advanceTimeByFrame()
  }
  change{send("Вопрос")}
  ui.mainClock.advanceTimeBy(48)
  val start=bubble.getUnclippedBoundsInRoot()
  val first=vm.active
  change{vm.active=first.withReply(first.lines.last().copy(body="Поступает ответ"))}
  ui.mainClock.advanceTimeBy(48)
  val middle=bubble.getUnclippedBoundsInRoot()
  ui.mainClock.advanceTimeBy(320)
  val end=bubble.getUnclippedBoundsInRoot()
  check(start.top>middle.top&&middle.top>end.top&&start.left<end.left){"$start / $middle / $end"}
  change{vm.active=ThreadData()}
  bubble.assertDoesNotExist()
  change{vm.active=first}
  check(bubble.getUnclippedBoundsInRoot()==end)
  change{
   vm.appearance.update{copy(motion=Motion.OFF)}
   vm.active=ThreadData()
  }
  change{send("Вопрос")}
  check(bubble.getUnclippedBoundsInRoot()==end)
 }
}
