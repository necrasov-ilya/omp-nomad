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

 @Test fun computerShowsLiveAndRecentChatsAndLaunchesInPlace(){
  val vm=Pocket(ui.activity)
  vm.prefs.edit().putString("locale","ru").apply()
  Language.load(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF)}
  val pc=BridgePair.local("relay.bivak.workers.dev","MacBook Pro",ByteArray(32))
  val live=json("id" to "macbook37","generation" to 1,"sessionId" to "dev","title" to "Новый экран проекта",
   "project" to "bivak","model" to "GPT-5","busy" to true,"access" to "control")
  val recent=json("sessionId" to "3bd2780a-7acb-4c0c-9118-d2b3a5cc8d8a","title" to "Тесты сканера",
   "project" to "bivak","model" to "Sonnet","busy" to false)
  val directory=BridgeDirectory{_,_->json("name" to pc.name,"project" to "bivak","canCreate" to true,
   "sessions" to org.json.JSONArray().put(live),"history" to org.json.JSONArray().put(recent))}
  val actions=mutableListOf<String?>()
  ui.setContent{
   PocketTheme(vm.appearance){
    Surface(Modifier.fillMaxSize(),color=Ground){
     Column{
      Head(pc.name,onBack={})
      Column(Modifier.padding(horizontal=16.dp)){
       ComputerRooms(vm,pc,null,false,true,{},{},{},{actions.add(it)},directory){actions.add(it.sessionId)}
      }
     }
    }
   }
  }
  ui.onNodeWithText("Новый диалог").assertIsDisplayed().performClick()
  ui.onNodeWithText("Новый экран проекта").performClick()
  ui.onNodeWithText("Тесты сканера").performClick()
  ui.runOnIdle{
   check(actions==listOf(null,"dev",recent.getString("sessionId")))
   val view=ui.activity.window.decorView
   val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
   view.draw(Canvas(bitmap))
   val dir=File("build/screens").also{it.mkdirs()}
   File(dir,"ComputerChats.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,95,it)}
  }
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
  val code=json("v" to 2,"url" to "https://relay.bivak.workers.dev","name" to "Office","key" to "A".repeat(43),
   "expires" to System.currentTimeMillis()/1000+120,"public" to "BGsX0fLhLEJH-Lzm5WOkQPJ3A32BLeszoPShOUXYmMKWT-NC4v4af5uO5-tKfA-eFivOM1drMV7Oy7ZAaDe_UfU")
  ui.onNode(hasSetTextAction()).performTextInput("bivak://pair/v2#"+encoded(code.toString().toByteArray()))
  ui.onNodeWithText("Office  ·  relay.bivak.workers.dev").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Привязать").performScrollTo().assertIsEnabled()
  ui.onNode(hasSetTextAction()).performTextReplacement(retiredCode())
  ui.onNodeWithText("Создайте новый код в Bivak Bridge на Mac").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Привязать").assertDoesNotExist()
  ui.runOnIdle{
   check(vm.computers.all.isEmpty()&&vm.collab.all.isEmpty())
   ui.activity.onBackPressedDispatcher.onBackPressed()
  }
  ui.onNode(hasSetTextAction()).assertDoesNotExist()
  ui.waitForIdle()
 }
}
