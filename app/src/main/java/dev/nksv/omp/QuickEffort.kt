package dev.nksv.omp

import android.view.WindowManager.LayoutParams
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlin.math.*

@Composable internal fun QuickEffort(vm:Pocket,model:Model,values:List<SendChoice>,openModels:()->Unit){
 val selected=if(vm.orchestration)values.lastIndex else values.indexOfFirst{it.effort==vm.effort}.coerceAtLeast(0)
 var preview by remember{mutableIntStateOf(-1)}
 var locked by remember{mutableStateOf(false)}
 val index=when{preview>=0->preview;locked->values.lastIndex;else->selected}
 val choice=values[index]
 val issue=if(choice.orchestration)vm.orchestrationIssue else null
 val pulse=rememberPulse()
 val keyboard=LocalSoftwareKeyboardController.current
 fun save(i:Int){
  val next=values[i]
  locked=next.orchestration&&vm.orchestrationIssue!=null
  if(locked){pulse(Pulse.Cancel);return}
  if(i!=selected&&vm.chooseReasoning(model,next))pulse(Pulse.Confirm)
 }
 val shade=Ground
 val dark=shade.luminance()<.5f
 val scrim=Color.Black.copy(if(dark).30f else .14f)
 val motion=LocalMotion.current
 val appear=remember{Animatable(if(motion).0f else 1f)}
 LaunchedEffect(motion){if(motion)appear.animateTo(1f,spring(.9f,780f))else appear.snapTo(1f)}
 BoxWithConstraints(Modifier.fillMaxWidth().semantics{paneTitle="Уровень рассуждения"}
  .graphicsLayer{alpha=appear.value.coerceIn(0f,1f);translationY=(1-appear.value)*18.dp.toPx()}
  .background(Brush.verticalGradient(0f to Color.Transparent,.30f to shade,.94f to shade,1f to scrim.compositeOver(shade))),
   contentAlignment=Alignment.BottomCenter){
  val short=maxHeight<210.dp
  Column(Modifier.widthIn(max=550.dp).fillMaxWidth().verticalScroll(rememberScrollState())
   .padding(horizontal=20.dp).padding(top=if(short)4.dp else 40.dp,bottom=if(short)6.dp else 14.dp),
   horizontalAlignment=Alignment.CenterHorizontally){
   Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
    Round(R.drawable.ic_zap,"Автоматически",Color.Transparent,Ink,48,20){save(0)}
    val label=stringResource(R.string.choose_model)
    Row(Modifier.weight(1f).clip(rounded(20)).semantics{contentDescription=label}
     .clickable(role=Role.Button,onClick=touch(openModels)).heightIn(min=48.dp).padding(horizontal=4.dp),
     verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally)){
     Text(shortModel(model.name),Modifier.weight(1f,false),fontWeight=Medium,fontSize=17.sp,color=Ink,
      maxLines=1,overflow=TextOverflow.Ellipsis)
     Text(choice.label,color=if(choice.orchestration)if(dark)Color(0xFFCEADFF) else Color(0xFF6641C6) else Muted,
      fontSize=16.sp,fontWeight=Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
     Glyph(R.drawable.ic_chevron_right,Muted,15)
    }
    Spacer(Modifier.width(32.dp))
   }
   if(!short)Spacer(Modifier.height(10.dp))
   EffortSlider(index,selected,values,short,{preview=it},::save)
   // Reserve one line at every stop to keep the thumb under the finger when
   // the cost notice appears. A locked stop provides a path to its settings.
   val configure=if(issue==null)Modifier else Modifier.clip(rounded(12)).clickable(role=Role.Button,
    onClickLabel="Настроить Orchestration",onClick=touch{
     keyboard?.hide()
     if(!vm.editing)vm.sheet=PocketSheet.Access else vm.panel=PocketPanel.Agent
    })
   Row(Modifier.fillMaxWidth().heightIn(min=if(short)24.dp else 40.dp).then(configure),
    horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
    if(choice.orchestration){
     Text(issue?:"Расходует лимит быстрее",Modifier.weight(1f,false),color=if(issue==null)Muted else Sky,
      fontSize=13.sp,lineHeight=16.sp,textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
     if(issue!=null)Glyph(R.drawable.ic_chevron_right,Sky,15)
    }
   }
  }
  val ime=WindowInsets.ime.exclude(WindowInsets.navigationBars)
  if(ime.getBottom(LocalDensity.current)>with(LocalDensity.current){80.dp.roundToPx()})KeyboardShade(maxWidth,scrim)
 }
}

// An activity child window follows the picker edge over the IME. It has no
// focus, touch input or system gesture exclusion and needs no overlay permission.
private object KeyboardPosition:PopupPositionProvider{
 override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,
  popupContentSize:IntSize)=IntOffset(anchorBounds.left,anchorBounds.bottom)
}

@Composable private fun KeyboardShade(width:Dp,color:Color){
 Popup(popupPositionProvider=KeyboardPosition,properties=PopupProperties(
  flags=LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_FOCUSABLE,
  dismissOnBackPress=false,dismissOnClickOutside=false,excludeFromSystemGesture=false)){
  Spacer(Modifier.width(width).height(18.dp).background(Brush.verticalGradient(listOf(color,Color.Transparent))))
 }
}

@Composable private fun EffortSlider(index:Int,selected:Int,values:List<SendChoice>,short:Boolean,
 preview:(Int)->Unit,save:(Int)->Unit){
 val last=values.lastIndex
 val motion=LocalMotion.current
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val pulse=rememberPulse()
 val active=values[index].orchestration
 val position=animateFloatAsState(index.toFloat(),if(motion)spring(1f,1150f) else snap(),label="effort")
 val phase=if(active&&LocalLook.current.motion==Motion.FULL){
  rememberInfiniteTransition(label="orchestration").animateFloat(0f,1f,
   infiniteRepeatable(tween(4200,easing=LinearEasing)),label="sparkles")
 }else null
 val commit by rememberUpdatedState(save)
 fun step(i:Int):Boolean{
  if(i !in values.indices||i==index)return false
  save(i)
  return true
 }
 var focused by remember{mutableStateOf(false)}
 val track=if(focused)Bubble else Surface2
 val fill=Blue
 val knob=if(active||fill.luminance()<.5f)Color.White else OnBlue
 val dot=Quiet.copy(alpha=.6f)
 Canvas(Modifier.fillMaxWidth().height(if(short)56.dp else 70.dp).semantics{
   contentDescription="Уровень рассуждения";stateDescription=values[index].label
   progressBarRangeInfo=ProgressBarRangeInfo(index.toFloat(),0f..last.toFloat(),last-1)
   setProgress{target->
    // With two stops TalkBack sends fractional increments for a continuous range.
    step(when{
     last==1&&target>index->1
     last==1&&target<index->0
     else->target.roundToInt().coerceIn(0,last)
    })
   }
  }.onKeyEvent{
   if(it.type!=KeyEventType.KeyDown)false else when(it.key){
    Key.DirectionLeft->step(index+if(rtl)1 else -1)
    Key.DirectionRight->step(index+if(rtl)-1 else 1)
    Key.DirectionUp->step(index+1)
    Key.DirectionDown->step(index-1)
    Key.MoveHome->step(0)
    Key.MoveEnd->step(last)
    else->false
   }
  }.onFocusChanged{focused=it.isFocused}.focusable().pointerInput(values,selected,rtl,pulse){
   awaitEachGesture{
    val down=awaitFirstDown();down.consume()
    val radius=minOf(size.height/2f,size.width/4f)
    val span=(size.width-2*radius).coerceAtLeast(1f)
    var previous=selected
    fun show(x:Float){
     val i=(((if(rtl)size.width-x else x)-radius)/span*last).roundToInt().coerceIn(0,last)
     if(i!=previous)pulse(Pulse.Tick)
     previous=i
     preview(i)
    }
    // A canceled scrub must not modify the chat archive or arm a costly turn.
    try{
     show(down.position.x)
     if(drag(down.id){show(it.position.x);it.consume()})commit(previous)
    }finally{preview(-1)}
   }
  }){
   val radius=minOf(size.height/2,size.width/4)
   val gap=(size.width-2*radius)/last
   val value=position.value.coerceIn(0f,last.toFloat())
   fun x(i:Float)=radius+gap*(if(rtl)last-i else i)
   val inner=radius*.67f
   val start=if(rtl)x(value)-inner else radius-inner
   val origin=Offset(start,center.y-inner)
   val extent=Size(value*gap+2*inner,2*inner)
   drawRoundRect(track,cornerRadius=CornerRadius(radius))
   if(active){
    val t=phase?.value?:0f
    drawRoundRect(orchestrationBrush(size.width,t),origin,extent,CornerRadius(inner))
    if(value>0f)sparkles(start+inner,value*gap,inner,t)
   }else{
    drawRoundRect(fill,origin,extent,CornerRadius(inner))
    for(i in values.indices)drawCircle(if(i<=value)knob.copy(alpha=.32f) else dot,radius*.15f,Offset(x(i.toFloat()),center.y))
   }
   val thumb=Offset(x(value),center.y)
   drawCircle(Color.Black.copy(.14f),radius*.57f,thumb+Offset(0f,1.dp.toPx()))
   drawCircle(knob,radius*.55f,thumb)
  }
}

internal fun orchestrationBrush(width:Float,time:Float=0f):Brush{
 val offset=.5f+.22f*sin(time*2f*PI.toFloat())
 return Brush.horizontalGradient(0f to Color(0xFF2E6AF4),offset to Color(0xFFA376FF),
  1f to Color(0xFF6847F1),endX=width)
}

private fun DrawScope.sparkles(left:Float,width:Float,radius:Float,time:Float){
 for(i in 0 until 18){
  val phase=time*2f*PI.toFloat()+i*2.7f
  val x=(i*.618034f+.04f)%1f
  val y=sin(i*13.7f)*.49f+.16f*sin(phase)
  val alpha=.54f+.44f*cos(phase+i)
  val point=Offset(left+x*width,center.y+y*radius)
  val r=(.55f+alpha*.65f).dp.toPx()
  drawCircle(Color.White.copy(alpha*.12f),r*3,point)
  drawCircle(Color.White.copy(alpha),r,point)
 }
}
