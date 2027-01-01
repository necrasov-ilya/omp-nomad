package dev.nksv.omp

import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w360dp-h630dp-port-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class CollabPanelTest {
 @get:Rule(order=0) internal val snapshotUpdates=PausedSnapshotRule()
 @get:Rule(order=1) val ui=createAndroidComposeRule<ComponentActivity>()

 private fun retiredCode():String{
  val data=json("v" to 1,"url" to "https://bivak-relay.evart2006.workers.dev","name" to "MacBook","key" to "A".repeat(43))
  return "bivak://pair/v1#"+java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(data.toString().toByteArray())
 }
 @Test fun retiredComputerOffersPairingAndForgetRequiresConfirmation(){
  val vm=Pocket(ui.activity)
  vm.prefs.edit().putString("locale","ru").apply()
  Language.load(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF)}
  val pc=requireNotNull(BridgePair.parse(retiredCode()))
  var scanned=false
  ui.setContent{
   PocketTheme(vm.appearance){
    Surface(Modifier.fillMaxSize(),color=Ground){
     Column{
      Head(pc.name,onBack={})
      Column(Modifier.padding(horizontal=16.dp)){
       ComputerRooms(vm,pc,null,false,true,{},{},{scanned=true}){error("Unexpected room")}
      }
     }
    }
   }
  }
  ui.waitUntil(5000){ui.onAllNodesWithText("Привязать заново").fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithText("Адрес устарел").assertIsDisplayed()
  ui.onNodeWithText("relay.bivak.workers.dev",substring=true).assertIsDisplayed()
  ui.onNodeWithText("Повторить подключение").assertDoesNotExist()
  ui.runOnIdle{
   val view=ui.activity.window.decorView
   val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
   view.draw(Canvas(bitmap))
   val dir=File("build/screens").also{it.mkdirs()}
   File(dir,"ComputerReconnect.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,95,it)}
  }
  ui.onNodeWithText("Забыть компьютер").performClick()
  ui.onNodeWithText("Забыть компьютер?").assertIsDisplayed()
  ui.onNodeWithText("Отмена").performClick()
  ui.onNodeWithText("Привязать заново").performClick()
  ui.runOnIdle{check(scanned)}
 }

 @Test fun scannerIsPrimaryAndManualLinksNeedConfirmation(){
  val vm=Pocket(ui.activity)
  vm.prefs.edit().putString("locale","ru").apply()
  Language.load(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF)}
  ui.setContent{PocketTheme(vm.appearance){CollabPanel(vm)}}
  ui.onNodeWithText("Сканировать QR-код").assertIsDisplayed().assertIsEnabled()
  ui.onNodeWithText("Подключиться").assertDoesNotExist()
  ui.onNode(hasSetTextAction()).assertDoesNotExist()
  for(command in listOf("/collab","/collab view")){
   ui.onNodeWithText(command).assertIsDisplayed().performClick()
   ui.runOnIdle{
    val clipboard=ui.activity.getSystemService(ClipboardManager::class.java)
    check(clipboard.primaryClip?.getItemAt(0)?.text?.toString()==command)
   }
  }
  ui.onNodeWithText("Ввести ссылку или код").performClick()
  val field=ui.onNode(hasSetTextAction())
  field.performTextInput("invalid")
  ui.onNodeWithText("Подключиться").assertDoesNotExist()
  field.performTextReplacement("abcdefghij."+"A".repeat(43))
  ui.onNodeWithText("my.omp.sh  ·  Только чтение").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Подключиться").performScrollTo().assertIsEnabled()
  ui.runOnIdle{
   check(vm.collab.all.isEmpty())
   ui.activity.onBackPressedDispatcher.onBackPressed()
  }
  ui.onNode(hasSetTextAction()).assertDoesNotExist()
  ui.onNodeWithText("Показывать в чатах").assertDoesNotExist()
  ui.onNodeWithText("Ввести ссылку или код").performClick()
  val code=json("v" to 1,"url" to "https://bridge.example","name" to "Office","key" to "A".repeat(43))
  ui.onNode(hasSetTextAction()).performTextInput("bivak://pair/v1#"+java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(code.toString().toByteArray()))
  ui.onNodeWithText("Office  ·  bridge.example").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Привязать").performScrollTo().assertIsEnabled()
  ui.onNode(hasSetTextAction()).performTextReplacement(retiredCode())
  ui.onNodeWithText("Привязать заново").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Привязать").assertDoesNotExist()
  ui.runOnIdle{
   check(vm.computers.all.isEmpty()&&vm.collab.all.isEmpty())
   ui.activity.onBackPressedDispatcher.onBackPressed()
  }
  ui.onNode(hasSetTextAction()).assertDoesNotExist()
  ui.waitForIdle()
 }
}
