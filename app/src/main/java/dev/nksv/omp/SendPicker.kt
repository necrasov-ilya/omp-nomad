package dev.nksv.omp

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable internal fun InputButton(icon:Int,label:String,size:Int=20,bg:Color=Color.Transparent,
 tint:Color=Ink,onClick:()->Unit){
 val source=remember{MutableInteractionSource()}
 val pressed by source.collectIsPressedAsState()
 val scale=pressScale(pressed)
 Box(Modifier.size(48.dp).clickable(source,null,role=Role.Button,onClick=touch(onClick)),contentAlignment=Alignment.Center){
  Box(Modifier.size(32.dp).graphicsLayer{scaleX=scale.value;scaleY=scale.value}.background(bg,CircleShape),
   contentAlignment=Alignment.Center){Glyph(icon,tint,size,label)}
 }
}

@Composable private fun pressScale(pressed:Boolean)=animateFloatAsState(
 if(pressed).86f else 1f,if(LocalMotion.current)spring(.78f,1050f) else snap(),label="press")

internal class SendPicker {
 var origin=Offset.Zero
 var anchor by mutableStateOf<Offset?>(null)
 var selected by mutableStateOf<Delivery?>(null)
 fun clear(){anchor=null;selected=null}
}
internal val LocalSendPicker=staticCompositionLocalOf<SendPicker>{error("No chat layout")}

internal fun deliveryAt(x:Float,up:Float):Delivery?=when{
 x !in -210f..54f->null
 up in 28f..<84f->Delivery.Steer
 up in 84f..146f->Delivery.Queue
 else->null
}

@Composable internal fun SendButton(run:LiveRun?,submit:(Delivery)->Unit){
 val picker=LocalSendPicker.current
 val send by rememberUpdatedState(submit)
 val feedback=LocalHapticFeedback.current
 val haptics=LocalTouch.current
 fun tick(){if(haptics)feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)}
 var center by remember{mutableStateOf(Offset.Zero)}
 var down by remember{mutableStateOf(false)}
 val scale=pressScale(down)
 val label=stringResource(R.string.send_message)
 val look=LocalLook.current
 val classic=look.pack==ThemePack.GRAPHITE&&look.accent==Accent.AUTO&&!look.highContrast
 val circle=if(classic)Color(0xFF387AF1) else Blue
 val arrow=if(classic)Color.White else OnBlue
 // Pointer ownership stays with this control while the preview is painted above
 // the chat. A consumed tap, multi-touch, cancellation or release at X sends nothing.
 val gesture=Modifier.pointerInput(run,picker,haptics){
  awaitEachGesture{
   val first=awaitFirstDown()
   first.consume()
   down=true
   try{
    if(run==null){
     val up=waitForUpOrCancellation()?:return@awaitEachGesture
     up.consume();tick();send(Delivery.Steer)
     return@awaitEachGesture
    }
    val tap=withTimeoutOrNull(260L){
     val up=waitForUpOrCancellation()
     if(up!=null){up.consume();tick();send(Delivery.Steer)}
     true
    }
    if(tap!=null)return@awaitEachGesture
    picker.anchor=center-picker.origin
    tick()
    while(true){
     val change=awaitPointerEvent().changes.singleOrNull()?:break
     if(change.id!=first.id||change.isConsumed)break
     val offset=change.position-Offset(size.width/2f,size.height/2f)
     val mode=deliveryAt(offset.x/density,-offset.y/density)
     if(mode!=picker.selected){picker.selected=mode;tick()}
     change.consume()
     if(!change.pressed){
      if(mode!=null)send(mode)
      break
     }
    }
   }finally{
    down=false
    picker.clear()
   }
  }
 }
 Box(Modifier.size(48.dp).onGloballyPositioned{center=it.positionInWindow()+Offset(it.size.width/2f,it.size.height/2f)}
  .semantics{
   role=Role.Button
   contentDescription=label
   onClick(if(run==null)label else Delivery.Steer.label){send(Delivery.Steer);true}
   if(run!=null)customActions=listOf(CustomAccessibilityAction(Delivery.Queue.label){send(Delivery.Queue);true})
  }.onKeyEvent{
   if(it.key!=Key.Enter&&it.key!=Key.Spacebar)false
   else {if(it.type==KeyEventType.KeyUp)send(if(run!=null&&it.isShiftPressed)Delivery.Queue else Delivery.Steer);true}
  }.focusable().then(gesture),contentAlignment=Alignment.Center){
  Box(Modifier.size(32.dp).graphicsLayer{scaleX=scale.value;scaleY=scale.value}.background(circle,CircleShape),
   contentAlignment=Alignment.Center){Glyph(R.drawable.ic_arrow_up,arrow,19)}
 }
}

@Composable internal fun BoxScope.SendOverlay(picker:SendPicker){
 val at=picker.anchor?:return
 val motion=LocalMotion.current
 val reveal=remember{Animatable(if(motion)0f else 1f)}
 LaunchedEffect(Unit){if(motion)reveal.animateTo(1f,spring(.93f,820f))}
 val ink=Ink
 val panel=Surface2
 val bg=Ground
 val accent=Blue
 Box(Modifier.matchParentSize().graphicsLayer{alpha=reveal.value.coerceIn(0f,1f)}
  .background(bg.copy(alpha=.8f)).semantics{paneTitle="Отправка"}){
  Canvas(Modifier.matchParentSize()){
   val rail=44.dp.toPx()
   val half=rail/2
   drawRoundRect(panel,Offset(at.x-half,at.y-112.dp.toPx()-half),Size(rail,56.dp.toPx()+rail),CornerRadius(half))
   drawCircle(panel,17.dp.toPx(),at)
   val r=6.dp.toPx()
   drawLine(ink,at-Offset(r,r),at+Offset(r,r),2.dp.toPx(),StrokeCap.Round)
   drawLine(ink,at-Offset(-r,r),at+Offset(-r,r),2.dp.toPx(),StrokeCap.Round)
  }
  for(mode in Delivery.entries){
   val active=picker.selected==mode
   val level=animateFloatAsState(if(active)1f else 0f,if(motion)spring(.84f,880f) else snap(),label="selection")
   val lift=if(mode==Delivery.Steer)56.dp else 112.dp
   val width=with(LocalDensity.current){at.x.toDp()+22.dp}
   Row(Modifier.offset{IntOffset(0,(at.y-lift.toPx()-24.dp.toPx()).roundToInt())}
    .width(width).height(48.dp),verticalAlignment=Alignment.CenterVertically){
    Text(mode.label,Modifier.weight(1f).padding(end=16.dp).graphicsLayer{
     translationX=(1-level.value)*(-4).dp.toPx()
    },color=if(active)ink else Muted,fontWeight=if(active)Medium else null,
     fontSize=18.sp,textAlign=TextAlign.End,maxLines=1,overflow=TextOverflow.Ellipsis)
    Canvas(Modifier.size(44.dp)){
     drawCircle(accent.copy(alpha=level.value*.24f),18.dp.toPx()*level.value)
     drawCircle(if(active)accent else ink,(5+level.value*2).dp.toPx())
    }
   }
  }
 }
}
