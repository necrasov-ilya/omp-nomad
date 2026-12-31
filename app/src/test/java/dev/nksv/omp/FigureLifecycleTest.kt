package dev.nksv.omp

import android.content.pm.PackageInfo
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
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
@Config(sdk=[35], qualifiers="w392dp-h860dp-420dpi")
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
  val reply=Line("agent","Что такое рассеяние?\n\n```interactive\n<title>Рэлей</title><p>Start</p><canvas id=c></canvas><script>window.c.width=100</script>\n```\nГотово.")
  val saved=ThreadData(title="Оптика",lines=listOf(Line("user","Покажи эффект Рэлея"),reply),running=interrupted)
  val chat=ThreadData.read(saved.asJson())
  vm.chats=listOf(chat)
  vm.active=chat
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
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
