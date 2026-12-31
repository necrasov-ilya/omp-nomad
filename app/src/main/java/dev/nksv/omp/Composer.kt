@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class,androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package dev.nksv.omp

import android.os.Build
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

private class EffortPicker(val model:Model?){
 val values=model?.efforts.orEmpty()
 var open by mutableStateOf(false)
}
private val LocalEffortPicker=staticCompositionLocalOf<EffortPicker>{error("Composer requires ChatLayout")}

@Composable internal fun ChatLayout(vm:Pocket,body:@Composable ColumnScope.()->Unit){
 val model=remember(vm.models,vm.chosen,vm.accounts){vm.current?.takeIf{it.source in vm.accounts}}
 val picker=remember(vm.active.id,model,vm.activeBusy,vm.sheet,vm.tab,vm.panel){EffortPicker(model)}
 val delivery=remember(vm.active.id,model,vm.activeBusy,vm.sheet,vm.tab,vm.panel){SendPicker()}
 val dismiss:()->Unit={picker.open=false}
 val back=when{
  picker.open->effortBack(dismiss)
  delivery.menu!=null->effortBack(delivery::clear)
  else->Modifier
 }
 Box(Modifier.fillMaxSize().onGloballyPositioned{delivery.origin=it.positionInWindow()}.then(back),contentAlignment=Alignment.BottomCenter){
  CompositionLocalProvider(LocalEffortPicker provides picker,LocalSendPicker provides delivery){
   Column(Modifier.fillMaxSize().then(if(picker.open)Modifier.clearAndSetSemantics{} else Modifier),content=body)
  }
  SendOverlay(delivery)
  if(picker.open&&model!=null){
   Box(Modifier.matchParentSize().background(Ground.copy(alpha=.58f))
    .semantics{contentDescription="Закрыть настройку рассуждений"}
    .clickable(remember{MutableInteractionSource()},indication=null,role=Role.Button,onClick=dismiss))
   QuickEffort(vm,model,picker.values){dismiss();vm.pickModels()}
  }
 }
}

// The IME normally receives Back before the activity. Close this layer first, not the keyboard.
@Composable private fun effortBack(dismiss:()->Unit):Modifier{
 BackHandler(onBack=dismiss)
 if(Build.VERSION.SDK_INT<33)return Modifier.onPreInterceptKeyBeforeSoftKeyboard{
  if(it.key!=Key.Back)false else {
   if(it.type==KeyEventType.KeyUp&&!it.nativeKeyEvent.isCanceled)dismiss()
   true
  }
 }
 if(WindowInsets.isImeVisible){
  val view=LocalView.current
  val close by rememberUpdatedState(dismiss)
  DisposableEffect(view){
   val dispatcher=view.findOnBackInvokedDispatcher()
   val callback=OnBackInvokedCallback{close()}
   dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY,callback)
   onDispose{dispatcher?.unregisterOnBackInvokedCallback(callback)}
  }
 }
 return Modifier
}

@Composable internal fun Composer(vm:Pocket,dictate:()->Unit,compact:Boolean=false){
 val (voice,begin)=rememberDictation(vm,dictate)
 ComposerBody(vm,voice,begin,compact)
}

@Composable internal fun ComposerBody(vm:Pocket,voice:Dictation,begin:()->Unit,compact:Boolean=false){
 val keyboard=LocalSoftwareKeyboardController.current
 val focus=LocalFocusManager.current
 val picker=LocalEffortPicker.current
 val delivery=LocalSendPicker.current
 val run=vm.activeRun
 var focused by remember(vm.active.id){mutableStateOf(false)}
 var expanded by remember(vm.active.id){mutableStateOf(false)}
 var editing by remember(vm.active.id){mutableStateOf(TextFieldValue(vm.draft,TextRange(vm.draft.length)))}
 val value=if(editing.text==vm.draft)editing else TextFieldValue(vm.draft,TextRange(vm.draft.length))
 SideEffect{if(editing!=value)editing=value}
 var layout by remember(vm.active.id){mutableStateOf<TextLayoutResult?>(null)}
 val scroll=key(vm.active.id){rememberScrollState()}
 val long=(layout?.lineCount?:0)>5||scroll.canScrollForward||scroll.canScrollBackward
 val brief=compact&&run==null&&!vm.importing&&!focused&&!picker.open&&!voice.active&&!expanded&&
  vm.draft.isEmpty()&&vm.attachments.isEmpty()&&!WindowInsets.isImeVisible
 val level=if(picker.values.size>1)vm.effort.takeIf{it in picker.values}?:"inherit" else null
 val hasContent=vm.draft.isNotBlank()||vm.attachments.isNotEmpty()
 val waiting=run?.waiting.orEmpty()
 val motion=LocalMotion.current
 val pulse=rememberPulse()
 val back=when{
  picker.open||delivery.menu!=null->Modifier
  voice.active->effortBack{pulse(Pulse.Cancel);voice.cancel()}
  expanded->effortBack{expanded=false}
  else->Modifier
 }
 fun send(mode:Delivery){
  if(!hasContent||vm.importing||picker.open||voice.active||run?.submitting!=null)return
  keyboard?.hide()
  focus.clearFocus()
  expanded=false
  vm.sendTo(run,mode)
 }
 LaunchedEffect(value,layout,scroll.viewportSize,focused){
  // Restoring an unfocused draft must not scroll an empty trailing line into view.
  if(!focused)return@LaunchedEffect
  val result=layout?:return@LaunchedEffect
  if(result.layoutInput.text.text!=value.text||scroll.viewportSize<=0)return@LaunchedEffect
  val caret=result.getCursorRect(value.selection.end)
  val bottom=scroll.value+scroll.viewportSize
  when{
   caret.bottom>bottom->scroll.scrollTo((caret.bottom-scroll.viewportSize).roundToInt())
   caret.top<scroll.value->scroll.scrollTo(caret.top.roundToInt())
  }
 }
 val recording=voice.active
 val enter=remember(recording){Animatable(if(motion).62f else 1f)}
 LaunchedEffect(recording,motion){
  if(motion)enter.animateTo(1f,spring(.87f,790f)) else enter.snapTo(1f)
 }
 @Composable fun controls(){
  val transition=Modifier.fillMaxWidth().graphicsLayer{
   alpha=enter.value.coerceIn(0f,1f)
   translationY=(1-enter.value)*10.dp.toPx()
  }
  if(recording){Box(transition){VoiceBar(voice,run,vm)};return}
  Row(transition,verticalAlignment=Alignment.CenterVertically){
   val full=vm.editing&&vm.approval==Approval.Full
   Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
    InputButton(R.drawable.ic_plus,stringResource(if(full)R.string.add_full_access else R.string.add_action),
     20,tint=if(full)Alarm else Ink,feedback=Pulse.Open){vm.sheet=PocketSheet.Add}
    if(full)Glyph(R.drawable.ic_alert_triangle,Alarm,11,mod=Modifier.offset(x=8.dp,y=(-8).dp))
    if(vm.sheet==PocketSheet.Add)AddBubble(vm)
   }
   if(brief)Spacer(Modifier.weight(1f))
   else ModelControls(picker.model,level,Modifier.weight(1f),run==null,{vm.pickModels()},{picker.open=true})
   if(!brief&&(long||expanded)){
    InputButton(if(expanded)R.drawable.ic_contract else R.drawable.ic_expand,
     if(expanded)"Свернуть поле ввода" else "Развернуть поле ввода",16){expanded=!expanded}
   }
   InputButton(R.drawable.ic_mic,stringResource(R.string.voice_mic),19,feedback=null,onClick=begin)
   when{
    vm.importing||run?.submitting!=null||run?.stopping==true->Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
     val description=when{vm.importing->stringResource(R.string.importing);run?.stopping==true->"Остановка";else->"Отправка"}
     CircularProgressIndicator(modifier=Modifier.size(18.dp).semantics{contentDescription=description},strokeWidth=2.dp,color=Sky)
    }
    hasContent->SendButton(run,vm,::send)
    run!=null->InputButton(R.drawable.ic_square,stringResource(R.string.stop_task),13,Ink,Ground,Pulse.Stop){vm.stop()}
   }
  }
 }
 val bottom=if(WindowInsets.isImeVisible)8.dp else 3.dp
 BoxWithConstraints(Modifier.widthIn(max=720.dp).fillMaxWidth().padding(start=11.dp,end=11.dp,top=3.dp,bottom=bottom)
  .then(back).alpha(if(picker.open)0f else 1f)){
  val short=maxHeight<210.dp
  val roomForFiles=maxHeight>=140.dp
  val margin=if(brief)0.dp else 2.dp
  val photoHeight=if(vm.attachments.any{it.image})(maxHeight*.27f).coerceIn(48.dp,108.dp) else 52.dp
  val line=with(LocalDensity.current){21.sp.toDp()}
  val available=(maxHeight-60.dp-(if(vm.attachments.isEmpty()||!roomForFiles)0.dp else photoHeight+8.dp)
   -(if(waiting.isNotEmpty()&&!short)26.dp else 0.dp)).coerceAtLeast(line)
  val natural=with(LocalDensity.current){(layout?.size?.height?:0).toDp()}.coerceAtLeast(line)
  val target=if(expanded)available else minOf(available,natural,line*6)
  val height by animateDpAsState(target,if(motion)spring(.92f,710f) else snap(),label="editor height")
  Box(Modifier.fillMaxWidth().pane(Surface2,24).padding(horizontal=4.dp,vertical=margin),
   contentAlignment=Alignment.Center){
   Column(Modifier.fillMaxWidth()){
    if(waiting.isNotEmpty()&&!short){
     val item=waiting.last()
     val status=if(item.mode==Delivery.Queue)"В очереди" else "Уточнение"
     val count=if(waiting.size>1)" ("+waiting.size+")" else ""
     Text(status+count+"  ·  "+item.line.body.lineSequence().first(),Modifier.padding(start=13.dp,end=13.dp,top=6.dp)
      .semantics{liveRegion=LiveRegionMode.Polite},fontSize=12.sp,lineHeight=18.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
    if(vm.attachments.isNotEmpty()&&roomForFiles)DraftFiles(vm,photoHeight){
     keyboard?.hide();focus.clearFocus();vm.openFile(it)
    }
    Box(Modifier.fillMaxWidth().weight(1f,fill=false).padding(horizontal=if(brief)50.dp else 12.dp)
     .padding(top=if(brief)0.dp else 7.dp,bottom=if(brief)0.dp else 1.dp)
     .height(if(brief)48.dp else height).scrollFade(scroll,Surface2),contentAlignment=if(brief)Alignment.CenterStart else Alignment.TopStart){
     if(vm.draft.isEmpty())Text(stringResource(if(run!=null)R.string.message_next else if(vm.attachments.isEmpty())R.string.message_hint else R.string.message_files),
      color=Muted,fontSize=15.sp,lineHeight=21.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     // A cold boot installs the saved chat after an initially empty composition.
     // Give each chat its own internal text layout, selection and scroll state.
     key(vm.active.id){
      BasicTextField(value,{next->
       picker.open=false
       editing=next
       if(next.text!=vm.draft)vm.updateDraft(next.text)
      },Modifier.fillMaxSize().verticalScroll(scroll).onPreviewKeyEvent{
       if(it.key==Key.Enter&&(it.isCtrlPressed||it.isMetaPressed)){
        if(it.type==KeyEventType.KeyDown&&it.nativeKeyEvent.repeatCount==0)send(if(it.isShiftPressed)Delivery.Queue else Delivery.Steer)
        true
       }else false
      }.onFocusChanged{focused=it.isFocused},onTextLayout={layout=it},
       textStyle=LocalTextStyle.current.copy(color=Ink,fontSize=15.sp,lineHeight=21.sp),cursorBrush=SolidColor(Sky),
       decorationBox={inner->Box(Modifier.fillMaxWidth().then(if(brief)Modifier.heightIn(min=48.dp) else Modifier),
        contentAlignment=if(brief)Alignment.CenterStart else Alignment.TopStart){inner()}})
     }
    }
    if(!brief)controls()
   }
   if(brief)controls()
  }
 }
}

private fun Modifier.scrollFade(scroll:ScrollState,surface:Color)=drawWithCache{
 val edge=minOf(19.dp.toPx(),size.height*.25f)
 val clear=surface.copy(alpha=0f)
 val top=Brush.verticalGradient(listOf(surface,clear),0f,edge)
 val bottom=Brush.verticalGradient(listOf(clear,surface),size.height-edge,size.height)
 onDrawWithContent{
  drawContent()
  if(scroll.canScrollBackward)drawRect(top,size=Size(size.width,edge))
  if(scroll.canScrollForward)drawRect(bottom,topLeft=Offset(0f,size.height-edge),size=Size(size.width,edge))
 }
}

// Keep independent touch targets while the two labels read as one line.
@Composable private fun ModelControls(model:Model?,level:String?,modifier:Modifier,enabled:Boolean,
 choose:()->Unit,adjust:()->Unit){
 val label=stringResource(R.string.choose_model)
 val name=model?.let{shortModel(it.name)}?:label
 val effort=level?.let{levels[it]}
 val description=stringResource(R.string.edit_effort)
 BoxWithConstraints(modifier){
  val small=maxWidth<126.dp
  val reserve=if(effort==null)0.dp else minOf(maxWidth*.48f,with(LocalDensity.current){(effort.length*6+10).sp.toDp()}).coerceAtLeast(48.dp)
  val free=(maxWidth-reserve).coerceAtLeast(40.dp)
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Box(Modifier.widthIn(min=minOf(48.dp,free),max=free).heightIn(min=48.dp).clip(rounded(15)).semantics{
    contentDescription=label
    if(model!=null)stateDescription=model.name+", "+vendor(model.source).name
   }.clickable(enabled=enabled,role=Role.Button,onClick=touch(choose)).padding(start=4.dp,end=3.dp),contentAlignment=Alignment.CenterStart){
    Text(name,fontSize=if(small)11.sp else 12.5.sp,lineHeight=16.sp,fontWeight=Medium,color=Ink,
     maxLines=1,overflow=TextOverflow.Ellipsis)
   }
   if(effort!=null){
    Box(Modifier.weight(1f,fill=false).widthIn(min=48.dp).heightIn(min=48.dp).clip(rounded(15))
     .semantics{contentDescription=description;stateDescription=effort}
     .clickable(enabled=enabled,role=Role.Button,onClick=touch(adjust)).padding(start=1.dp,end=2.dp),
     contentAlignment=Alignment.CenterStart){
     Text(effort,color=Muted,fontSize=if(small)11.sp else 12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }
  }
 }
}

@Composable private fun QuickEffort(vm:Pocket,model:Model,values:List<String>,openModels:()->Unit){
 val last=values.lastIndex
 var preview by remember{mutableIntStateOf(-1)}
 val index=if(preview>=0)preview else values.indexOf(vm.effort).coerceAtLeast(0)
 val motion=LocalMotion.current
 val position=animateFloatAsState(index.toFloat(),if(motion)spring(1f,1150f) else snap(),label="effort")
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val pulse=rememberPulse()
 fun save(i:Int){if(values[i]!=vm.effort){pulse(Pulse.Confirm);vm.select(model,values[i])}}
 fun step(i:Int):Boolean{
  if(i !in values.indices||i==index)return false
  save(i);return true
 }
 Column(Modifier.widthIn(max=560.dp).fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp).semantics{paneTitle="Уровень рассуждения"}){
  Row(Modifier.fillMaxWidth().padding(bottom=8.dp).background(Ground,rounded(24)),verticalAlignment=Alignment.CenterVertically){
   val label=stringResource(R.string.choose_model)
   Row(Modifier.weight(1f).clip(rounded(22)).semantics{contentDescription=label}.clickable(role=Role.Button,onClick=touch(openModels))
    .heightIn(min=48.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,
    horizontalArrangement=Arrangement.spacedBy(10.dp)){

    Column(Modifier.weight(1f)){
     Text(shortModel(model.name),fontWeight=Medium,fontSize=15.sp,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
     Text(levels.getValue(values[index]),fontSize=14.sp,color=Sky)
    }
    Glyph(R.drawable.ic_chevron_right,Muted,17)
   }
   Round(R.drawable.ic_rotate_ccw,"Автоматически",Color.Transparent,Ink,48,20){save(0)}
  }
  var focused by remember{mutableStateOf(false)}
  val track=if(focused)Bubble else Surface2
  val fill=Blue
  val knob=if(fill.luminance()<.5f)Color.White else OnBlue
  val dot=Quiet.copy(alpha=.6f)
  Canvas(Modifier.fillMaxWidth().height(54.dp).semantics{
   contentDescription="Уровень рассуждения";stateDescription=levels.getValue(values[index])
   progressBarRangeInfo=androidx.compose.ui.semantics.ProgressBarRangeInfo(index.toFloat(),0f..last.toFloat(),last-1)
   setProgress{target->
    // With two stops TalkBack sends fractional increments for a continuous range.
    val next=when{
     last==1&&target>index->1
     last==1&&target<index->0
     else->target.roundToInt().coerceIn(0,last)
    }
    step(next)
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
  }.onFocusChanged{focused=it.isFocused}.focusable().pointerInput(values,rtl,pulse){
   awaitEachGesture{
    val down=awaitFirstDown();down.consume()
    val radius=size.height/2f
    val span=(size.width-2*radius).coerceAtLeast(1f)
    var previous=values.indexOf(vm.effort).coerceAtLeast(0)
    fun show(x:Float){
     val i=(((if(rtl)size.width-x else x)-radius)/span*last).roundToInt().coerceIn(0,last)
     if(i!=previous){pulse(Pulse.Tick);previous=i}
     preview=i
    }
    // Scrub locally. Only a completed gesture updates recents and the chat archive.
    try{
     show(down.position.x)
     if(drag(down.id){show(it.position.x);it.consume()})save(preview)
    }finally{preview=-1}
   }
  }){
   val radius=size.height/2
   val gap=(size.width-2*radius)/last
   val value=position.value.coerceIn(0f,last.toFloat())
   fun x(i:Float)=radius+gap*(if(rtl)last-i else i)
   val inset=radius*.32f
   val inner=radius-inset
   val start=if(rtl)x(value)-inner else inset
   drawRoundRect(track,cornerRadius=CornerRadius(radius))
   drawRoundRect(fill,Offset(start,inset),Size(value*gap+2*inner,2*inner),CornerRadius(inner))
   for(i in values.indices)drawCircle(if(i<=value)knob.copy(alpha=.32f) else dot,radius*.15f,Offset(x(i.toFloat()),radius))
   drawCircle(knob,radius*.56f,Offset(x(value),radius))
  }
 }
}
