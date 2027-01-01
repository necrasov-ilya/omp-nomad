package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-port-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class IntroSearchTest {
 @get:Rule(order=0) internal val snapshots=PausedSnapshotRule()
 @get:Rule(order=1) val ui=createAndroidComposeRule<ComponentActivity>()
 private val vm by lazy{Pocket(ui.activity)}
 private fun start(english:Boolean=false){
  vm.appearance.update{copy(motion=Motion.OFF,theme=if(english)ThemeMode.LIGHT else ThemeMode.DARK)}
  vm.prefs.edit().putString("locale",if(english)"en" else "ru").apply()
  Language.load(ui.activity)
  Pocket::class.java.getDeclaredMethod("setSetup",Setup::class.java).apply{isAccessible=true}
   .invoke(vm,Setup(ready=true))
  vm.intro.move(Stage.Search,if(english)"✓  On this phone" else
   "Привет, я Bivak 0.2.0.\n\nГде будем работать?\n\n✓  На телефоне\n\nДавайте подключим первого провайдера.\n\n✓  ChatGPT")
  ui.setContent{BivakApp(vm)}
 }
 private fun button(label:String)=ui.onNode(hasText(label) and hasClickAction())
 private fun save(name:String,dialog:Boolean=false){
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
   val folder=File("build/screens").also{it.mkdirs()}
   File(folder,"$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,95,it)}
  }
 }
 @Test fun pickerOverlaysTheConversationAndRecordsOnlyAnExplicitSelection(){
  vm.accounts=setOf("oauth-openai-codex","openai")
  start()
  val original=vm.intro.transcript
  button("ChatGPT").assertIsDisplayed()
  button("OpenAI API").assertDoesNotExist()
  save("SetupSearch")
  button("Другой сервис").performClick()
  save("SetupSearchServices",dialog=true)
  button("OpenAI API").performClick()
  ui.onNodeWithText("Отмена").performClick()
  ui.onNodeWithContentDescription("Закрыть").performClick()
  button("Другой сервис").assertIsDisplayed()
  check(vm.intro.stage==Stage.Search&&vm.intro.transcript==original&&vm.search==SearchChoice())
  button("Другой сервис").performClick()
  button("DuckDuckGo").performScrollTo().performClick()
  button("Включить").assertIsDisplayed()
  check(vm.intro.stage==Stage.Agent&&vm.sheet==PocketSheet.None)
  check(vm.search==SearchChoice(SearchService.Duck))
  check(Introduction(vm.prefs).transcript==original+"\n\nГде искать информацию?\n\n✓  DuckDuckGo")
  ui.onNodeWithText("Дальше").assertDoesNotExist()
 }
 @Config(sdk=[35],qualifiers="en-rUS-w320dp-h568dp-320dpi")
 @Test fun closingAnEditorKeepsTheOldChoiceAndReapplyingItAdvances(){
  val old=SearchChoice(SearchService.Exa)
  vm.chooseSearch(old)
  start(english=true)
  val log=vm.intro.transcript
  button("Other service").performScrollTo().performClick()
  button("Exa").performScrollTo().performClick()
  ui.onNodeWithText("API key").performClick()
  ui.onNodeWithText("Enter your Exa key").performTextInput("draft")
  ui.onNodeWithContentDescription("Close").performClick()
  button("Other service").assertIsDisplayed()
  check(vm.search==old&&vm.intro.transcript==log&&vm.intro.stage==Stage.Search)
  button("Other service").performClick()
  button("Exa").performScrollTo().performClick()
  save("SetupSearchExa",dialog=true)
  button("Use Exa").performScrollTo().performClick()
  button("Enable").assertIsDisplayed()
  check(vm.intro.stage==Stage.Agent&&vm.intro.transcript.endsWith("✓  Exa MCP"))
  check(vm.search==old&&!vm.vault.has(SearchService.Exa.vaultId))
 }
 @Test fun launcherSymbolFitsTheSafeCircle(){
  val image=Bitmap.createBitmap(432,432,Bitmap.Config.ARGB_8888)
  ui.activity.getDrawable(R.drawable.bivak_launcher)!!.apply{
   setBounds(0,0,image.width,image.height)
   draw(Canvas(image))
  }
  val pixels=IntArray(432*432)
  image.getPixels(pixels,0,432,0,0,432,432)
  val radius=pixels.indices.filter{pixels[it] ushr 24>0}.maxOf{
   kotlin.math.hypot(it%432-215.5,it/432-215.5)
  }
  // 108 dp adaptive canvas at 4x density. The safe circle is 66 dp across.
  check(radius<=132.0){"Icon extends beyond the safe circle: $radius"}
 }
}
