package dev.nksv.omp

import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-port-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class KeyboardTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun portrait()=cycle()
 @Test @Config(qualifiers="ru-rRU-w860dp-h392dp-land-420dpi") fun landscape()=cycle()

 private fun cycle(){
  val vm=Pocket(ui.activity)
  vm.updateDraft("Тест с клавиатурой")
  // This checks the flat base layer. AmbientTest covers the illuminated dock.
  vm.appearance.update{copy(motion=Motion.FULL,ambient=false)}
  ui.runOnUiThread{WindowCompat.setDecorFitsSystemWindows(ui.activity.window,false)}
  lateinit var root:View
  ui.setContent{PocketTheme(vm.appearance){
   val view=LocalView.current
   SideEffect{root=view}
   Root(vm)
  }}
  val field=ui.onNode(hasSetTextAction()).assertIsDisplayed()
  field.performClick()
  val send=ui.onNodeWithContentDescription("Отправить")
  val dock=ui.onNodeWithContentDescription("Настройки")
  val bar=(18*root.resources.displayMetrics.density).roundToInt()
  val height=root.height
  val peak=(height*.4f).roundToInt()
  val steps=(0..10).map{peak*it/10}

  // The keyboard and dock cover the same edge. Dismissing even the final
  // few pixels of IME must not push the field back up to make room for the dock.
  fun frame(covered:Int):Float{
   val bottom=bar+covered
   val insets=WindowInsets.Builder()
    .setInsets(WindowInsets.Type.navigationBars(),Insets.of(0,0,0,bar))
    .setInsets(WindowInsets.Type.ime(),Insets.of(0,0,0,if(covered==0)0 else bottom))
    .setVisible(WindowInsets.Type.ime(),covered>0).build()
   ui.runOnIdle{root.dispatchApplyWindowInsets(insets)}
   ui.mainClock.advanceTimeBy(32)
   ui.waitForIdle()
   if(covered==0)dock.assertIsDisplayed()
   if(covered>=peak/2)dock.assertDoesNotExist()
   val gap=height-bottom-send.fetchSemanticsNode().boundsInWindow.bottom
   check(gap>0){"Composer overlaps the keyboard at $covered px"}
   return field.assertIsFocused().fetchSemanticsNode().boundsInWindow.top
  }
  frame(0)
  if(root.height>root.width)ui.runOnIdle{
   // Sample well away from text, buttons and the system gesture indicator.
   val pixels=android.graphics.Bitmap.createBitmap(root.width,height,android.graphics.Bitmap.Config.ARGB_8888)
   root.draw(android.graphics.Canvas(pixels))
   val x=root.width/50
   val dockColor=pixels.getPixel(x,height-bar*2)
   check(dockColor==pixels.getPixel(x,height-bar/2)){"Chat stops before the gesture inset"}
   pixels.recycle()
  }
  val opening=steps.map(::frame)
  val closing=steps.asReversed().map(::frame)
  check(opening.last()<opening.first())
  check(opening.zipWithNext().all{(a,b)->b<=a+1}){"Opening reversed: $opening"}
  check(closing.zipWithNext().all{(a,b)->a<=b+1}){"Closing reversed: $closing"}
  check(abs(opening.first()-closing.last())<=1)
 }
}
