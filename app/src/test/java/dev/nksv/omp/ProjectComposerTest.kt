package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ProjectComposerTest{
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
 private val model=Model("openai","local","Тест")
 private fun start():Pocket{
  val vm=Pocket(ui.activity)
  vm.models=listOf(model)
  vm.accounts=setOf(model.source)
  vm.select(model,"inherit")
  vm.updateDraft("Личное")
  vm.saveProject("Лаборатория")
  vm.projectPage=null
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  return vm
 }

 @Test fun firstMessageStaysUnderProjectTabsUntilAccepted(){
  val vm=start()
  val original=vm.active.id
  val project=vm.projects.single()
  ui.onNodeWithText("Лаборатория").performClick()
  val field=ui.onNode(hasSetTextAction())
  field.assertIsFocused().performTextInput("Задача")
  ui.onNodeWithText("Источники").assertIsDisplayed()
  ui.runOnIdle{
   check(vm.tab==Tabs.Projects&&vm.home==vm.engine.folder(project.id))
   check(vm.draft=="Задача"&&vm.chats.none{it.projectId==project.id})
   vm.select(model,"inherit")
  }
  ui.onNodeWithContentDescription("Отправить").performClick()
  // The runtime has not started yet. Stay in the editor on a failed preflight.
  ui.runOnIdle{check(vm.tab==Tabs.Projects&&vm.draft=="Задача")}
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.runOnIdle{check(vm.active.id==original&&vm.draft=="Личное")}
  ui.onNodeWithText("Лаборатория").performClick()
  field.assertTextContains("Задача")
  val pending=vm.active.id
  ui.runOnIdle{
   // Only simulate readiness. There is deliberately no account key or runtime.
   Pocket::class.java.getDeclaredMethod("setSetup",Setup::class.java).apply{isAccessible=true}
    .invoke(vm,Setup(ready=true))
  }
  ui.onNodeWithContentDescription("Отправить").performClick()
  ui.runOnIdle{
   check(vm.tab==Tabs.Chat&&vm.fromProject&&!vm.composingInProject)
   check(vm.active.id==pending&&vm.active.projectId==project.id)
   check(vm.active.lines.first().body=="Задача")
   ui.activity.onBackPressedDispatcher.onBackPressed()
  }
  ui.onNodeWithText("Источники").assertIsDisplayed()
  ui.runOnIdle{check(vm.draft.isEmpty()&&vm.active.id!=pending)}
 }

 @Test fun menuStartsFreshInputAndKeepsTheOldDraft(){
  val vm=start()
  ui.onNodeWithText("Лаборатория").performClick()
  ui.onNode(hasSetTextAction()).performTextInput("Первое сообщение")
  val old=vm.active.id
  ui.onNodeWithText("Источники").performClick()
  ui.onNodeWithContentDescription("Действия проекта").performClick()
  listOf("Закрепить проект","Редактировать проект","Редактировать инструкции",
   "Добавить на главный экран","Удалить проект").forEach{ui.onNodeWithText(it).assertIsDisplayed()}
  ui.onNodeWithText("Новый чат в проекте").performClick()
  ui.onNode(hasSetTextAction()).assertIsFocused()
  ui.onNodeWithText("Чаты").assertIsSelected()
  ui.runOnIdle{
   check(vm.tab==Tabs.Projects&&vm.active.id!=old&&vm.draft.isEmpty())
   check(vm.prefs.getString("draft.$old",null)=="Первое сообщение")
   check(vm.chats.any{it.id==old})
  }
 }

 @Test fun oledScrollsUnderTheToolbarWithoutASecondCanvasEdge(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(theme=ThemeMode.OLED,motion=Motion.OFF,ambient=false)}
  val message="Начало длинного сообщения без обрезки"+"\n".repeat(50)+"Конец"
  vm.active=ThreadData(lines=listOf(Line("user",message)))
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val list=ui.onNode(hasScrollToIndexAction())
  val menu=ui.onNodeWithContentDescription("Меню").getUnclippedBoundsInRoot()
  val page=list.getUnclippedBoundsInRoot()
  check(page.top<menu.top)
  // The blank part of the bubble spans the toolbar while pinned to the tail.
  // Its colour must fade gradually across the old canvas boundary.
  ui.runOnIdle{
   val v=ui.activity.window.decorView
   val frame=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
   v.draw(Canvas(frame))
   fun sample(y:Int):Int{
    val pixel=frame.getPixel(v.width/2,((page.top.value+y)*v.resources.displayMetrics.density).toInt())
    return android.graphics.Color.red(pixel)+android.graphics.Color.green(pixel)+android.graphics.Color.blue(pixel)
   }
   val levels=listOf(2,34,60,95).map(::sample)
   frame.recycle()
   check(levels.zipWithNext().all{(a,b)->a<b}){"Unexpected OLED fade: $levels"}
  }
  list.performTouchInput{swipeDown()}
  list.performScrollToIndex(0)
  check(ui.onNodeWithText(message).getUnclippedBoundsInRoot().top>menu.bottom+16.dp)
  ui.onNodeWithContentDescription("Действия чата").performClick()
  ui.onNodeWithText("Найти в чате").performClick()
  ui.onNodeWithText("Найти сообщение").assertIsDisplayed()
  ui.onNodeWithText("Готово").performClick()
  ui.runOnIdle{vm.appearance.update{copy(theme=ThemeMode.DARK)}}
  val start=list.getUnclippedBoundsInRoot().top
  check(start in menu.bottom..menu.bottom+8.dp)
 }

 @Test fun darkHeaderUsesThePaletteAndCanvasMovesWithTheChat(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(theme=ThemeMode.DARK,motion=Motion.FULL)}
  var ground=0
  var panel=0
  ui.setContent{PocketTheme(vm.appearance){ground=Ground.toArgb();panel=Panel.toArgb();Root(vm)}}
  val header=ui.onNodeWithContentDescription("Меню").fetchSemanticsNode().boundsInWindow.center.y.toInt()
  fun colors(corner:Boolean=false)=ui.runOnIdle{
   val v=ui.activity.window.decorView
   val frame=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
   v.draw(Canvas(frame))
   val offset=(v.resources.displayMetrics.density*3).toInt()
   val sample=if(corner)frame.getPixel(offset,header*2+offset) else frame.getPixel(v.width/2,v.height/4)
   (frame.getPixel(v.width/2,header) to sample).also{frame.recycle()}
  }
  val (graphiteHeader,graphiteChat)=colors()
  check(graphiteHeader==panel&&graphiteChat==ground&&panel!=ground)
  // Switching palettes preserves the header, canvas and rounded cutout roles.
  ui.runOnIdle{vm.appearance.update{copy(pack=ThemePack.NORD)}}
  ui.mainClock.advanceTimeBy(600)
  val (top,chat)=colors()
  check(top==panel&&chat==ground&&panel!=ground)
  check(colors(corner=true).second==panel)
  val dock=ui.onNodeWithContentDescription("Чат")
  dock.performTouchInput{down(center);moveTo(center.copy(x=center.x+width*2f))}
  ui.mainClock.advanceTimeBy(600)
  // Both layers recede together. The toolbar must remain visible even
  // with the pointer two tabs away instead of fading to a blank screen.
  check(colors(corner=true)==(panel to ground))
  dock.performTouchInput{up()}
  ui.onNodeWithContentDescription("Провайдеры").assertIsSelected()
 }

 @Test fun tabHeadersHaveMatchingTouchTargets(){
  val vm=start()
  var left:androidx.compose.ui.unit.DpRect?=null
  for((tab,action) in listOf(Tabs.Projects to "Новый проект",Tabs.Chat to "Действия чата",
    Tabs.Settings to "Поиск в настройках",Tabs.Providers to "Свой сервер")){
   ui.runOnIdle{vm.tab=tab}
   val menu=ui.onNodeWithContentDescription("Меню").assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
    .getUnclippedBoundsInRoot()
   if(left==null)left=menu else check(left==menu)
   val button=ui.onNodeWithContentDescription(action).assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
    .getUnclippedBoundsInRoot()
   check(button.top==menu.top)
   val first=when(tab){
    Tabs.Projects->{ui.onNodeWithText("Все").assertDoesNotExist();ui.onNodeWithText("Закреплённые").assertDoesNotExist();ui.onNode(hasSetTextAction())}
    Tabs.Providers->ui.onNode(hasSetTextAction())
    Tabs.Settings->ui.onNodeWithText("Среда OMP",substring=true)
    else->continue
   }
   check(first.getUnclippedBoundsInRoot().top-menu.bottom>=18.dp){"Crowded header on $tab"}
  }
 }
}
