package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-port-480dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ThinkingMotionTest {
 @get:Rule(order=0) internal val snapshotUpdates=PausedSnapshotRule()
 @get:Rule(order=1) val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun onlyVisibleRunningTurnsAnimateInFullMotion(){
  val vm=Pocket(ui.activity)
  val line=Line("agent",thoughts=listOf(Thought("Разбор",0,true)),took=4000)
  vm.appearance.update{DefaultLook.copy(theme=ThemeMode.OLED,accent=Accent.BERRY,motion=Motion.FULL)}
  val visible=mutableStateOf(true)
  val finished=mutableStateOf(false)
  val focus=mutableStateOf(true)
  val window=object:androidx.compose.ui.platform.WindowInfo{override val isWindowFocused get()=focus.value}
  ui.mainClock.autoAdvance=false
  ui.setContent{
   PocketTheme(vm.appearance){
    CompositionLocalProvider(LocalFiguresVisible provides visible.value,androidx.compose.ui.platform.LocalWindowInfo provides window){
     Column(Modifier.fillMaxSize().background(Ground).padding(15.dp)){
      ThoughtChain(vm,line,!finished.value){}
     }
    }
   }
  }
  ui.mainClock.advanceTimeBy(180L)
  val header=ui.onNodeWithContentDescription("Ход решения").assertIsDisplayed()
  fun snapshot():Bitmap{
   ui.waitForIdle()
   val box=header.fetchSemanticsNode().boundsInWindow
   return ui.runOnIdle{
    val bmp=Bitmap.createBitmap(box.width.toInt(),box.height.toInt(),Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bmp)
    canvas.translate(-box.left,-box.top)
    ui.activity.window.decorView.draw(canvas)
    bmp
   }
  }
  fun compare(label:String,changes:Boolean){
   // Apply the mode change before sampling the two frames.
   ui.runOnIdle{androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()}
   ui.mainClock.advanceTimeByFrame()
   ui.waitForIdle()
   ui.mainClock.advanceTimeBy(220)
   val first=snapshot()
   ui.mainClock.advanceTimeBy(450)
   val second=snapshot()
   val same=first.sameAs(second)
   first.recycle();second.recycle()
   check(same!=changes){"Unexpected frame change in state $label"}
  }
  compare("active",true)
  ui.runOnIdle{visible.value=false}
  compare("covered",false)
  ui.runOnIdle{visible.value=true}
  compare("back",true)
  ui.runOnIdle{focus.value=false}
  compare("unfocused",false)
  ui.runOnIdle{focus.value=true;vm.appearance.update{copy(motion=Motion.CALM)}}
  compare("calm",false)
  ui.runOnIdle{vm.appearance.update{copy(motion=Motion.OFF)}}
  compare("disabled",false)
  ui.runOnIdle{vm.appearance.update{copy(motion=Motion.FULL)}}
  compare("on",true)
  ui.runOnIdle{finished.value=true}
  compare("done",false)
 }
}
