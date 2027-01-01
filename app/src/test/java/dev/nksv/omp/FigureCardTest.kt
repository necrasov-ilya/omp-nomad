package dev.nksv.omp

import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="ru-rRU-w320dp-h640dp-320dpi")
@LooperMode(LooperMode.Mode.PAUSED)
class FigureCardTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun completeHtmlAppearsInlineWithSourceAndFullscreenControls(){
  val reply=mutableStateOf("```html\n<title>Оптика</title><canvas></canvas><script>draw()</script>")
  ui.setContent{PocketTheme{Column{Markdown(reply.value,true){}}}}
  ui.onNodeWithText("Готовлю визуализацию").assertIsDisplayed()
  ui.onNodeWithText("Открыть").assertDoesNotExist()
  ui.runOnIdle{reply.value+="\n```"}
  ui.onNodeWithText("Оптика").assertIsDisplayed()
  ui.onNodeWithText("Открыть").assertDoesNotExist()
  ui.onNodeWithText("Остановить").assertDoesNotExist()
  ui.onNodeWithText("Заново").assertDoesNotExist()
  ui.onNodeWithContentDescription("Развернуть визуализацию").assertHasClickAction()
  ui.onNode(isDialog()).assertDoesNotExist()
  ui.onNodeWithContentDescription("Показать исходник").performClick()
  ui.onNodeWithText("draw()",substring=true).assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNode(isDialog()).assertDoesNotExist()
  ui.onNodeWithContentDescription("Развернуть визуализацию").performClick()
  ui.onNode(hasText("Оптика") and hasAnyAncestor(isDialog())).assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNode(isDialog()).assertDoesNotExist()
 }

 @Test fun selectedScenarioSurvivesClosingTheChart(){
  val content="""```chart
   {"type":"bar","title":"Время","labels":["A","Б"],"unit":"с","series":[{"name":"До","values":[5,8]},{"name":"После","values":[3,6]}]}
   ```"""
  ui.setContent{PocketTheme{Column{Markdown(content,false){}}}}
  ui.onNodeWithText("5 с").assertIsDisplayed()
  ui.onNodeWithText("После").performClick()
  ui.onNodeWithText("3 с").assertIsDisplayed()
  ui.onNodeWithContentDescription("Развернуть график").performClick()
  ui.onNodeWithText("3 с").assertIsDisplayed()
  ui.onNodeWithText("До").performClick()
  ui.onNodeWithText("5 с").assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithText("8 с").assertIsDisplayed()
  ui.onNodeWithText("3 с").assertDoesNotExist()
  ui.onNodeWithContentDescription("Показать исходник").performClick()
  ui.onNodeWithText("series",substring=true).assertIsDisplayed()
 }

 @Test fun unfinishedAndOrdinaryCodeRemainSourceText(){
  val content="```js\nalert(1)\n```\n```interactive\n<button>Кнопка</button>"
  ui.setContent{PocketTheme{Column{Markdown(content,false){}}}}
  ui.onNodeWithContentDescription("Развернуть визуализацию").assertDoesNotExist()
  ui.onAllNodesWithContentDescription("Копировать код").assertCountEquals(2)
 }

 @Test fun expandingMovesTheExistingWebViewAndClosingReleasesIt(){
  ui.runOnUiThread{
   val page=figurePage("<p>Test</p>",false,0,1,2,false) as FigurePage.Document
   val session=FigureSession(page,false){}
   val inline=session.mount(ui.activity)
   assertNull(session.error)
   val web=inline.getChildAt(0) as WebView
   assertFalse(web.settings.javaScriptEnabled)
   assertFalse(web.settings.allowFileAccess)
   assertFalse(web.settings.allowContentAccess)
   assertTrue(web.settings.blockNetworkLoads)
   val expanded=session.mount(ui.activity)
   assertEquals(0,inline.childCount)
   assertSame(web,expanded.getChildAt(0))
   val restored=session.mount(ui.activity)
   assertEquals(0,expanded.childCount)
   assertSame(web,restored.getChildAt(0))
   session.close()
   assertEquals(0,restored.childCount)
  }
 }
}
