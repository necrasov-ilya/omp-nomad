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
 tint:Color=Ink,feedback:Pulse?=Pulse.Tick,onClick:()->Unit){
 val source=remember{MutableInteractionSource()}
 val pressed by source.collectIsPressedAsState()
 val scale=pressScale(pressed)
 val pulse=rememberPulse()
 Box(Modifier.size(48.dp).clickable(source,null,role=Role.Button){
  feedback?.let(pulse);onClick()
 },contentAlignment=Alignment.Center){
  Box(Modifier.size(30.dp).graphicsLayer{scaleX=scale.value;scaleY=scale.value}.background(bg,CircleShape),
   contentAlignment=Alignment.Center){Glyph(icon,tint,size,label)}
 }
}

@Composable private fun pressScale(pressed:Boolean)=animateFloatAsState(
 if(pressed).86f else 1f,if(LocalMotion.current)spring(.78f,1050f) else snap(),label="press")

internal data class SendChoice(val mode:Delivery=Delivery.Steer,val effort:String?=null,val orchestration:Boolean=false,val destination:Boolean=false){
 val intelligence get()=effort!=null||orchestration
 val label get()=if(destination)bi("Отправить в…","Send to…") else if(orchestration)"Orchestration" else effort?.let{levels.getValue(it)}?:mode.label
}

internal fun sendChoices(running:Boolean,model:Model?):List<SendChoice>{
 if(running)return Delivery.entries.map{SendChoice(it)}
 val available=model?.efforts?:return emptyList()
 // Orchestration uses OMP tools, including with models that have no effort slider.
 return levels.keys.filter{it in available}.map{SendChoice(effort=it)}+SendChoice(orchestration=true)
}

internal val Pocket.orchestrationIssue:String?
 get()=when{
  !editing->bi("Включите «Изменения и команды»","Enable “Edits and commands”")
  !advancedTools->bi("Включите «Субагенты и JavaScript»","Enable “Subagents and JavaScript”")
  !features.prefs.magic->bi("Включите магические слова","Enable magic words")
  MagicWord.Delegate.key in features.prefs.disabled->bi("Включите orchestrate в магических словах","Enable orchestrate under Magic words")
  MagicWord.Deep.key in features.prefs.disabled->bi("Включите ultrathink в магических словах","Enable ultrathink under Magic words")
  else->null
 }

// Both pickers use the same permission gate. A disabled option never sends a
// normal request in its place or updates access settings on the user's behalf.
internal fun Pocket.chooseReasoning(model:Model,choice:SendChoice):Boolean{
 if(activeBusy||current!=model||model.source !in accounts)return false
 if(choice.orchestration){
  orchestrationIssue?.let{toast(it);return false}
  orchestration=true
 }else{
  val level=choice.effort?.takeIf{it in model.efforts}?:return false
  if(effort!=level)select(model,level) else orchestration=false
 }
 return true
}

internal fun deliveryAt(x:Float,up:Float):Delivery?=when{
 x !in -210f..54f->null
 up in 28f..<84f->Delivery.Steer
 up in 84f..146f->Delivery.Queue
 else->null
}

// One coordinate system for the drawing and the gesture. Keep both modes
// reachable above an open keyboard; the origin is always the cancel target.
internal class SendMenu(val anchor:Offset,roomDp:Float,val choices:List<SendChoice>){
 val intelligence=choices[0].intelligence
 val title=if(intelligence)bi("Интеллект","Intelligence") else bi("Отправка","Send")
 val showTitle=intelligence&&roomDp>=42+32*(choices.size+.5f)
 private val room=roomDp-if(showTitle)42f else 2f
 private val firstLift:Float=minOf(if(intelligence)50f else 56f,room/(choices.size+.5f)).coerceAtLeast(32f)
 val pitch:Float=minOf(firstLift,((room-firstLift)/(choices.size-.5f)).coerceAtLeast(1f))
 // With a landscape IME the track can be shorter than a column of labels.
 fun compact(fontScale:Float)=pitch<maxOf(24f,21f*fontScale)
 fun lift(index:Int)=firstLift+pitch*index
 fun hit(x:Float,up:Float):Int{
  if(x !in -210f..54f||up<maxOf(24f,firstLift-pitch*.5f))return -1
  val shift=(up-firstLift)/pitch
  if(!intelligence&&choices.none{it.destination})return deliveryAt(x,56f*(1+shift))?.ordinal?:-1
  return shift.roundToInt().takeIf{it in choices.indices}?:-1
 }
}

internal class SendPicker {
 var origin=Offset.Zero
 var menu by mutableStateOf<SendMenu?>(null)
 var selected by mutableIntStateOf(-1)
 fun clear(){menu=null;selected=-1}
}
internal val LocalSendPicker=staticCompositionLocalOf<SendPicker>{error("No chat layout")}

@Composable internal fun SendButton(run:LiveRun?,vm:Pocket?=null,submit:(Delivery)->Unit){
 val picker=LocalSendPicker.current
 val model=vm?.current?.takeIf{it.source in vm.accounts}
 val remote=vm?.collab?.current
 val canForward=vm!=null&&!vm.composingInProject&&vm.collab.showInChat&&vm.attachments.isEmpty()&&
  vm.collab.all.any{it!==remote&&it.writable}
 var targeting by remember(vm?.active?.id){mutableStateOf(false)}
 if(targeting&&vm!=null)RemoteSendSheet(vm){targeting=false}
 val options=remember(run,model,remote,remote?.running,canForward){
  val normal=sendChoices(run!=null||remote?.running==true,model.takeIf{remote==null})
  if(canForward)normal+SendChoice(destination=true) else normal
 }
 val pulse=rememberPulse()
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val send by rememberUpdatedState<(SendChoice)->Unit>{choice->
  if(vm!=null&&(vm.activeRun!==run||vm.sheet!=PocketSheet.None))return@rememberUpdatedState
  if(choice.destination){
   if(canForward){targeting=true;pulse(Pulse.Open)}
   return@rememberUpdatedState
  }
  if(choice.intelligence&&(vm==null||model==null||!vm.chooseReasoning(model,choice))){
   pulse(Pulse.Cancel)
   return@rememberUpdatedState
  }
  pulse(Pulse.Send)
  submit(choice.mode)
 }
 var center by remember{mutableStateOf(Offset.Zero)}
 var down by remember{mutableStateOf(false)}
 val scale=pressScale(down)
 val label=stringResource(R.string.send_message)
 val circle=Blue
 val arrow=OnBlue
 // The pointer stays captured by the button; a cancelled gesture must neither
 // submit nor change the saved effort. Only a completed release commits it.
 val gesture=Modifier.pointerInput(run,picker,options,pulse,rtl){
  awaitEachGesture{
   val first=awaitFirstDown()
   first.consume()
   down=true
   try{
    val tap=withTimeoutOrNull(260L){
     while(true){
      val change=awaitPointerEvent().changes.singleOrNull()?:break
      if(change.id!=first.id||change.isConsumed||
       change.position.x !in 0f..size.width.toFloat()||change.position.y !in 0f..size.height.toFloat())break
      change.consume()
      if(!change.pressed){send(SendChoice());break}
     }
     true
    }
    if(tap!=null||options.isEmpty())return@awaitEachGesture
    val at=center-picker.origin
    val menu=SendMenu(at,at.y/density,options)
    picker.menu=menu
    pulse(Pulse.Open)
    while(true){
     val change=awaitPointerEvent().changes.singleOrNull()?:break
     if(picker.menu!==menu||change.id!=first.id||change.isConsumed)break
     val offset=change.position-Offset(size.width/2f,size.height/2f)
     val index=menu.hit(if(rtl)-offset.x/density else offset.x/density,-offset.y/density)
     change.consume()
     if(!change.pressed){
      if(index<0)pulse(Pulse.Cancel) else send(options[index])
      break
     }
     if(index!=picker.selected){picker.selected=index;pulse(Pulse.Tick)}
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
   onClick(if(run==null)label else Delivery.Steer.label){send(SendChoice());true}
   customActions=options.filter{it.mode!=Delivery.Steer||it.intelligence||it.destination}.map{
    val action=if(it.intelligence)bi("Отправить · ","Send · ")+it.label else it.label
    CustomAccessibilityAction(action){send(it);true}
   }
  }.onKeyEvent{
   if(it.key!=Key.Enter&&it.key!=Key.Spacebar)false
   else {if(it.type==KeyEventType.KeyUp)send(SendChoice(if(run!=null&&it.isShiftPressed)Delivery.Queue else Delivery.Steer));true}
  }.focusable().then(gesture),contentAlignment=Alignment.Center){
  Box(Modifier.size(30.dp).graphicsLayer{scaleX=scale.value;scaleY=scale.value}.background(circle,CircleShape),
   contentAlignment=Alignment.Center){Glyph(R.drawable.ic_arrow_up,arrow,17)}
 }
}

@Composable internal fun BoxScope.SendOverlay(picker:SendPicker){
 val menu=picker.menu?:return
 val at=menu.anchor
 val motion=LocalMotion.current
 val reveal=remember{Animatable(if(motion)0f else 1f)}
 LaunchedEffect(Unit){if(motion)reveal.animateTo(1f,spring(.93f,820f))}
 val ink=Ink
 val panel=Surface2
 val accent=Blue
 val tones=orchestrationTones()
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val pitch=menu.pitch.dp
 val condensed=menu.compact(LocalDensity.current.fontScale)
 val rail=minOf(40.dp,pitch)
 BoxWithConstraints(Modifier.matchParentSize().graphicsLayer{alpha=reveal.value.coerceIn(0f,1f)}
  .background(Ground.copy(alpha=.9f)).semantics{paneTitle=menu.title}){
  val left=with(LocalDensity.current){at.x.toDp()}
  val width=(if(rtl)maxWidth-left else left)+rail/2
  val top=with(LocalDensity.current){at.y.toDp()}-menu.lift(menu.choices.lastIndex).dp
  if(menu.showTitle){
   val orchestration=menu.choices.getOrNull(picker.selected)?.orchestration==true
   Text(if(orchestration)bi("Расходует лимит быстрее","Uses your allowance faster") else menu.title,Modifier.align(Alignment.TopCenter).offset(y=top-rail/2-36.dp),
    color=if(orchestration)Muted else ink,fontWeight=Medium,fontSize=if(orchestration)14.sp else 17.sp,maxLines=1)
  }
  Canvas(Modifier.matchParentSize()){
   val half=rail.toPx()/2
   drawRoundRect(panel,Offset(at.x-half,top.toPx()-half),
    Size(rail.toPx(),pitch.toPx()*menu.choices.lastIndex+rail.toPx()),CornerRadius(half))
   drawCircle(panel,15.dp.toPx(),at)
   val r=5.dp.toPx()
   drawLine(ink,at-Offset(r,r),at+Offset(r,r),1.7.dp.toPx(),StrokeCap.Round)
   drawLine(ink,at-Offset(-r,r),at+Offset(-r,r),1.7.dp.toPx(),StrokeCap.Round)
  }
  fun caption(choice:SendChoice)=if(choice.orchestration&&!menu.showTitle)bi("Orchestration · ↑ расход","Orchestration · ↑ usage") else choice.label
  if(condensed){
   val current=menu.choices.getOrNull(picker.selected)?.let(::caption)?:menu.title
   Text(current,Modifier.align(Alignment.CenterStart).width((width-rail-12.dp).coerceAtLeast(1.dp))
    .padding(start=12.dp),fontSize=16.sp,lineHeight=21.sp,fontWeight=Medium,color=Sky,
    maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.End)
  }
  for((i,choice) in menu.choices.withIndex()){
   val active=picker.selected==i
   val level=animateFloatAsState(if(active)1f else 0f,if(motion)spring(.84f,880f) else snap(),label="selection")
   val lift=menu.lift(i).dp
   Row(Modifier.offset{IntOffset(0,(at.y-lift.toPx()-pitch.toPx()/2).roundToInt())}
    .width(width).height(pitch),verticalAlignment=Alignment.CenterVertically){
    if(condensed)Spacer(Modifier.weight(1f))
    else Text(caption(choice),Modifier.weight(1f).padding(end=16.dp).graphicsLayer{
     translationX=(1-level.value)*(-4).dp.toPx()
    },color=if(active)Sky else Muted,fontWeight=if(active)Medium else null,
     fontSize=if(menu.pitch<30)13.sp else 16.sp,textAlign=TextAlign.End,maxLines=1,overflow=TextOverflow.Ellipsis)
    Box(Modifier.size(rail),contentAlignment=Alignment.Center){
     Canvas(Modifier.matchParentSize()){
      val radius=minOf(15.dp.toPx(),size.width*.42f)
      val r=4.dp.toPx()+(radius-4.dp.toPx())*level.value
      if(choice.orchestration)drawCircle(tones.brush(size.width),r)
      else drawCircle(if(active)accent else ink,r)
     }
     if(active&&menu.pitch>=22)Glyph(R.drawable.ic_arrow_up,OnBlue,minOf(17,(menu.pitch*.55f).toInt()))
    }
   }
  }
 }
}
