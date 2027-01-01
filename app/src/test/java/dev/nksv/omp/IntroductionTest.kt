package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import java.net.UnknownHostException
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
 private fun ready(setup:Setup=Setup("OK",ready=true)){
  Pocket::class.java.getDeclaredMethod("setSetup",Setup::class.java).apply{isAccessible=true}.invoke(vm,setup)
 }
 private fun button(label:String)=ui.onNode(hasText(label) and hasClickAction())
 private fun start(){ui.setContent{BivakApp(vm)}}
 private fun save(name:String,dialog:Boolean=false){
  ui.waitForIdle()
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
   val dir=File("build/screens").also{it.mkdirs()}
   File(dir,"$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,95,it)}
  }
 }
 @Test fun providerPickerExtendsItsHeaderAcrossTheStatusBar(){
  ready()
  vm.intro.move(Stage.Providers)
  ui.runOnUiThread{WindowCompat.setDecorFitsSystemWindows(ui.activity.window,false)}
  lateinit var root:View
  ui.setContent{
   val view=LocalView.current
   SideEffect{root=view}
   BivakApp(vm)
  }
  button("Добавить").performClick()
  val top=92
  val bounds=WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(),Insets.of(0,top,0,0)).build()
  ui.runOnIdle{root.dispatchApplyWindowInsets(bounds)}
  ui.mainClock.advanceTimeBy(32)
  check(ui.onNodeWithText("Провайдеры").fetchSemanticsNode().boundsInRoot.top>=top)
  ui.runOnIdle{
   val pixels=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
   root.draw(Canvas(pixels))
   val tone=pixels.getPixel(8,top+8)
   check(tone!=android.graphics.Color.BLACK)
   for(y in 0 until top step 5)check(pixels.getPixel(8,y)==tone)
   pixels.recycle()
  }
 }
 @Test fun computerPagesSlideInAndReverseOnBack(){
  vm.appearance.update{copy(motion=Motion.FULL)}
  vm.intro.move(Stage.Finished)
  vm.tab=Tabs.Settings
  start()
  ui.waitForIdle()
  fun slide(title:String,forward:Boolean,action:()->Unit){
   ui.mainClock.autoAdvance=false
   try{
    action()
    ui.runOnIdle{Snapshot.sendApplyNotifications()}
    ui.mainClock.advanceTimeBy(80)
    val node=ui.onNodeWithText(title)
    val first=node.getUnclippedBoundsInRoot().left
    ui.mainClock.advanceTimeBy(96)
    val middle=node.getUnclippedBoundsInRoot().left
    ui.mainClock.advanceTimeBy(320)
    val end=node.getUnclippedBoundsInRoot().left
    check(if(forward)first>middle&&middle>end else first<middle&&middle<end){
     "$title did not slide: $first -> $middle -> $end"
    }
   }finally{ui.mainClock.autoAdvance=true}
  }
  fun back(){ui.onNodeWithContentDescription("Назад").performClick()}
  slide("Привязать компьютер",true){ui.onNodeWithText("Компьютеры").performClick()}
  slide("Сканировать QR-код",true){ui.onNodeWithText("Подключиться к диалогу").performClick()}
  slide("Привязать компьютер",false){back()}
  slide("Компьютеры",false){back()}
  ui.onNodeWithText("Компьютеры").performClick()
  ui.onNodeWithText("Подключиться к диалогу").performClick()
  ui.onNodeWithText("Сканировать QR-код").assertIsDisplayed()
  fun systemBack(){
   ui.runOnIdle{
    ui.activity.onBackPressedDispatcher.onBackPressed()
    Snapshot.sendApplyNotifications()
   }
   ui.waitForIdle()
  }
  systemBack()
  ui.onNodeWithText("Привязать компьютер").assertIsDisplayed()
  ui.runOnIdle{check(vm.panel==PocketPanel.Computers)}
  systemBack()
  ui.runOnIdle{check(vm.panel==PocketPanel.None&&vm.tab==Tabs.Settings)}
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
  ready()
  start()
  ui.onNodeWithText("На телефоне").performClick()
  ui.onNodeWithText("Повседневные задачи").performClick()
  ui.onNodeWithText("Добавить").performClick()
  ui.onNodeWithText("Это всё").performClick()
  ui.onNodeWithText("Exa MCP").performClick()
  ui.onNodeWithText("Включить").performClick()
  check(vm.advancedTools&&vm.editing&&vm.approval==Approval.Manual)
  check(vm.search.service==SearchService.Exa)
  button("Позже").performClick()
  check(Introduction(vm.prefs).stage==Stage.Style)
  ui.onNodeWithText("Без подсветки").performClick()
  if(vm.intro.stage==Stage.Notify)button("Позже").performClick()
  ui.onNodeWithText("Начать").performClick()
  ui.onNodeWithContentDescription("Новый чат").assertIsDisplayed()
  check(Introduction(vm.prefs).stage==Stage.Finished&&!vm.appearance.look.ambient)
 }
 @Config(sdk=[35],qualifiers="ru-rRU-w360dp-h630dp-port-320dpi")
 @Test fun sameSizeButtonsAndCompleteHistorySurviveShortScreen(){
  ready()
  start()
  button("На телефоне").performClick()
  val profiles=listOf("Повседневные задачи","Разработка","Расширенный набор")
  val rows=profiles.map{button(it).getUnclippedBoundsInRoot()}
  check(rows.map{it.right-it.left}.distinct().size==1&&rows.all{it.bottom-it.top==48.dp})
  check(rows.zipWithNext().all{(a,b)->b.top==a.bottom})
  save("SetupTools")
  button(profiles.first()).performClick()
  val add=button("Добавить").getUnclippedBoundsInRoot()
  val later=button("Позже").getUnclippedBoundsInRoot()
  check(add.top==later.top&&kotlin.math.abs(((add.right-add.left)-(later.right-later.left)).value)<1f&&add.bottom==later.bottom)
  save("SetupProviders")
  button("Позже").performClick()
  button("Exa MCP").performClick()
  button("Включить").performClick()
  button("Позже").performClick()
  button("Без подсветки").performClick()
  if(vm.intro.stage==Stage.Notify)button("Позже").performClick()
  ui.onNodeWithText("Всё готово",substring=true).assertIsDisplayed()
  save("SetupReview")
  val first=ui.onNodeWithText("Привет, я Bivak",substring=true)
  first.assertIsNotDisplayed()
  first.performScrollTo().assertIsDisplayed()
  ui.onNodeWithText(profiles.first()).assertIsDisplayed()
  val stored=Introduction(vm.prefs)
  check(stored.stage==Stage.Launch)
  listOf("На телефоне",profiles.first(),"Exa MCP","Команды, JavaScript и субагенты","Без подсветки").forEach{
   check(stored.transcript.contains("✓  $it"))
  }
  button("Начать").performClick()
  check(Introduction(vm.prefs).transcript==stored.transcript)
 }
 @Test fun setupFailureOffersRetryAndAnExitWithoutExposingDiagnostics(){
  val issue=installMessage(UnknownHostException("github.com no address"),InstallPart.Omp)
  val message=issue.text
  ready(Setup(issue=issue,part=InstallPart.Omp))
  vm.intro.move(Stage.Voice,"✓  На телефоне")
  start()
  ui.onNodeWithText("github.com",substring=true).assertDoesNotExist()
  ui.onNodeWithText(message).assertIsDisplayed()
  button("Повторить").assertIsDisplayed()
  save("SetupOffline")
  button("Позже").performClick()
  button("Без подсветки").performClick()
  if(vm.intro.stage==Stage.Notify)button("Позже").performClick()
  button("Продолжить без среды").performClick()
  ui.onNodeWithContentDescription("Новый чат").assertIsDisplayed()
  check(vm.prefs.getBoolean("runtime.postponed",false))
 }
 @Config(sdk=[35],qualifiers="ru-rRU-w360dp-h630dp-port-320dpi")
 @Test fun readingPastAnswersIsNotInterruptedByDownloadProgress(){
  ready(Setup("Alpine",5))
  val past=(1..30).joinToString("\n\n"){"Вопрос $it\n\n✓  Ответ $it"}
  vm.intro.move(Stage.Voice,past)
  start()
  button("Позже").assertIsDisplayed()
  val first=ui.onNodeWithText("Вопрос 1")
  first.assertIsNotDisplayed()
  ui.onNodeWithText("Ответ 30").performTouchInput{swipeDown()}
  first.performScrollTo().assertIsDisplayed()
  ui.runOnIdle{ready(Setup("OMP",27))}
  ui.waitForIdle()
  first.assertIsDisplayed()
  button("Позже").performScrollTo().performClick()
  button("Без подсветки").assertIsDisplayed()
  check(Introduction(vm.prefs).transcript.startsWith(past))
 }

 @Test fun onlyExplicitRestartClearsPreviousAnswers(){
  val state=vm.intro
  val old="✓  Ответ 1\n\n"+"✓  Сохранено\n\n".repeat(730)
  state.move(Stage.Notify,old)
  state.move(Stage.Launch)
  state.move(Stage.Finished)
  check(Introduction(vm.prefs).transcript==old)
  state.restart()
  check(Introduction(vm.prefs).transcript.isEmpty())
 }

 @Test fun responseHapticsOpensWithoutChangingSelection(){
  vm.intro.move(Stage.Finished)
  vm.tab=Tabs.Settings
  vm.feedback=1
  start()
  val open=ui.onNodeWithText("Вибрация ответа")
  open.performScrollTo().performClick()
  ui.runOnIdle{check(vm.feedback==1&&vm.sheet==PocketSheet.ResponseHaptics)}
  val medium=ui.onNode(hasAnyAncestor(isDialog()) and hasText("Средняя"))
  medium.performClick().assertIsSelected()
  ui.runOnIdle{check(vm.prefs.getInt("answerTouch",-1)==2)}
  save("ResponseHaptics",true)
  ui.onNode(hasAnyAncestor(isDialog()) and hasText("Нет")).performClick()
  ui.runOnIdle{check(vm.feedback==0)}
 }

 @Test fun quietAsciiStaysBehindTheText(){
  val stops=Strength.entries.map{asciiOpacity(it.factor)}
  check(stops[0]<.08f&&stops[1]<.16f&&stops[2]<.3f)
  check(stops.zipWithNext().all{(a,b)->a<b})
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
  ui.onNodeWithText("Русский").assertIsDisplayed()
  ui.runOnIdle{check(Language.english&&vm.sheet==PocketSheet.Language)}
  save("Language",dialog=true)
  ui.onNode(hasAnyAncestor(isDialog()) and hasText("English")).performTouchInput{
   swipe(center,center.copy(x=center.x-width),durationMillis=310)
  }
  ui.runOnIdle{check(!Language.english);vm.sheet=PocketSheet.None}
  ui.onNodeWithText("Хранилище").assertIsDisplayed()
 }
 @Test fun changingLanguageRetranslatesAnExistingFailure(){
  vm.intro.move(Stage.Finished)
  vm.tab=Tabs.Settings
  val issue=installMessage(java.io.EOFException(),InstallPart.Omp)
  ready(Setup(issue=issue,part=InstallPart.Omp))
  check(vm.setup.error==issue.ru)
  start()
  ui.onNodeWithText("Язык").performClick()
  ui.onNodeWithText("English").performClick()
  ui.runOnIdle{check(vm.setup.error==issue.en);vm.sheet=PocketSheet.Runtime}
  ui.onNodeWithText(issue.en).assertIsDisplayed()
  save("RuntimeEN",dialog=true)
  ui.onNodeWithText(issue.ru).assertDoesNotExist()
 }
 @Test fun transferShowsThroughputAndRemainingTime(){
  val state=Setup("OMP",34,part=InstallPart.Omp,bytesDone=125_000_000L,bytesTotal=356_000_000L,bytesPerSecond=4_000_000)
  ready(state)
  vm.intro.move(Stage.Voice,"✓  На телефоне")
  start()
  ui.onNodeWithText("125 / 356 МБ · 4,0 МБ/с · ≈ 58 с").assertIsDisplayed()
  check(state.copy(bytesPerSecond=0).transferLabel()=="125 / 356 МБ")
  check(state.copy(bytesDone=state.bytesTotal).transferLabel().isEmpty())
  ui.runOnIdle{Language.select(vm,2)}
  ui.onNodeWithText("125 / 356 MB · 4.0 MB/s · ≈ 58 s").assertIsDisplayed()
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
  ui.waitForIdle()
  ui.waitUntil(10000){ui.onAllNodesWithTag("storage-chart").fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithTag("storage-chart").assertIsDisplayed()
  ui.runOnIdle{check(vm.panel==PocketPanel.Storage);ui.activity.onBackPressedDispatcher.onBackPressed()}
  ui.onNodeWithText("Computers").performClick()
  ui.onNodeWithText("Pair computer").assertIsDisplayed()
  ui.onNodeWithText("Show in chats").assertIsDisplayed()
  save("Computers")
  ui.onNodeWithText("Show in chats").performClick()
  ui.runOnIdle{check(!vm.collab.showInChat)}
  ui.onNodeWithText("Connect to chat").performClick()
  ui.onNodeWithText("Scan QR code").assertIsDisplayed()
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
