package dev.nksv.omp

import android.content.pm.PackageInfo
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowWebView

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="ru-rRU-w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class FigureLifecycleTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Before fun installWebView(){
  // Without a provider Robolectric only exercises the missing-WebView placeholder.
  ShadowWebView.setCurrentWebViewPackage(PackageInfo().apply{packageName="com.android.webview"})
 }

 private fun web():WebView?{
  fun find(view:View):WebView?{
   if(view is WebView)return view
   if(view is ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i))?.let{return it}
   return null
  }
  return find(ui.activity.window.decorView)
 }

 private fun openReply(interrupted:Boolean=false){
  val vm=Pocket(ui.activity)
  val reply=Line("agent","Что такое рассеяние?\n\n```interactive\n<title>Рэлей</title><input type=range><canvas id=c></canvas><script>window.c.width=100</script>\n```\nГотово.")
  val saved=ThreadData(title="Оптика",lines=listOf(Line("user","Покажи эффект Рэлея"),reply),running=interrupted)
  val chat=ThreadData.read(saved.asJson())
  vm.chats=listOf(chat)
  vm.active=chat
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
 }

 // Robolectric's WebView measures 0 x 0 without Chromium. Inspect the native
 // events at its real AndroidView host, under the drawer and scrolling history.
 private fun host(view:WebView)=ui.runOnIdle{
  (view.parent as ViewGroup).also{check(it.width>0&&it.height>0)}
 }

 @Test fun widgetDragsReachTheSameWebViewInlineExpandedAndAfterCancellation(){
  openReply()
  ui.waitUntil(10000){web()!=null}
  val view=web()!!
  val moves=mutableListOf<Float>()
  val events=mutableListOf<Int>()
  fun drag(full:Boolean=false,abort:Boolean=false){
   val surface=host(view)
   val target=if(full)ui.onNode(isDialog()) else ui.onRoot()
   val origin=target.fetchSemanticsNode().boundsInWindow.topLeft
   val start=ui.runOnIdle{
    moves.clear();events.clear()
    surface.setOnTouchListener{_,event->
     events.add(event.actionMasked)
     if(event.actionMasked==MotionEvent.ACTION_MOVE)moves.add(event.x/surface.width)
     true
    }
    val pos=IntArray(2)
    surface.getLocationInWindow(pos)
    Offset(pos[0]+surface.width*.12f,pos[1]+surface.height*.5f)-origin
   }
   val span=surface.width*.74f
   target.performTouchInput{
    down(start)
    for(i in 1..6)moveTo(start+Offset(span*i/6,2f*i))
   }
   ui.runOnIdle{
    assertEquals("Host $surface start=$start full=$full",MotionEvent.ACTION_DOWN,events.firstOrNull())
    assertTrue("Widget lost horizontal drag: $events $moves",moves.size>=4&&moves.last()>.8f)
    assertFalse(MotionEvent.ACTION_CANCEL in events)
   }
   target.performTouchInput{if(abort)cancel() else up()}
   ui.runOnIdle{assertEquals(if(abort)MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP,events.last())}
  }
  drag(abort=true)
  drag()
  ui.onNodeWithText("Найти чат").assertDoesNotExist()
  ui.onNodeWithContentDescription("Развернуть визуализацию").performClick()
  drag(full=true)
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.waitUntil(10000){web()===view}
  drag()
  // An unrelated swipe must still open the drawer after up/cancel.
  ui.onRoot().performTouchInput{swipe(Offset(width*.06f,height*.12f),Offset(width*.94f,height*.12f),400)}
  ui.onNodeWithText("Найти чат").assertIsDisplayed()
 }

 @Test fun verticalSwipeOverInlineWidgetStillScrollsHistory(){
  val vm=Pocket(ui.activity)
  val line=Line("agent","```interactive\n<title>Ползунок</title><input type=range>\n```")
  vm.active=ThreadData(lines=listOf(Line("user","Текст\n".repeat(65)),line))
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.waitUntil(10000){web()!=null}
  val view=web()!!
  val surface=host(view)
  val root=ui.onRoot()
  val origin=root.fetchSemanticsNode().boundsInWindow.topLeft
  var cancelled=false
  val start=ui.runOnIdle{
   surface.setOnTouchListener{_,event->if(event.actionMasked==MotionEvent.ACTION_CANCEL)cancelled=true;true}
   val pos=IntArray(2)
   surface.getLocationInWindow(pos)
   Offset(pos[0]+surface.width*.5f,pos[1]+surface.height*.25f)-origin
  }
  val title=ui.onNodeWithText("Ползунок")
  val before=title.fetchSemanticsNode().boundsInRoot.top
  root.performTouchInput{swipe(start,start+Offset(2f,height*.14f),510)}
  assertTrue(cancelled)
  assertTrue(title.fetchSemanticsNode().boundsInRoot.top>before+20)
 }

 @Test fun tabTransitionReservesTheCardBeforeStartingChromium(){
  val vm=Pocket(ui.activity)
  vm.active=ThreadData(lines=listOf(Line("agent","```interactive\n<title>Линза</title><input type=range>\n```")))
  vm.tab=Tabs.Projects
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.waitForIdle()
  ui.mainClock.autoAdvance=false
  ui.onNodeWithContentDescription("Чат").performClick()
  ui.mainClock.advanceTimeBy(96)
  val card=ui.onNodeWithText("Линза")
  val y=card.assertIsDisplayed().getUnclippedBoundsInRoot().top
  ui.runOnIdle{assertNull(web())}
  ui.mainClock.autoAdvance=true
  ui.waitUntil(10000){web()!=null}
  assertEquals(y,card.getUnclippedBoundsInRoot().top)
  val mounted=web()
  ui.mainClock.autoAdvance=false
  ui.onNodeWithContentDescription("Проекты").performClick()
  ui.mainClock.advanceTimeBy(80)
  ui.runOnIdle{assertSame(mounted,web())}
  ui.mainClock.autoAdvance=true
  ui.waitForIdle()
  ui.runOnIdle{assertNull(web())}
 }

 @Test fun firstVisibleFrameMountsWebViewAcrossExpansionAndResume(){
  openReply()
  ui.onNodeWithText("Рэлей").assertIsDisplayed()
  ui.waitUntil(5000){web()!=null}
  val initial=web()!!
  repeat(3){
   ui.onNodeWithContentDescription("Развернуть визуализацию").performClick()
   ui.onNode(isDialog()).assertIsDisplayed()
   ui.onNodeWithContentDescription("Назад").performClick()
   ui.waitUntil(5000){web()!=null}
   assertSame(initial,web())
  }
  ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
  ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
  ui.waitUntil(5000){web()!=null}
  assertNotSame(initial,web())
 }

 @Test fun javascriptFailureDoesNotRemountOrResizeWhenCovered(){
  val shown=mutableStateOf(true)
  ui.setContent{PocketTheme{
   androidx.compose.runtime.CompositionLocalProvider(LocalFiguresVisible provides shown.value){
    Column{Markdown("```interactive\n<p>Тест</p><script>bad()</script>\n```\nКонец",false){}}
   }
  }}
  ui.waitUntil(5000){web()!=null}
  ui.runOnIdle{
   web()!!.webChromeClient!!.onConsoleMessage(ConsoleMessage("Uncaught ReferenceError","",1,ConsoleMessage.MessageLevel.ERROR))
  }
  val message=ui.onNodeWithText("Ошибка в JavaScript. Проверьте исходник.")
  val end=ui.onNodeWithText("Конец",substring=true)
  val y=end.fetchSemanticsNode().boundsInRoot.top
  repeat(4){
   ui.runOnIdle{shown.value=!shown.value}
   message.assertIsDisplayed()
   assertEquals(y,end.fetchSemanticsNode().boundsInRoot.top,1f)
   ui.runOnIdle{assertNull(web())}
  }
 }

 @Test fun interruptedReplyRestoresSourceWithoutRunningTheWidgetAgain(){
  openReply(interrupted=true)
  ui.onNodeWithContentDescription("Развернуть визуализацию").assertDoesNotExist()
  ui.onNodeWithText("Исходник визуализации").performClick()
  ui.onNodeWithText("window.c.width",substring=true).assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.runOnIdle{assertNull(web())}
 }

 @Test fun closingTheFenceMountsTheWidgetAndRendererLossStaysLocal(){
  val reply=mutableStateOf("```interactive\n<title>Оптика</title><p>Спектр</p>")
  ui.setContent{PocketTheme{Column{Markdown(reply.value,true){}}}}
  ui.onNodeWithText("Готовлю визуализацию").assertIsDisplayed()
  ui.runOnIdle{
   assertNull(web())
   reply.value+="\n```"
  }
  ui.waitUntil(5000){web()!=null}
  ui.runOnIdle{
   val view=web()!!
   @Suppress("DEPRECATION")
   val detail=object:RenderProcessGoneDetail(){
    override fun didCrash()=true
    override fun rendererPriorityAtExit()=WebView.RENDERER_PRIORITY_IMPORTANT
   }
   assertTrue(view.webViewClient.onRenderProcessGone(view,detail))
   assertNull(view.parent)
   reply.value+="\nТекст после виджета"
  }
  ui.onNodeWithText("WebView завершил работу.").assertIsDisplayed()
  ui.onNodeWithText("Текст после виджета",substring=true).assertIsDisplayed()
  ui.onNodeWithContentDescription("Показать исходник").assertHasClickAction()
 }
}
