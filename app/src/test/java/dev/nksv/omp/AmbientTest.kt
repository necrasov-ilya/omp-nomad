package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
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
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w392dp-h860dp-port-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AmbientTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun defaultsAndExplicitChoicesSurviveRestartAndPowerSaving(){
  val vm=Pocket(ui.activity)
  val initial=vm.appearance.look
  check(initial.ambientEnabled&&!initial.openAiPicker)
  check(!initial.copy(pack=ThemePack.NORD).ambientEnabled)
  check(!initial.copy(theme=ThemeMode.SAVER).effective(true).ambientEnabled)
  check(initial.effective(false).let{it.motion==Motion.OFF&&it.ambientEnabled})
  vm.tab=Tabs.Settings
  vm.panel=PocketPanel.Appearance
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Фон").performClick()
  ui.onNodeWithText("Ambient").assertIsOn().performClick().assertIsOff()
  ui.onNodeWithText("Стиль").performClick()
  ui.onNodeWithText("Список").assertIsSelected()
  ui.onNodeWithText("OpenAI").performScrollTo().performClick().assertIsSelected()
  ui.runOnIdle{
   val saved=Appearance(vm.prefs).look
   check(!saved.ambientEnabled&&saved.openAiPicker)
   check(saved==initial.copy(ambient=false,openAiPicker=true))
   vm.appearance.update{copy(ambient=true,pack=ThemePack.PAPER,theme=ThemeMode.SAVER)}
   val eco=Appearance(vm.prefs).look
   check(!eco.effective(true).ambientEnabled&&eco.ambientEnabled)
   check(eco.copy(theme=ThemeMode.LIGHT).effective(true).ambientEnabled)
   vm.appearance.update{DefaultLook}
   check(Appearance(vm.prefs).look==DefaultLook&&!vm.prefs.contains("appearance.ambient"))
  }
 }

 @Test fun graphiteUsesSeparateFillAndForeground(){
  val vm=Pocket(ui.activity)
  ui.setContent{PocketTheme(vm.appearance){
   fun ratio(a:Color,b:Color):Float{
    val x=a.luminance()+.05f
    val y=b.luminance()+.05f
    return maxOf(x,y)/minOf(x,y)
   }
   check(Blue==Color(0xFFAC2954)&&ratio(Blue,OnBlue)>=4.5f)
   for(surface in listOf(Ground,Panel,Surface2,HeaderTone,Bubble)){
    check(ratio(Sky,surface)>=4.5f)
    check(ratio(Ink,surface)>=4.5f)
   }
   if(LocalLook.current.theme==ThemeMode.DARK){
    check(Ground.luminance()<.01f&&HeaderTone.luminance()>Ground.luminance())
   }
  }}
  for(theme in listOf(ThemeMode.DARK,ThemeMode.LIGHT,ThemeMode.OLED)){
   for(style in Finish.entries)ui.runOnIdle{vm.appearance.update{styled(style).copy(theme=theme)}}
  }
 }

 @Test fun wallpaperStopsAtHeaderButAmbientCrossesGestureInset(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(motion=Motion.CALM,backdrop=Backdrop.MESH)}
  ui.runOnUiThread{WindowCompat.setDecorFitsSystemWindows(ui.activity.window,false)}
  lateinit var root:View
  var top=0
  ui.setContent{PocketTheme(vm.appearance){
   val view=LocalView.current
   val color=HeaderTone
   SideEffect{root=view;top=color.toArgb()}
   Root(vm)
  }}
  ui.waitForIdle()
  val density=root.resources.displayMetrics.density
  val status=(34*density).roundToInt()
  val bar=(24*density).roundToInt()
  val bounds=WindowInsets.Builder()
   .setInsets(WindowInsets.Type.statusBars(),Insets.of(0,status,0,0))
   .setInsets(WindowInsets.Type.navigationBars(),Insets.of(0,0,0,bar)).build()
  ui.runOnIdle{root.dispatchApplyWindowInsets(bounds)}
  ui.mainClock.advanceTimeBy(32)
  fun capture()=ui.runOnIdle{
   Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888).also{root.draw(Canvas(it))}
  }
  val first=capture()
  val w=first.width
  val h=first.height
  for(x in 0 until w step 9)for(y in 0 until status step 5)check(first.getPixel(x,y)==top)
  check(first.getPixel(w/2,status+4)==top)
  check(first.getPixel(w/2,h/4)!=top)
  ui.mainClock.advanceTimeBy(900)
  val still=capture()
  for(y in h-bar*2 until h step 5)for(x in 0 until w step 5)check(first.getPixel(x,y)==still.getPixel(x,y))
  ui.runOnIdle{vm.appearance.update{copy(ambient=false)}}
  val off=capture()
  for(y in listOf(h-bar-1,h-bar,h-bar/2,h-1)){
   check((0 until w).count{first.getPixel(it,y)!=off.getPixel(it,y)}>w/2)
  }
  check(first.getPixel(w/2,h/4)==off.getPixel(w/2,h/4))
  first.recycle();still.recycle();off.recycle()
 }
}
