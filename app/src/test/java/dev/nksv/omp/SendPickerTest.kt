@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="ru-rRU-w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class SendPickerTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 private val model=Model("openai","test","Тест",thinking=listOf("high","low","medium","high","other"))
 private fun snapshot()=ui.runOnIdle{
  val view=ui.activity.window.decorView
  Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also{view.draw(Canvas(it))}
 }

 @Test fun choicesFollowCapabilitiesAndAvailableHeight(){
  check(sendChoices(false,null).isEmpty())
  check(sendChoices(false,model.copy(thinking=emptyList())).map{it.label}==listOf("Авто","Orchestration"))
  check(sendChoices(true,model).map{it.mode}==listOf(Delivery.Steer,Delivery.Queue))
  val choices=sendChoices(false,model)
  check(choices.mapNotNull{it.effort}==listOf("inherit","off","low","medium","high"))
  check(choices.last().orchestration&&choices.last().effort==null)
  val short=SendMenu(Offset.Zero,120f,levels.keys.map{SendChoice(effort=it)})
  check(short.compact(1.4f))
  check(!SendMenu(Offset.Zero,540f,choices).compact(1.4f))
  for(room in listOf(120f,160f,275f,520f)){
   val menu=SendMenu(Offset.Zero,room,choices)
   check(menu.lift(choices.lastIndex)+menu.pitch*.5f<=room)
   for(i in choices.indices)check(menu.hit(0f,menu.lift(i))==i)
   check(menu.hit(-250f,menu.lift(0))==-1)
   check(menu.hit(0f,23f)==-1)
   check(menu.hit(0f,0f)==-1)
   check(menu.hit(0f,room+1f)==-1)
  }
 }

 @Test fun idleSendCommitsEffortOnlyOnRelease(){
  val vm=Pocket(ui.activity)
  vm.models=listOf(model)
  vm.accounts=setOf(model.source)
  vm.select(model,"low")
  vm.appearance.update{copy(theme=ThemeMode.OLED,motion=Motion.OFF)}
  val sent=mutableListOf<String>()
  ui.setContent{
   PocketTheme(vm.appearance){
    Surface(color=Ground){
     ChatLayout(vm){
      Spacer(Modifier.weight(1f))
      Row(Modifier.align(Alignment.End)){
       SendButton(null,vm){mode->check(mode==Delivery.Steer);sent+=vm.effort}
      }
     }
    }
   }
  }
  val send=ui.onNodeWithContentDescription("Отправить")
  send.performTouchInput{click()}
  check(sent==listOf("low"))
  fun preview(){
   send.performTouchInput{down(center)}
   ui.mainClock.advanceTimeBy(400)
   ui.onNodeWithText("Интеллект").assertIsDisplayed()
   ui.onNodeWithText("В очередь").assertDoesNotExist()
   val high=ui.onNodeWithText("Высокий").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
   val centerY=send.fetchSemanticsNode().boundsInRoot.center.y
   send.performTouchInput{moveBy(Offset(0f,high.center.y-centerY))}
   ui.runOnIdle{check(vm.effort=="low"&&sent.size==1)}
  }
  preview()
  send.performTouchInput{moveTo(center);up()}
  ui.onNodeWithText("Интеллект").assertDoesNotExist()
  check(sent.size==1&&vm.effort=="low")
  preview()
  send.performTouchInput{up()}
  ui.onNodeWithText("Интеллект").assertDoesNotExist()
  check(sent==listOf("low","high")&&vm.effort=="high")
 }

 @Test fun fastRequiresDirectGptAndConfirmationAndDoesNotChangeEffort(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(openAiPicker=true)}
  val direct=model.copy(id="gpt-6.3-astra")
  val subscription=direct.copy(source="oauth-openai-codex")
  val routed=direct.copy(source="openrouter")
  val glm=direct.copy(source="opencode-go",id="glm-5.3")
  val options=AgentOptions(listOf("--no-skills"),emptyList())
  for(m in listOf(direct,subscription)){
   check(options.withSpeed(m,true).args.takeLast(2)==listOf("--service-tier","priority"))
   check(options.withSpeed(m,false)==options)
  }
  for(m in listOf(routed,glm,model,model.copy(source=customVendor.id,id=direct.id))){
   check(options.withSpeed(m,true)==options)
  }
  vm.models=listOf(subscription,glm,routed)
  vm.accounts=vm.models.map{it.source}.toSet()
  vm.select(subscription,"low")
  vm.updateDraft("Пример")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val open=ui.onNodeWithContentDescription("Изменить уровень рассуждения")
  open.performClick()
  val fast=ui.onNodeWithContentDescription("Включить Fast")
  fast.performClick()
  ui.runOnIdle{check(vm.fastFor==null)}
  ui.onNodeWithText("Включить").performClick()
  ui.onNodeWithContentDescription("Выключить Fast").assertIsDisplayed()
  ui.runOnIdle{check(vm.fastFor==subscription.key&&vm.effort=="low")}
  ui.onNodeWithContentDescription("Закрыть настройку рассуждений").performClick()
  ui.runOnIdle{
   vm.oauthChanged(loginBySource.getValue(subscription.source),listOf(subscription))
   check(vm.fastFor==null)
   vm.fastFor=subscription.key
   vm.select(glm,"low")
   check(vm.fastFor==null)
  }
  open.performClick()
  fast.assertDoesNotExist()
  ui.onNodeWithContentDescription("Уровень рассуждения").assertIsDisplayed()
  ui.runOnIdle{check(vm.draft=="Пример")}
 }

 @Test fun horizontalPickerGatesToolsWithoutChangingProviderLevels(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(openAiPicker=true)}
  vm.models=listOf(model)
  vm.accounts=setOf(model.source)
  vm.select(model,"low")
  vm.updateDraft("Сверь правки")
  vm.appearance.update{copy(motion=Motion.OFF)}
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Изменить уровень рассуждения").performClick()
  val track=ui.onNodeWithContentDescription("Уровень рассуждения")
  track.performTouchInput{click(centerRight)}
  ui.onNodeWithText("Включите «Субагенты и JavaScript»").assertIsDisplayed()
  ui.runOnIdle{
   check(!vm.advancedTools&&!vm.orchestration&&vm.effort=="low")
   vm.toggle("advanced",true)
  }
  track.performTouchInput{click(centerRight)}
  ui.onNodeWithText("Расходует лимит быстрее").assertIsDisplayed()
  ui.runOnIdle{
   check(vm.orchestration&&vm.effort=="low"&&vm.draft=="Сверь правки")
   check(vm.prefs.getString("effort",null)=="low")
  }
  track.performTouchInput{click(centerLeft)}
  ui.runOnIdle{check(!vm.orchestration&&vm.effort=="inherit")}
 }

 @Test fun orchestrationIsActivatedOnReleaseOnlyWhenAllowed(){
  val vm=Pocket(ui.activity)
  vm.models=listOf(model)
  vm.accounts=setOf(model.source)
  vm.select(model,"high")
  vm.appearance.update{copy(motion=Motion.OFF)}
  val sent=mutableListOf<Boolean>()
  ui.setContent{PocketTheme(vm.appearance){
   ChatLayout(vm){
    Spacer(Modifier.weight(1f))
    Row(Modifier.align(Alignment.End)){SendButton(null,vm){sent+=vm.orchestration}}
   }
  }}
  val send=ui.onNodeWithContentDescription("Отправить")
  fun hold(release:Boolean){
   send.performTouchInput{down(center)}
   ui.mainClock.advanceTimeBy(400)
   val last=ui.onNodeWithText("Orchestration").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
   val centerY=send.fetchSemanticsNode().boundsInRoot.center.y
   send.performTouchInput{moveBy(Offset(0f,last.center.y-centerY))}
   ui.runOnIdle{check(!vm.orchestration)}
   send.performTouchInput{if(!release)moveTo(center);up()}
  }
  hold(true)
  ui.runOnIdle{
   check(sent.isEmpty()&&!vm.advancedTools)
   vm.toggle("advanced",true)
  }
  hold(false)
  ui.runOnIdle{check(!vm.orchestration&&sent.isEmpty())}
  hold(true)
  ui.runOnIdle{
   check(sent==listOf(true)&&vm.effort=="high")
   vm.newChat()
   check(!vm.orchestration)
   val choice=sendChoices(false,model).last()
   vm.features.update(AgentPrefs(disabled=setOf("orchestrate")))
   check(!vm.chooseReasoning(model,choice))
   vm.features.update(AgentPrefs(disabled=setOf("ultrathink")))
   check(!vm.chooseReasoning(model,choice))
   vm.features.update(AgentPrefs(magic=false))
   check(!vm.chooseReasoning(model,choice))
   vm.features.update(AgentPrefs())
   vm.toggle("editing",false)
   check(!vm.chooseReasoning(model,choice)&&!vm.orchestration)
  }
 }

 @Test fun expandingAndCollapsingRetainsTheFocusedSelection(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF)}
  val text="Первая строка\n"+"Ещё одна строка\n".repeat(12)
  vm.updateDraft(text)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val field=ui.onNode(hasSetTextAction())
  val selection=androidx.compose.ui.text.TextRange(1,5)
  field.performTextInputSelection(selection)
  for(action in listOf("Развернуть поле ввода","Свернуть поле ввода")){
   ui.onNodeWithContentDescription(action).performClick()
   field.assertIsFocused()
   val range=field.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.TextSelectionRange]
   check(range==selection&&vm.draft==text)
  }
 }

 @Test fun coldDraftIsPaintedWithoutFocusingTheEditor(){
  val original=Pocket(ui.activity)
  val text="Сохранённый черновик"
  original.updateDraft(text)
  original.flushDraft()
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(theme=ThemeMode.OLED,motion=Motion.OFF)}
  val busy=ThreadData()
  vm.runs[busy.id]=LiveRun(busy,1) // Skip starting a native Linux environment.
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.runOnIdle{vm.boot()}
  // Boot resumes on the paused Android looper after the disk read.
  ui.waitUntil(10000){
   org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
   vm.active.id==original.active.id&&vm.draft==text
  }
  androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
  ui.mainClock.advanceTimeByFrame()
  ui.onNodeWithContentDescription("Отправить").assertIsDisplayed()
  val field=ui.onNode(hasSetTextAction()).assertIsDisplayed().assertIsNotFocused().assertTextContains(text)
  val rect=field.fetchSemanticsNode().boundsInWindow
  val image=snapshot()
  val visible=(rect.top.toInt() until rect.bottom.toInt()).sumOf{y->
   (rect.left.toInt() until rect.right.toInt()).count{x->Color.red(image.getPixel(x,y))>150}
  }
  check(visible>100){"Saved text was present only in semantics"}
 }
}
