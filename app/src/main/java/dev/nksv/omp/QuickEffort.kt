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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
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
 val scrim=Color.Black.copy(if(dark).68f else .32f)
 val fast=model.supportsFast&&vm.fastFor==model.key
 var confirmFast by remember(model){mutableStateOf(false)}
 if(confirmFast)Confirm(bi("Включить Fast?","Enable Fast?"),bi("OpenAI получит запрос на приоритетную обработку. Этот запуск может стоить дороже или быстрее расходовать лимит.","OpenAI will receive a priority request. This run may cost more or consume limits faster."),
  bi("Включить","Enable"),{confirmFast=false}){
  if(vm.current==model&&!vm.activeBusy&&model.supportsFast)vm.fastFor=model.key
  confirmFast=false
 }
 val motion=LocalLook.current.motion==Motion.FULL
 val offset=remember{Animatable(if(motion)1f else 0f)}
 LaunchedEffect(motion){if(motion)offset.animateTo(0f,tween(175,easing=LinearOutSlowInEasing))else offset.snapTo(0f)}
 // Measure the fade above the *first* control, independent of slider height,
 // font scale, the cost notice and the keyboard. Never fade behind the label.
 BoxWithConstraints(Modifier.fillMaxWidth().semantics{paneTitle=bi("Уровень рассуждения","Reasoning effort")},
  contentAlignment=Alignment.BottomCenter){
  val short=maxHeight<248.dp
  val compact=maxWidth<370.dp||LocalDensity.current.fontScale>1.12f
  val reserve=if(!model.supportsFast)0.dp else if(compact)48.dp else 96.dp
  val labelWidth=(minOf(550.dp,maxWidth)-reserve-73.dp).coerceAtLeast(0.dp)
  val edge=(maxHeight-(if(short)176.dp else 218.dp)).coerceIn(0.dp,124.dp)
  Box(Modifier.fillMaxWidth().drawWithCache{
   val core=Color.Black.copy(if(dark).52f else .025f).compositeOver(shade)
   val top=edge.toPx().coerceAtLeast(1f)
   val fade=Brush.verticalGradient(0f to core.copy(0f),.18f to core.copy(.08f),
    .41f to core.copy(.45f),.64f to core.copy(.86f),.86f to core.copy(.99f),1f to core,endY=top)
   onDrawBehind{drawRect(fade)}
  }.navigationBarsPadding().padding(top=edge),contentAlignment=Alignment.BottomCenter){
   Column(Modifier.widthIn(max=550.dp).fillMaxWidth().verticalScroll(rememberScrollState())
    .graphicsLayer{translationY=offset.value*12.dp.toPx()}
    .padding(horizontal=20.dp).padding(top=if(short)0.dp else 4.dp,bottom=if(short)6.dp else 14.dp),
    horizontalAlignment=Alignment.CenterHorizontally){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
     if(model.supportsFast)Round(R.drawable.ic_zap,if(fast)bi("Выключить Fast","Disable Fast") else bi("Включить Fast","Enable Fast"),
      if(fast)Blue.copy(.16f) else Color.Transparent,if(fast)Sky else Ink,48,20){
      if(fast)vm.fastFor=null else confirmFast=true
     }
     val label=stringResource(R.string.choose_model)
     Row(Modifier.weight(1f).clip(rounded(20)).semantics{contentDescription=label}
      .clickable(role=Role.Button,onClick=touch(openModels)).heightIn(min=48.dp).padding(horizontal=4.dp),
      verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally)){
      Text(shortModel(model.name),Modifier.weight(1f,false),fontWeight=Medium,fontSize=17.sp,color=Ink,
       maxLines=1,overflow=TextOverflow.Ellipsis)
      Text(choice.label,Modifier.widthIn(max=labelWidth*.56f),color=if(choice.orchestration)Sky else Muted,
       fontSize=16.sp,fontWeight=Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
      Glyph(R.drawable.ic_chevron_right,Muted,15)
     }
     if(model.supportsFast&&!compact)Spacer(Modifier.width(48.dp))
    }
    if(!short)Spacer(Modifier.height(10.dp))
    EffortSlider(index,selected,values,short,{preview=it},::save)
    // Reserve one line at every stop to keep the thumb under the finger when
    // the cost notice appears. A locked stop provides a path to its settings.
    val configure=if(issue==null)Modifier else Modifier.clip(rounded(12)).clickable(role=Role.Button,
     onClickLabel=bi("Настроить Orchestration","Configure orchestration"),onClick=touch{
      keyboard?.hide()
      if(!vm.editing)vm.sheet=PocketSheet.Access else vm.panel=PocketPanel.Agent
     })
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).then(configure),
     horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
     if(choice.orchestration){
      Text(issue?:bi("Расходует лимит быстрее","Uses your limit faster"),Modifier.weight(1f,false),color=if(issue==null)Muted else Sky,
       fontSize=13.sp,lineHeight=16.sp,textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
      if(issue!=null)Glyph(R.drawable.ic_chevron_right,Sky,15)
     }else if(fast)Text(bi("Fast · приоритетная обработка","Fast · priority processing"),fontSize=13.sp,lineHeight=16.sp,color=Sky)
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
  flags=LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
  dismissOnBackPress=false,dismissOnClickOutside=false,excludeFromSystemGesture=false)){
  Spacer(Modifier.width(width).height(54.dp).background(Brush.verticalGradient(
   0f to color,.24f to color.copy(color.alpha*.74f),.55f to color.copy(color.alpha*.28f),
   .8f to color.copy(color.alpha*.06f),1f to color.copy(0f))))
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
 val tones=orchestrationTones()
 val knob=if(fill.luminance()<.64f&&!LocalLook.current.highContrast)Color.White else OnBlue
 val dot=Quiet.copy(alpha=.6f)
 val depth=if(Ground.luminance()<.5f).86f else .29f
 Canvas(Modifier.fillMaxWidth().height(if(short)56.dp else 70.dp).drawWithCache{
  // A wide, soft pool of shadow below the rail, never a horizontal rule.
  val center=Offset(size.width*.5f,size.height*.84f)
  val radius=size.width*.63f
  val shadow=Brush.radialGradient(0f to Color.Black.copy(depth),.62f to Color.Black.copy(depth*.58f),
   .86f to Color.Black.copy(depth*.12f),1f to Color.Transparent,center=center,radius=radius.coerceAtLeast(1f))
  onDrawBehind{
   if(radius>0f)scale(1f,size.height*.82f/radius,center){drawCircle(shadow,radius,center)}
  }
 }.pane(track,35).semantics{
   contentDescription=bi("Уровень рассуждения","Reasoning effort");stateDescription=values[index].label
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
   if(active){
    val t=phase?.value?:0f
    drawRoundRect(tones.brush(size.width,t),origin,extent,CornerRadius(inner))
    if(value>0f)sparkles(start+inner,value*gap,inner,t,knob)
   }else{
    drawRoundRect(fill,origin,extent,CornerRadius(inner))
    for(i in values.indices)drawCircle(if(i<=value)knob.copy(alpha=.32f) else dot,radius*.15f,Offset(x(i.toFloat()),center.y))
   }
   val thumb=Offset(x(value),center.y)
   drawCircle(Color.Black.copy(.14f),radius*.57f,thumb+Offset(0f,1.dp.toPx()))
   drawCircle(knob,radius*.55f,thumb)
  }
}

internal data class OrchestrationTones(val start:Color,val shine:Color,val end:Color){
 fun brush(width:Float,time:Float=0f):Brush{
  val offset=.5f+.22f*sin(time*2f*PI.toFloat())
  return Brush.horizontalGradient(0f to start,offset to shine,1f to end,endX=width)
 }
}

@Composable internal fun orchestrationTones():OrchestrationTones{
 val look=LocalLook.current
 val accent=Blue
 val partner=if(look.accent==Accent.MONO||look.highContrast)Ink else LocalPartner.current.takeOrElse{Ink}
 return OrchestrationTones(lerp(accent,partner,.25f),lerp(accent,partner,.76f),accent)
}

private fun DrawScope.sparkles(left:Float,width:Float,radius:Float,time:Float,ink:Color){
 for(i in 0 until 18){
  val phase=time*2f*PI.toFloat()+i*2.7f
  val x=(i*.618034f+.04f)%1f
  val y=sin(i*13.7f)*.49f+.16f*sin(phase)
  val alpha=.54f+.44f*cos(phase+i)
  val point=Offset(left+x*width,center.y+y*radius)
  val r=(.55f+alpha*.65f).dp.toPx()
  drawCircle(ink.copy(alpha*.12f),r*3,point)
  drawCircle(ink.copy(alpha),r,point)
 }
}
