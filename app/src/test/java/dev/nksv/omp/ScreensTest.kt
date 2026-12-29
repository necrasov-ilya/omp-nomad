package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ScreensTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
 private fun save(s:String,dialog:Boolean=false){
  ui.waitForIdle()
  val folder=File("build/screens").also{it.mkdirs()}
  ui.runOnIdle{
   val v=ui.activity.window.decorView
   val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
   val canvas=Canvas(b)
   v.draw(canvas)
   if(dialog){
    val overlay=android.view.inspector.WindowInspector.getGlobalWindowViews().last()
    check(overlay!==v)
    val pos=IntArray(2)
    overlay.getLocationOnScreen(pos)
    canvas.translate(pos[0].toFloat(),pos[1].toFloat())
    overlay.draw(canvas)
   }
   File(folder,"$s.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,95,it)}
  }
 }
 @Test fun tour(){
  val vm=Pocket(ui.activity)
  vm.models=catalog(ui.activity)
  check(vm.models.size>700)
  ui.setContent { PocketTheme(vm.appearance){ Root(vm) } }
  ui.onNodeWithText("Мои проекты").assertIsDisplayed()
  save("Home")
  ui.onNodeWithText("Подключить провайдера").performClick()
  ui.onNodeWithText("OpenCode").assertIsDisplayed()
  save("Providers")
  ui.onNodeWithText("OpenCode").performClick()
  ui.onNodeWithText("Кредиты").performClick()
  ui.onNodeWithText("OpenCode Zen").assertExists()
  ui.onNodeWithText("Go").performClick()
  ui.waitForIdle()
  save("Connection",true)
  check(vm.picked.name=="OpenCode Go"&&vm.sheet=="connection")
  ui.runOnIdle {vm.sheet="";vm.tab=0}
  ui.onNodeWithText("Мои проекты").performClick()
  ui.onNodeWithText("Новый проект").performClick()
  ui.onNodeWithText("Название проекта").performTextInput("Атлас")
  ui.onNodeWithText("Создать проект").performClick()
  ui.onNodeWithText("Атлас").assertIsDisplayed()
  ui.runOnIdle{
   val first=vm.active
   val folder=vm.home
   val file=File(folder,"one.txt").apply{writeText("one")}
   vm.updateDraft("Первый")
   vm.newChat()
   check(vm.home==folder && vm.active.id!=first.id && vm.draft.isEmpty())
   vm.remove(first)
   check(vm.home==folder && file.readText()=="one")
   vm.newChat(null)
   check(vm.home!=folder)
  }
  ui.runOnIdle{vm.panel="settings"}
  save("Settings")
  ui.onNodeWithText("Доступ к командам").performClick()
  ui.onNodeWithText("Авто").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Automatic)}
  ui.onNodeWithText("Полный").performClick()
  ui.onNodeWithText("Отмена").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Automatic)}
  ui.onNodeWithText("Полный").performClick()
  ui.onNodeWithText("Разрешить").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Full);vm.toggle("editing",false);check(vm.approval==Approval.Manual);vm.sheet=""}
  ui.onNodeWithText("Рассуждения").performClick()
  ui.runOnIdle{check(vm.showThinking)}
  ui.onNodeWithText("Агент OMP").performClick()
  ui.onNodeWithText("Субагенты и JavaScript").performClick()
  ui.onNodeWithText("Память OMP").performClick()
  ui.runOnIdle{
   check(vm.advancedTools&&vm.nativeMemory)
   val readOnly=Access(vm.editing,vm.approval,vm.advancedTools,vm.nativeMemory)
   check(readOnly.tools(listOf("new_context")).none{it in listOf("write","bash","new_context","task","eval","retain")})
   vm.toggle("editing",true)
  }
  ui.onNodeWithText("Слова").performClick()
  ui.onNodeWithText("workflowz",substring=true).assertExists()
  ui.runOnIdle{vm.panel="settings"}
  ui.onNodeWithText("Оформление").performClick()
  ui.onNodeWithText("Светлая").performClick()
  ui.onNodeWithText("Акцент").assertIsDisplayed()
  save("Appearance")
  ui.onNodeWithText("Светлая").assertIsDisplayed()
  ui.runOnIdle{vm.panel="";vm.newChat();vm.accounts=setOf(vm.picked.id)
   val candidate=vm.models.first{it.source==vm.picked.id&&"high" in it.thinking}
   vm.chosen=candidate.key;vm.effort="high";vm.pickModels()}
  ui.onNodeWithText("Готово").assertIsDisplayed()
  save("Picker",true)
  ui.onNodeWithText("Готово").performClick()
  ui.waitForIdle()
  check(vm.current?.source==vm.picked.id)
  ui.runOnIdle{vm.pending=json("id" to "test","method" to "select","title" to "Allow tool: write\nPath: hello.txt\nContent:\nHello world","approval" to true,"options" to org.json.JSONArray(listOf("Approve","Approve write for this session","Deny")))}
  ui.onNodeWithText("Отклонить").assertIsDisplayed()
  save("Approval",true)
  ui.runOnIdle{vm.pending=null}
  ui.onNodeWithContentDescription("Меню").performClick()
  save("Drawer")
 }
}
