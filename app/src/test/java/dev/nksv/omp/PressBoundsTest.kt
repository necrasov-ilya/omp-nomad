package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import kotlin.math.roundToInt

// Give the entire indication a known colour. This exercises the real press
// source and clip without depending on Android's hardware ripple timing.
private object PressInk:IndicationNodeFactory {
 override fun create(interactionSource:InteractionSource):Modifier.Node=object:Modifier.Node(),DrawModifierNode {
  private var down by mutableStateOf(false)
  override fun onAttach(){
   coroutineScope.launch{interactionSource.interactions.collect{event->
    if(event is PressInteraction)down=event is PressInteraction.Press
   }}
  }
  override fun ContentDrawScope.draw(){
   drawContent()
   if(down)drawRect(Color.Magenta)
  }
 }
 override fun hashCode()=1
 override fun equals(other:Any?)=this===other
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w392dp-h860dp-port-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class PressBoundsTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 private fun press(label:String,silent:Boolean=false,release:Boolean=false){
  val target=ui.onNodeWithText(label).assertHeightIsAtLeast(48.dp)
  val bounds=target.fetchSemanticsNode().boundsInWindow
  // Start in the extra touch area, just above the visible face.
  target.performTouchInput{down(center.copy(y=2f))}
  ui.mainClock.advanceTimeBy(180L)
  ui.runOnIdle{
   val view=ui.activity.window.decorView
   val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
   view.draw(Canvas(bitmap))
   fun ink(x:Float,y:Float)=bitmap.getPixel(x.roundToInt(),y.roundToInt())==Color.Magenta.toArgb()
   check(ink(bounds.center.x,bounds.center.y)!=silent){label}
   check(!ink(bounds.left+2,bounds.top+2)){label}
   check(!ink(bounds.center.x,bounds.top+2)){label}
   check(!ink(bounds.center.x,bounds.bottom-2)){label}
   bitmap.recycle()
  }
  target.performTouchInput{if(release)up() else cancel()}
 }

 @Test fun appearanceTabsKeepTheirTouchPaddingOutsideTheRipple(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{DefaultLook.copy(motion=Motion.OFF)}
  ui.setContent{PocketTheme(vm.appearance){
   CompositionLocalProvider(LocalIndication provides PressInk){AppearancePanel(vm)}
  }}
  press("Стиль",release=true)
  ui.onNodeWithText("Стиль").assertIsSelected()
  press("Стиль")
 }

 @Test fun drawerHighlightsStayInsideTheSelectedCapsule(){
  val vm=Pocket(ui.activity)
  vm.active=ThreadData(title="Диктовка",lines=listOf(Line("user","Проверка")))
  vm.chats=listOf(vm.active)
  ui.setContent{PocketTheme(vm.appearance){
   CompositionLocalProvider(LocalIndication provides PressInk){HistoryDrawer(vm,true){}}
  }}
  press("Чат")
  press("Диктовка")
 }

 @Test fun thoughtHeaderTogglesFromItsTouchPaddingWithoutPaintingARipple(){
  val vm=Pocket(ui.activity)
  val line=Line("agent",thoughts=listOf(Thought("Пояснение",0,true)))
  ui.setContent{PocketTheme(vm.appearance){
   CompositionLocalProvider(LocalIndication provides PressInk){
    Column(Modifier.padding(15.dp)){ThoughtChain(vm,line,false){}}
   }
  }}
  press("Ход решения",silent=true,release=true)
  ui.onNodeWithText("Пояснение").assertIsDisplayed()
  press("Ход решения",silent=true,release=true)
  ui.onNodeWithText("Пояснение").assertDoesNotExist()
 }
}
