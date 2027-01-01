package dev.nksv.omp

import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-port-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AddBubbleTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun chatMenuStaysInFocusedWindow()=cycle(false)
 @Test fun projectMenuStaysInFocusedWindow()=cycle(true)
 @Test fun expandedDraftKeepsFocus()=cycle(false,expanded=true)
 @Test @Config(qualifiers="ru-rRU-w860dp-h392dp-land-420dpi") fun shortLandscape()=cycle(false)

 private fun cycle(project:Boolean,expanded:Boolean=false){
  val vm=Pocket(ui.activity)
  if(project)vm.saveProject("Проект")
  vm.draftExpanded=expanded
  vm.appearance.update{copy(motion=Motion.FULL)}
  ui.runOnUiThread{WindowCompat.setDecorFitsSystemWindows(ui.activity.window,false)}
  lateinit var root:View
  ui.setContent{PocketTheme(vm.appearance){
   val view=LocalView.current
   SideEffect{root=view}
   Root(vm)
  }}
  val field=ui.onNode(hasSetTextAction())
  field.performClick().performTextInput("Черновик")
  val plus=ui.onNodeWithContentDescription("Добавить")
  val bar=(18*root.resources.displayMetrics.density).roundToInt()
  val short=root.width>root.height
  val bottom=(root.height*(if(short).55f else .39f)).roundToInt()
  val insets=WindowInsets.Builder()
   .setInsets(WindowInsets.Type.navigationBars(),Insets.of(0,0,0,bar))
   .setInsets(WindowInsets.Type.ime(),Insets.of(0,0,0,bottom))
   .setVisible(WindowInsets.Type.ime(),true).build()
  ui.runOnIdle{root.dispatchApplyWindowInsets(insets)}
  ui.mainClock.advanceTimeBy(32)
  ui.waitForIdle()
  val line=field.assertIsFocused().fetchSemanticsNode().boundsInWindow.top
  val anchor=plus.assertIsDisplayed().fetchSemanticsNode().boundsInWindow
  val windows=ui.runOnIdle{WindowInspector.getGlobalWindowViews().toList()}
  plus.performTouchInput{click()}
  val first=ui.onNodeWithText("Камера").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
  val permissions=ui.onNodeWithText("Доступ к командам")
  val connect=ui.onNodeWithText("Подключиться к диалогу")
  val last=if(project){
   connect.assertDoesNotExist()
   permissions
  }else{
   val quick=ui.onNodeWithText("Быстрые действия").getUnclippedBoundsInRoot()
   val access=permissions.getUnclippedBoundsInRoot()
   val join=connect.getUnclippedBoundsInRoot()
   check(quick.bottom<=access.top&&access.bottom<=join.top)
   // All three actions share one group, so only Files has a divider below it.
   val files=ui.onNodeWithText("Файлы").getUnclippedBoundsInRoot()
   check(quick.top-files.bottom>access.top-quick.bottom)
   check(join.top-access.bottom<access.top-quick.bottom+0.5.dp)
   connect
  }
  ui.runOnIdle{
   check(WindowInspector.getGlobalWindowViews()==windows)
   check(vm.sheet==PocketSheet.Add&&vm.draft=="Черновик")
  }
  check(first.top>=0&&first.left>=0)
  last.performScrollTo().assertIsDisplayed()
  val end=last.fetchSemanticsNode().boundsInWindow
  check(end.right<=root.width&&end.bottom<root.height-bottom)
  check(end.bottom<=anchor.top||end.left>=anchor.right)
  ui.runOnIdle{ui.activity.onBackPressedDispatcher.onBackPressed()}
  last.assertDoesNotExist()
  check(field.assertIsFocused().fetchSemanticsNode().boundsInWindow.top==line)
  plus.performTouchInput{click()}
  ui.onRoot().performTouchInput{click(topRight)}
  last.assertDoesNotExist()
  field.assertIsFocused().assertTextContains("Черновик")
  ui.runOnIdle{check(vm.sheet==PocketSheet.None&&vm.composingInProject==project&&vm.draftExpanded==expanded)}
 }
}
