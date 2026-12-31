package dev.nksv.omp

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*

// Prefer the free space next to the pressed row. The visible frame can shrink
// while the IME is open, or become narrower than the menu in split-screen.
internal class ActionPosition(private val end:Boolean, private val gap:Int,private val anchorGap:Int=gap,
 private val pivot:(TransformOrigin)->Unit={}):PopupPositionProvider {
 override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
  val right=end==(layoutDirection==LayoutDirection.Ltr)
  val x=if(right)anchorBounds.right-popupContentSize.width else anchorBounds.left
  val above=anchorBounds.top-anchorGap-popupContentSize.height
  val below=anchorBounds.bottom+anchorGap
  val lastY=windowSize.height-popupContentSize.height-gap
  val y=when {
   below<=lastY -> below
   above>=gap -> above
   anchorBounds.top>windowSize.height-anchorBounds.bottom -> above
   else -> below
  }
  val left=x.coerceIn(gap,(windowSize.width-popupContentSize.width-gap).coerceAtLeast(gap))
  val top=y.coerceIn(gap,lastY.coerceAtLeast(gap))
  val u=(anchorBounds.center.x-left)/popupContentSize.width.coerceAtLeast(1).toFloat()
  val v=(anchorBounds.center.y-top)/popupContentSize.height.coerceAtLeast(1).toFloat()
  pivot(TransformOrigin(u.coerceIn(0f,1f),v.coerceIn(0f,1f)))
  return IntOffset(left,top)
 }
}

internal fun actionEnter(motion:Motion,pivot:TransformOrigin)=when(motion){
   Motion.FULL->fadeIn(tween(110))+scaleIn(spring(.84f,640f),.78f,pivot)
   Motion.CALM->fadeIn(tween(100))
   Motion.OFF->EnterTransition.None
  }
internal fun actionExit(motion:Motion,pivot:TransformOrigin)=when(motion){
   Motion.FULL->fadeOut(tween(125))+scaleOut(tween(130),.88f,pivot)
   Motion.CALM->fadeOut(tween(80))
   Motion.OFF->ExitTransition.None
  }

@Composable internal fun ActionBubble(title:String,end:Boolean=false,anchorGap:Dp=8.dp,close:()->Unit,
 visible:Boolean=true,content:@Composable ColumnScope.()->Unit){
 val motion=LocalLook.current.motion
 val state=remember{MutableTransitionState(false)}
 state.targetState=visible
 if(!visible&&(motion==Motion.OFF||state.isIdle&&!state.currentState))return
 val density=LocalDensity.current
 val gap=with(density){8.dp.roundToPx()}
 val config=LocalConfiguration.current
 val width=minOf((config.screenWidthDp-24).coerceAtLeast(1).dp,(244+64*(density.fontScale-1f).coerceIn(0f,1f)).dp)
 val height=(config.screenHeightDp-64).coerceAtLeast(48).dp
 val shape=RoundedCornerShape(22.dp)
 val inset=with(density){anchorGap.roundToPx()}
 var pivot by remember{mutableStateOf(TransformOrigin(if(end)1f else 0f,1f))}
 val position=remember(end,gap,inset){ActionPosition(end,gap,inset){pivot=it}}
 // Keep the popup measured at its final size. Only the drawn surface moves.
 Popup(position,onDismissRequest={if(visible)close()},
  properties=PopupProperties(focusable=visible,dismissOnBackPress=true,dismissOnClickOutside=true)){
  AnimatedVisibility(state,enter=actionEnter(motion,pivot),exit=actionExit(motion,pivot)){
   Surface(Modifier.width(width).heightIn(max=height).then(
    if(visible)Modifier.semantics{paneTitle=title} else Modifier.clearAndSetSemantics{}),
    shape=shape,color=Ink.copy(alpha=.065f).compositeOver(Panel),
    border=BorderStroke(1.dp,Ink.copy(.08f)),shadowElevation=12.dp){
    Box{
     Column(Modifier.verticalScroll(rememberScrollState()).padding(6.dp),content=content)
     if(!visible)Box(Modifier.matchParentSize().clickable(enabled=false){})
    }
   }
  }
 }
}

@Composable internal fun BubbleAction(icon:Int,title:String,tint:Color=Ink,onClick:()->Unit){
 val pulse=rememberPulse()
 Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
  .clickable(role=Role.Button){pulse(Pulse.Tick);onClick()}
  .heightIn(min=48.dp).padding(horizontal=14.dp,vertical=7.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
  Glyph(icon,tint,19)
  Text(title,Modifier.weight(1f),fontSize=14.5.sp,lineHeight=19.sp,color=tint)
 }
}
