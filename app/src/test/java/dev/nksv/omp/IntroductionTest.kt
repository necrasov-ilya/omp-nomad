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
class IntroductionTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
 private val vm by lazy{Pocket(ui.activity).also{
  it.appearance.update{copy(motion=Motion.OFF)}
  it.prefs.edit().putString("locale","ru").apply()
  Language.load(ui.activity)
 }}
 private fun start(){ui.setContent{BivakApp(vm)}}
 private fun save(name:String){
  ui.waitForIdle()
  ui.runOnIdle{
   val v=ui.activity.window.decorView
   val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
   v.draw(Canvas(b))
   val dir=File("build/screens").also{it.mkdirs()}
   File(dir,"$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,95,it)}
  }
 }
 @Test fun remoteOptionDoesNotStartLocalDownload(){
  start()
  ui.onNodeWithText("Привет, я Bivak",substring=true).assertIsDisplayed()
  save("FirstRun")
  ui.onNodeWithText("Подключить компьютер").performClick()
  ui.onNodeWithText("Сканировать QR-код").assertIsDisplayed()
  ui.runOnIdle{check(!vm.setup.ready&&!vm.setup.active);ui.activity.onBackPressedDispatcher.onBackPressed()}
  ui.onNodeWithText("Подключить компьютер").assertIsDisplayed()
  check(Introduction(vm.prefs).stage==Stage.Device)
 }
 @Test fun localSetupKeepsOptionsAndRestoresWithoutEnablingAmbient(){
  Pocket::class.java.getDeclaredMethod("setSetup",Setup::class.java).apply{isAccessible=true}.invoke(vm,Setup("OK",ready=true))
  start()
  ui.onNodeWithText("На телефоне").performClick()
  ui.onNodeWithText("Повседневные задачи").performClick()
  ui.onNodeWithText("Добавить").performClick()
  ui.onNodeWithText("Это всё").performClick()
  ui.onNodeWithText("Exa MCP").performClick()
  ui.onNodeWithText("Включить").performClick()
  check(vm.advancedTools&&vm.editing&&vm.approval==Approval.Manual)
  check(vm.search.service==SearchService.Exa)
  ui.onNodeWithText("Позже").performClick()
  check(Introduction(vm.prefs).stage==Stage.Style)
  ui.onNodeWithText("Без подсветки").performClick()
  if(vm.intro.stage==Stage.Notify)ui.onNodeWithText("Позже").performClick()
  ui.onNodeWithText("Начать").performClick()
  ui.onNodeWithContentDescription("Новый чат").assertIsDisplayed()
  check(Introduction(vm.prefs).stage==Stage.Finished&&!vm.appearance.look.ambient)
 }
 @Test fun englishLaunchAndReturnToSettings(){
  vm.intro.move(Stage.Finished)
  vm.tab=Tabs.Settings
  vm.prefs.edit().putString("locale","en").apply()
  Language.load(ui.activity)
  start()
  ui.onNodeWithText("Storage").assertIsDisplayed()
  ui.onNodeWithContentDescription("Search settings").assertIsDisplayed()
  save("SettingsEN")
  ui.onNodeWithText("Language").performClick()
  ui.onNodeWithText("Хранилище").assertIsDisplayed()
 }
 @Test fun storageAndCollabAreAccessibleWithoutInstallingAlpine(){
  vm.intro.move(Stage.Finished)
  vm.tab=Tabs.Settings
  vm.prefs.edit().putString("locale","en").apply()
  Language.load(ui.activity)
  vm.engine.toolCaches.mkdirs()
  File(vm.engine.toolCaches,"cache").writeBytes(ByteArray(8192))
  File(vm.engine.workspace,"notes").writeText("Keep this file.")
  start()
  ui.onNodeWithText("Storage").performClick()
  ui.waitUntil(5000){ui.onAllNodesWithText("Available on device",substring=true).fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithText("Available on device",substring=true).assertIsDisplayed()
  save("Storage")
  ui.runOnIdle{vm.sheet=PocketSheet.None}
  ui.onNodeWithText("Collab").performClick()
  ui.onNodeWithText("Scan QR code").assertIsDisplayed()
  ui.onNodeWithText("Show in chats").assertIsDisplayed()
  save("Collab")
  ui.runOnIdle{check(!vm.setup.ready&&!vm.setup.active)}
 }
 @Test fun customAccentAndSpeedSurviveRestart(){
  val red=0xfffa3218.toInt()
  vm.appearance.update{copy(accent=Accent.CUSTOM,custom=red,recentColors=listOf(red),speed=Speed.FAST,backdrop=Backdrop.TERRAIN)}
  val look=Appearance(vm.prefs).look
  check(look.custom==red&&look.recentColors.single()==red&&look.speed==Speed.FAST)
  check(look.effective(false).motion==Motion.OFF)
 }
}
