package dev.nksv.omp

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="w320dp-h640dp-320dpi")
@LooperMode(LooperMode.Mode.PAUSED)
class FigureCardTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun noWebViewIsNeededForStreamingOrReadingSource(){
  val reply=mutableStateOf("```html\n<title>Оптика</title><canvas></canvas><script>draw()</script>")
  ui.setContent{PocketTheme{Column{Markdown(reply.value,true){}}}}
  ui.onNodeWithText("Готовлю визуализацию").assertIsDisplayed()
  ui.onNodeWithText("Открыть").assertDoesNotExist()
  ui.runOnIdle{reply.value+="\n```"}
  ui.onNodeWithText("Оптика").assertIsDisplayed()
  ui.onNodeWithText("Открыть").assertHasClickAction()
  ui.onNode(isDialog()).assertDoesNotExist()
  ui.onNodeWithContentDescription("Показать исходник").performClick()
  ui.onNodeWithText("draw()",substring=true).assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNode(isDialog()).assertDoesNotExist()
  ui.onNodeWithText("Открыть").performClick()
  ui.onNode(hasText("Оптика") and hasAnyAncestor(isDialog())).assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNode(isDialog()).assertDoesNotExist()
 }

 @Test fun selectedScenarioSurvivesClosingTheChart(){
  val content="""```chart
   {"type":"bar","title":"Время","labels":["A","Б"],"unit":"с","series":[{"name":"До","values":[5,8]},{"name":"После","values":[3,6]}]}
   ```"""
  ui.setContent{PocketTheme{Column{Markdown(content,false){}}}}
  ui.onNodeWithText("5 с").assertDoesNotExist()
  ui.onNodeWithContentDescription("Развернуть график").performClick()
  ui.onNodeWithText("5 с").assertIsDisplayed()
  ui.onNodeWithText("После").performClick()
  ui.onNodeWithText("3 с").assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithText("6 с").assertIsDisplayed()
  ui.onNodeWithText("3 с").assertDoesNotExist()
 }
}
