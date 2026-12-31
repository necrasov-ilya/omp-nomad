@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package dev.nksv.omp

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class DraftTransitionTest{
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
 private val text="Длинный черновик\n"+"Продолжение\n".repeat(12)
 private val range=TextRange(2,7)
 private val field get()=ui.onNode(hasSetTextAction())
 private val open get()=ui.onNodeWithContentDescription("Развернуть поле ввода")
 private val close get()=ui.onNodeWithContentDescription("Свернуть поле ввода")

 private fun editor(motion:Motion):Pocket{
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(theme=ThemeMode.OLED,motion=motion)}
  vm.updateDraft(text)
  ui.setContent{
   PocketTheme(vm.appearance){
    ChatLayout(vm){
     Spacer(Modifier.weight(1f))
     Composer(vm,{})
    }
   }
  }
  field.performTextInputSelection(range)
  checkDraft(vm,false)
  ui.mainClock.autoAdvance=false
  return vm
 }

 private fun checkDraft(vm:Pocket,expanded:Boolean){
  val config=field.assertIsFocused().fetchSemanticsNode().config
  check(config[SemanticsProperties.TextSelectionRange]==range)
  ui.runOnIdle{check(vm.draftExpanded==expanded&&vm.draft==text)}
 }

 @Test fun backAndReversalsKeepTheSameFocusedDraft(){
  val vm=editor(Motion.FULL)
  open.performClick()
  ui.mainClock.advanceTimeBy(64)
  checkDraft(vm,false)
  ui.runOnIdle{ui.activity.onBackPressedDispatcher.onBackPressed()}
  ui.mainClock.advanceTimeBy(500)
  checkDraft(vm,false)

  // Reverse each direction while the new layout is still settling.
  open.performClick()
  ui.mainClock.advanceTimeBy(224)
  checkDraft(vm,true)
  close.performClick()
  ui.mainClock.advanceTimeBy(48)
  checkDraft(vm,true)
  ui.mainClock.advanceTimeBy(144)
  checkDraft(vm,false)
  open.performClick()
  ui.mainClock.advanceTimeBy(500)
  checkDraft(vm,true)
  close.performClick()
  ui.mainClock.advanceTimeBy(500)
  checkDraft(vm,false)
 }

 @Test fun disabledMotionChangesStateWithoutWaitingForAFrame(){
  val vm=editor(Motion.OFF)
  open.performClick()
  ui.runOnIdle{check(vm.draftExpanded)}
  ui.mainClock.advanceTimeByFrame()
  checkDraft(vm,true)
  close.performClick()
  ui.runOnIdle{check(!vm.draftExpanded)}
  ui.mainClock.advanceTimeByFrame()
  checkDraft(vm,false)
 }
}
