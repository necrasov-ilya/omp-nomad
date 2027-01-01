package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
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
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-port-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AmbientTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun animationChangesPixelsWithoutRecomposingNeighboursOrRemeasuring(){
  var compositions=0
  var measures=0
  val probe=Modifier.layout{child,limits->
   measures++
   val p=child.measure(limits)
   layout(p.width,p.height){p.place(0,0)}
  }
  @Composable fun sibling(){
   SideEffect{compositions++}
   Spacer(probe)
  }
  val focused=object:WindowInfo{override val isWindowFocused=true}
  lateinit var root:View
  ui.mainClock.autoAdvance=false
  ui.setContent{PocketTheme{
   CompositionLocalProvider(LocalWindowInfo provides focused,LocalLook provides DefaultLook.copy(ambient=true,motion=Motion.FULL)){
    root=LocalView.current
    SideEffect{compositions++}
    Box(probe){
     Ambient(Modifier.fillMaxWidth().then(probe),80.dp)
     sibling()
    }
   }
  }}
  fun frame()=ui.runOnIdle{
   Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888).also{root.draw(Canvas(it))}
  }
  ui.mainClock.advanceTimeBy(160)
  val before=frame()
  val baseline=compositions to measures
  ui.mainClock.advanceTimeBy(640)
  val after=frame()
  check(!before.sameAs(after)){"The field did not animate"}
  check(compositions>=2&&measures>=3&&baseline==(compositions to measures))
  before.recycle();after.recycle()
 }

 @Test fun activityBelongsToTheVisibleWorkspace(){
  val vm=Pocket(ui.activity)
  val other=ThreadData(projectId=uuid())
  vm.runs[other.id]=LiveRun(other,1)
  check(vm.ambientActivity()==AmbientActivity.Idle)
  vm.tab=Tabs.Projects
  vm.projectPage=uuid()
  check(vm.ambientActivity()==AmbientActivity.Idle)
  vm.projectPage=other.projectId
  check(vm.ambientActivity()==AmbientActivity.Working)
  vm.tab=Tabs.Settings
  check(vm.ambientActivity()==AmbientActivity.Idle)
  vm.tab=Tabs.Chat
  vm.runs[vm.active.id]=LiveRun(vm.active,2)
  check(vm.ambientActivity()==AmbientActivity.Working)
  vm.runs.clear()
  check(vm.ambientActivity()==AmbientActivity.Idle)
 }

 @Test fun energyFollowsSpeechAndScrubWithoutJumping(){
  val motion=LightMotion(.125f)
  repeat(10){motion.step(.02f,.125f,AmbientActivity.Recording,0f,false,0)}
  val silence=motion.energy
  val start=motion.phase
  repeat(10){motion.step(.02f,.125f,AmbientActivity.Recording,.81f,false,0)}
  check(silence<.15f&&motion.energy>.8f&&motion.phase-start>.06f)
  motion.step(.016f,.875f,AmbientActivity.Idle,0f,true,1)
  check(motion.focus>.125f&&motion.focus<.875f&&motion.flash>.85f)
  repeat(150){motion.step(.016f,.875f,AmbientActivity.Idle,0f,false,1)}
  check(motion.energy<.01f&&motion.flash<.01f&&motion.focus>.87f)
 }

 @Test fun spectrumMovesOverTheSamePixelsAboveTheDock(){
  val width=392
  val height=174+24
  val art=PixelTide(androidx.compose.ui.geometry.Size(width.toFloat(),height.toFloat()),1f,174f,
   Color(0xFFFF8FB5),Color(0xFF75E8D8),true,false,false)
  fun draw(phase:Float):Bitmap{
   val frame=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
   frame.eraseColor(android.graphics.Color.BLACK)
   art.draw(Canvas(frame),.125f,phase,.35f)
   return frame
  }
  val a=draw(0f)
  val b=draw(.32f)
  check((0 until width).count{a.getPixel(it,85)!=b.getPixel(it,85)}>width/2)
  check((0 until width).count{a.getPixel(it,height-1)!=b.getPixel(it,height-1)}>width/2)
  a.recycle();b.recycle()
 }

 @Test fun defaultsAndExplicitChoicesSurviveRestartAndPowerSaving(){
  val vm=Pocket(ui.activity)
  val initial=vm.appearance.look
  check(!initial.ambientEnabled&&initial.colorIcons&&!initial.openAiPicker)
  check(ThemePack.entries.none{initial.copy(pack=it).ambientEnabled})
  check(!initial.effective(false).ambientEnabled)
  vm.tab=Tabs.Settings
  vm.panel=PocketPanel.Appearance
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Фон").performClick()
  ui.onNodeWithText("Ambient").assertDoesNotExist()
  ui.onNodeWithText("Стиль").performClick()
  val toggle=ui.onNodeWithText("Ambient")
  toggle.assertIsOff().performClick().assertIsOn()
  ui.runOnIdle{
   val enabled=Appearance(vm.prefs).look
   check(enabled==initial.copy(ambient=true))
   check(enabled.effective(false).let{it.motion==Motion.OFF&&it.ambientEnabled})
  }
  toggle.performClick().assertIsOff()
  ui.runOnIdle{check(Appearance(vm.prefs).look==initial)}
  toggle.performClick().assertIsOn()
  ui.onNodeWithText("Цветные значки").assertIsOn().performClick().assertIsOff()
  ui.onNodeWithText("Список").assertIsSelected()
  ui.onNodeWithText("OpenAI").performScrollTo().performClick().assertIsSelected()
  ui.runOnIdle{
   val saved=Appearance(vm.prefs).look
   check(saved==initial.copy(ambient=true,colorIcons=false,openAiPicker=true))
   vm.appearance.update{copy(colorIcons=true,pack=ThemePack.PAPER,theme=ThemeMode.SAVER)}
   val eco=Appearance(vm.prefs).look
   check(eco.ambient&&eco.colorIcons)
   check(eco.effective(true).let{!it.ambientEnabled&&!it.colorIcons})
   check(eco.copy(theme=ThemeMode.LIGHT).effective(true).let{it.ambientEnabled&&it.colorIcons})
   vm.appearance.update{DefaultLook}
   check(Appearance(vm.prefs).look==DefaultLook&&!vm.prefs.contains("appearance.ambient")&&!vm.prefs.contains("appearance.colorIcons"))
  }
 }

 @Test fun upgradingWithoutAmbientPreferenceKeepsTheLightOff(){
  val prefs=ui.activity.getSharedPreferences("preAmbient",0)
  prefs.edit().putString("appearance.pack","OCEAN").putBoolean("appearance.colorSteps",true).apply()
  val appearance=Appearance(prefs)
  check(!appearance.look.ambientEnabled&&appearance.look.colorSteps)
  appearance.update{copy(theme=ThemeMode.OLED)}
  check(!Appearance(prefs).look.ambientEnabled)
 }

 @Test fun previewExtendsUnderBothRoundedCornersOfTheTabSheet(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF,theme=ThemeMode.OLED)}
  ui.setContent{PocketTheme(vm.appearance){AppearancePanel(vm)}}
  fun frame()=ui.runOnIdle{
   val view=ui.activity.window.decorView
   Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also{view.draw(Canvas(it))}
  }
  for(shape in Corners.entries){
   ui.runOnIdle{vm.appearance.update{copy(ambient=true,corners=shape)}}
   val sample=ui.onNodeWithContentDescription("Пример чата, размер текста 100 %").fetchSemanticsNode().boundsInWindow
   val on=frame()
   ui.runOnIdle{vm.appearance.update{copy(ambient=false)}}
   val off=frame()
   val y=sample.bottom.roundToInt()
   val left=sample.left.roundToInt()
   val right=sample.right.roundToInt()-1
   // The centre is covered by the sheet. Both outer edges must keep
   // showing the preview below the seam, including on an OLED background.
   for(edge in listOf(left,right)){
    for(d in 0..(12*shape.factor).toInt()){
     check(on.getPixel(edge,y+d)!=off.getPixel(edge,y+d)){"Missing preview at $edge, $d ($shape)"}
    }
   }
   check(on.getPixel(on.width/2,y+2)==off.getPixel(on.width/2,y+2))
   on.recycle()
   off.recycle()
  }
 }

 @Test fun changingPaletteOnlyChangesColours(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{
   styled(Finish.GLASS).copy(glass=Glass.CLEAR,backdrop=Backdrop.MESH,motion=Motion.CALM,
    corners=Corners.MEDIUM,spacing=Spacing.TIGHT,ambient=false,colorIcons=false,colorSteps=true)
  }
  val before=vm.appearance.look
  vm.tab=Tabs.Settings
  vm.panel=PocketPanel.Appearance
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Все ${ThemePack.available.size}").performClick()
  for(pack in listOf(ThemePack.NORD,ThemePack.HIGH_CONTRAST,ThemePack.GRAPHITE)){
   ui.onNodeWithText(pack.title).performScrollTo().performClick().assertIsSelected()
   ui.runOnIdle{
    val saved=Appearance(vm.prefs).look
    check(saved==before.copy(pack=pack))
    check(!saved.highContrast&&!saved.ambientEnabled&&!saved.colorIcons)
    check(saved.effective(true)==saved)
   }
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
  vm.appearance.update{copy(ambient=true,motion=Motion.CALM,backdrop=Backdrop.MESH)}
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
