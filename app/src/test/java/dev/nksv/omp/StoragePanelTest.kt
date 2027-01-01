package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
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
class StoragePanelTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
 private val vm by lazy{Pocket(ui.activity).also{
  it.appearance.update{copy(motion=Motion.OFF)}
  it.prefs.edit().putString("locale","ru").apply()
  Language.load(ui.activity)
  it.panel=PocketPanel.Storage
 }}
 private val attached=mutableStateOf(true)
 @After fun dispose(){
  ui.runOnIdle{attached.value=false}
  ui.waitForIdle()
  androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
 }
 private fun start(){
  val pocket=vm
  ui.setContent{if(attached.value)PocketTheme(pocket.appearance){StoragePanel(pocket)}}
  ui.waitUntil(10000){ui.onAllNodesWithTag("storage-chart").fetchSemanticsNodes().isNotEmpty()}
 }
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
 private fun scroll(tag:String){
  ui.onNodeWithTag("storage-list").performScrollToNode(hasTestTag(tag))
  ui.onNodeWithTag(tag).performScrollTo()
 }
 @Test fun breakdownAndToolSets(){
  val env=vm.engine
  fun seed(root:File,path:String,size:Int){
   root.mkdirs()
   File(root,path).writeBytes(ByteArray(size))
  }
  seed(env.root,"sample",4200000)
  seed(env.toolCaches,"cache",620000)
  seed(env.downloads,"partial",83000)
  seed(File(vm.ctx.noBackupFilesDir,"tinyasr"),"sample",350000)
  repeat(22){seed(env.folder(vm.active.workspaceId),"notes-$it.txt",35000)}
  start()
  ui.onNodeWithText("Хранилище").assertIsDisplayed()
  save("StorageOverview")
  scroll("storage-tools")
  save("StorageOptions")
  ui.onNodeWithText("Наборы инструментов").performClick()
  ui.onNodeWithText("Python + pip").assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithText("Крупные файлы").performClick()
  ui.onNodeWithTag("storage-list").performScrollToNode(hasText("Показать ещё"))
  ui.onNodeWithText("Показать ещё").performClick()
  ui.onNodeWithText("Показать ещё").assertDoesNotExist()
 }
 @Test fun clearSelectedCategoryKeepsDownloadsAndProjects(){
  val env=vm.engine
  val cache=File(env.toolCaches.apply{mkdirs()},"cache").apply{writeText("data")}
  val partial=File(env.downloads.apply{mkdirs()},"partial").apply{writeText("keep")}
  val project=File(env.folder(vm.active.workspaceId),"notes.txt").apply{writeText("keep")}
  start()
  ui.onNodeWithText("Очистить кеш ·",substring=true).performScrollTo().performClick()
  val dialog=hasAnyAncestor(isDialog())
  ui.onNode(dialog and hasText("Временные файлы")).performClick()
  ui.onNode(dialog and hasText("Очистить ·",substring=true)).performClick()
  ui.waitUntil(5000){!cache.exists()&&ui.onAllNodesWithText("Очистить кеш · 4",substring=true).fetchSemanticsNodes().isNotEmpty()}
  ui.onNode(hasText("Очистить кеш ·",substring=true) and isEnabled()).assertExists()
  check(partial.readText()=="keep"&&project.readText()=="keep")
 }
 @Config(sdk=[35],qualifiers="ru-rRU-w320dp-h568dp-320dpi")
 @Test fun limitsApplyOnReleaseOnNarrowScreens(){
  start()
  scroll("storage-limit")
  val limit=ui.onNodeWithTag("storage-limit")
  limit.performTouchInput{
   down(Offset(width*.2f,centerY))
   moveTo(Offset(width*.8f,centerY))
  }
  ui.runOnIdle{check(!vm.prefs.contains(CacheMbKey))}
  limit.performTouchInput{up()}
  ui.waitUntil(5000){vm.prefs.getInt(CacheMbKey,-1)==10240}
  scroll("storage-age")
  ui.waitUntil(5000){ui.onAllNodes(hasTestTag("storage-age") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithTag("storage-age").performTouchInput{click(Offset(width*.06f,centerY))}
  ui.waitUntil(5000){vm.prefs.getInt(CacheDaysKey,-1)==3}
  ui.waitUntil(5000){ui.onAllNodes(hasTestTag("storage-age") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
  save("StorageNarrow")
 }
}
