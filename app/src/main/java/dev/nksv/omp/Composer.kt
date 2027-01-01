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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

private class EffortPicker(val model:Model?){
 val values=sendChoices(false,model)
 var open by mutableStateOf(false)
}
private val LocalEffortPicker=compositionLocalOf<EffortPicker?>{null}
private val LocalAddAnchor=staticCompositionLocalOf<AddAnchor>{error("No composer host")}

// The effort panel owns the window edge. Put it above the dock, without
// moving the draft, changing the IME connection or animating the chat again.
@Composable internal fun EffortHost(vm:Pocket,modifier:Modifier=Modifier,body:@Composable ()->Unit){
 val model=remember(vm.models,vm.chosen,vm.accounts){vm.current?.takeIf{it.source in vm.accounts}}
 val picker=remember(vm.activeId,model,vm.activeBusy,vm.sheet,vm.tab,vm.panel,vm.projectPage){EffortPicker(model)}
 val add=remember{AddAnchor()}
 val adding=vm.sheet==PocketSheet.Add
 val models=LocalKeyboardModels.current
 val choosing=models?.editor!=null&&vm.sheet==PocketSheet.Models
 val dismiss:()->Unit={
  if(choosing)models?.back?.invoke() else if(adding)vm.sheet=PocketSheet.None else picker.open=false
 }
 val overlay=picker.open||adding||choosing
 Box(modifier.onGloballyPositioned{add.origin=it.positionInRoot().round()}
  .then(if(overlay)effortBack(dismiss) else Modifier),contentAlignment=Alignment.BottomCenter){
  CompositionLocalProvider(LocalEffortPicker provides picker,LocalAddAnchor provides add){
   Box(Modifier.fillMaxSize().then(if(overlay)Modifier.clearAndSetSemantics{} else Modifier)){body()}
  }
  AddBubble(vm,add)
  if(models!=null)KeyboardModelOverlay(vm,models,choosing)
  if(model!=null)key(picker){
   val motion=LocalLook.current.motion
   androidx.compose.animation.AnimatedVisibility(picker.open,modifier=Modifier.matchParentSize(),
    enter=if(motion==Motion.OFF)androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn(tween(130)),
    exit=if(motion==Motion.OFF)androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut(tween(108))){
    Box(Modifier.fillMaxSize().background(Ground.copy(alpha=.58f)),contentAlignment=Alignment.BottomCenter){
     Box(Modifier.matchParentSize().semantics{contentDescription=bi("Закрыть настройку рассуждений","Close reasoning settings")}
      .clickable(remember{MutableInteractionSource()},indication=null,role=Role.Button,onClick=dismiss))
     Box(Modifier.fillMaxWidth().imePadding()){
      QuickEffort(vm,model,picker.values){dismiss();vm.pickModels()}
     }
    }
   }
  }
 }
}

private enum class DraftAction{Open,Close,Send}

private class DraftTransition{
 val visible=Animatable(1f)
 var action by mutableStateOf<DraftAction?>(null)
 var compactHeight=0
}
private val LocalDraftTransition=staticCompositionLocalOf<DraftTransition>{error("No chat layout")}

// Cover the layout change with a surface rising from the composer. Only the
// drawing and layer transforms read the clock, so the text wraps just once.
@Composable private fun BoxScope.DraftVeil(vm:Pocket,draft:DraftTransition){
 val action=draft.action?:return
 val motion=LocalLook.current.motion
 val ground=Ground
 val id=vm.activeId
 LaunchedEffect(draft,action,motion){
  val open=action==DraftAction.Open
  val full=motion==Motion.FULL
  val sending=action==DraftAction.Send
  if(sending)draft.visible.snapTo(0f)
  else if(open!=vm.draftExpanded){
   if(motion!=Motion.OFF)draft.visible.animateTo(0f,tween(if(!full)65 else if(open)130 else 98,easing=FastOutLinearInEasing))
   if(vm.activeId!=id||draft.action!=action)return@LaunchedEffect
   vm.draftExpanded=open
  }
  val duration=when{!full->95;sending->145;open->195;else->170}
  if(motion==Motion.OFF)draft.visible.snapTo(1f)
  else draft.visible.animateTo(1f,tween(duration,easing=LinearOutSlowInEasing))
  draft.action=null
 }
 if(motion==Motion.OFF)return
 // Isolate redraws from the conversation, including inline WebViews.
 Spacer(Modifier.matchParentSize().graphicsLayer{clip=true}.drawBehind{
  val visible=draft.visible.value
  if(visible>=1f)return@drawBehind
  val mask=1f-visible
  if(vm.draftExpanded||motion==Motion.CALM)drawRect(ground,alpha=mask)
  else{
   val y=(size.height-draft.compactHeight).coerceAtLeast(0f)*visible*visible
   val radius=24.dp.toPx()*visible
   drawRect(ground,alpha=mask*.52f)
   drawRoundRect(ground,Offset(0f,y),Size(size.width,size.height-y+radius),CornerRadius(radius),alpha=mask)
  }
 })
}

@Composable internal fun ChatLayout(vm:Pocket,body:@Composable ColumnScope.()->Unit){
 val picker=LocalEffortPicker.current
 if(picker==null){EffortHost(vm){ChatLayout(vm,body)};return}
 val delivery=remember(picker){SendPicker()}
 val draft=remember(vm.activeId){DraftTransition()}
 val back=if(delivery.menu!=null)effortBack(delivery::clear) else Modifier
 Box(Modifier.fillMaxSize().onGloballyPositioned{delivery.origin=it.positionInWindow()}.then(back),contentAlignment=Alignment.BottomCenter){
  CompositionLocalProvider(LocalSendPicker provides delivery,LocalDraftTransition provides draft){
   Column(Modifier.fillMaxSize(),content=body)
  }
  DraftVeil(vm,draft)
  SendOverlay(delivery)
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

@Composable internal fun Composer(vm:Pocket,dictate:()->Unit,compact:Boolean=false,project:Boolean=false){
 val (voice,begin)=rememberDictation(vm,dictate)
 // The constraints subcomposition captures both the draft and the send state.
 // Replace them together when a saved conversation arrives after the first frame.
 key(vm.activeId){ComposerBody(vm,voice,begin,compact,project)}
}

// Read IME travel in the same measure pass as the scaffold. Reading it in
// composition makes the editor trail the keyboard by one frame.
private fun Modifier.keyboardGap(ime:WindowInsets)=layout{measurable,limits->
 val gap=(4.dp.roundToPx()+minOf(8.dp.roundToPx(),(ime.getBottom(this)*.06f).roundToInt()))
  .coerceAtMost(limits.maxHeight)
 val child=measurable.measure(limits.offset(vertical=-gap))
 layout(child.width,child.height+gap){child.place(0,0)}
}

// The trailing slot grows from the right, with a fixed icon and touch target.
// A disappearing action becomes inert immediately, even during a rapid resend.
@Composable private fun ActionSlot(visible:Boolean,content:@Composable ()->Unit){
 val motion=LocalLook.current.motion
 val progress=animateFloatAsState(if(visible)1f else 0f,
  if(motion==Motion.FULL)tween(165,easing=LinearOutSlowInEasing) else snap(),label="editor action")
 Box(Modifier.layout{measurable,limits->
  val width=48.dp.roundToPx().coerceAtMost(limits.maxWidth)
  val child=measurable.measure(limits.copy(minWidth=width,maxWidth=width))
  val shown=(width*progress.value).roundToInt()
  layout(shown,child.height){
   if(shown>0)child.placeRelativeWithLayer(shown-width,0){
    val t=progress.value
    alpha=((t-.28f)/.72f).coerceIn(0f,1f)
    scaleX=.82f+.18f*t
    scaleY=scaleX
   }
  }
 }.height(48.dp),contentAlignment=Alignment.Center){
  if(visible)content()
 }
}

@Composable internal fun ComposerBody(vm:Pocket,voice:Dictation,begin:()->Unit,compact:Boolean=false,project:Boolean=false){
 val keyboard=LocalSoftwareKeyboardController.current
 val focus=LocalFocusManager.current
 val picker=requireNotNull(LocalEffortPicker.current)
 val delivery=LocalSendPicker.current
 val run=vm.activeRun
 val remote=vm.collab.current
 var focused by remember{mutableStateOf(false)}
 val expanded=vm.draftExpanded
 val draft=LocalDraftTransition.current
 val fullMotion=LocalLook.current.motion==Motion.FULL
 val input=remember{FocusRequester()}
 var editing by remember{mutableStateOf(TextFieldValue(vm.draft,TextRange(vm.draft.length)))}
 val value=if(editing.text==vm.draft)editing else TextFieldValue(vm.draft,TextRange(vm.draft.length))
 SideEffect{if(editing!=value)editing=value}
 var layout by remember{mutableStateOf<TextLayoutResult?>(null)}
 val scroll=rememberScrollState()
 val long by remember(scroll){derivedStateOf{(layout?.lineCount?:0)>5||scroll.canScrollForward||scroll.canScrollBackward}}
 val textHeight by remember{derivedStateOf{layout?.size?.height?:0}}
 val brief=compact&&remote==null&&!voice.active&&run==null&&!vm.importing&&(!focused||project)&&!picker.open&&!expanded&&
  vm.draft.isEmpty()&&vm.attachments.isEmpty()&&!WindowInsets.isImeVisible
 val level=picker.values.firstOrNull{
  if(vm.orchestration)it.orchestration else it.effort==vm.effort
 }?.label?:picker.values.firstOrNull()?.label
 val hasContent=value.text.isNotBlank()||vm.attachments.isNotEmpty()
 val waiting=run?.waiting.orEmpty()
 val motion=LocalMotion.current
 val pulse=rememberPulse()
 val openAiPicker=LocalLook.current.openAiPicker
 val keyboardModels=LocalKeyboardModels.current
 val overKeyboard=!openAiPicker&&focused&&WindowInsets.isImeVisible
 fun chooseModel(efforts:Boolean=false){
  if(overKeyboard&&vm.accounts.isNotEmpty())keyboardModels?.editor=input
  vm.pickModels(efforts=efforts)
 }
 fun expandDraft(open:Boolean){
  if(!motion&&draft.action==null)vm.draftExpanded=open
  else draft.action=if(open)DraftAction.Open else DraftAction.Close
 }
 val back=when{
  picker.open||delivery.menu!=null||vm.sheet!=PocketSheet.None->Modifier
  voice.active->effortBack{pulse(Pulse.Cancel);voice.cancel()}
  expanded||draft.action==DraftAction.Open->effortBack{expandDraft(false)}
  else->Modifier
 }
 fun send(mode:Delivery){
  if(!hasContent||vm.importing||vm.sheet==PocketSheet.Add||vm.sheet==PocketSheet.Models||picker.open||voice.active||run?.submitting!=null)return
  keyboard?.hide()
  focus.clearFocus()
  // Sending never waits for the editor transition, even mid-expansion.
  if((motion&&vm.draftExpanded)||draft.action!=null)draft.action=DraftAction.Send
  vm.draftExpanded=false
  vm.sendTo(run,mode)
 }
 // The caret needs glyph geometry on every edit. Recompose the outer
 // controls only when the line height or the overflow flag actually changes.
 LaunchedEffect(scroll,focused){
  if(!focused)return@LaunchedEffect
  snapshotFlow{Triple(editing,layout,scroll.viewportSize)}.collect{(field,result,viewport)->
   if(result==null||result.layoutInput.text.text!=field.text||viewport<=0)return@collect
   val caret=result.getCursorRect(field.selection.end)
   when{
    caret.bottom>scroll.value+viewport->scroll.scrollTo((caret.bottom-viewport).roundToInt())
    caret.top<scroll.value->scroll.scrollTo(caret.top.roundToInt())
   }
  }
 }
 val recording=voice.active
 val enter=remember{Animatable(if(recording)1f else 0f)}
 LaunchedEffect(recording,motion){
  if(motion)enter.animateTo(if(recording)1f else 0f,tween(if(recording)200 else 150)) else enter.snapTo(if(recording)1f else 0f)
 }
 @Composable fun controls(openness:Float){
  val transition=Modifier.fillMaxWidth().graphicsLayer{
   alpha=if(recording).65f+.35f*enter.value else 1f-.4f*enter.value
  }
  if(recording){Box(transition){VoiceBar(voice,run,vm)};return}
  Row(transition,verticalAlignment=Alignment.CenterVertically){
   val full=remote==null&&vm.editing&&vm.approval==Approval.Full
   val anchor=LocalAddAnchor.current
   Box(Modifier.size(48.dp).onGloballyPositioned{anchor.button=IntRect(it.positionInRoot().round(),it.size)},contentAlignment=Alignment.Center){
    InputButton(R.drawable.ic_plus,stringResource(if(full)R.string.add_full_access else R.string.add_action),
     20,tint=if(full)Alarm else Ink,feedback=Pulse.Open){vm.sheet=PocketSheet.Add}
    if(full)Glyph(R.drawable.ic_alert_triangle,Alarm,11,mod=Modifier.offset(x=8.dp,y=(-8).dp))
   }
   // Keep the middle of the compact row free for the text field. The model
   // label only fades in once the hint has cleared its baseline.
   if(openness<=.58f)Spacer(Modifier.weight(1f))
   else if(remote!=null){
    Row(Modifier.weight(1f).heightIn(min=48.dp).clip(rounded(15))
     .clickable(onClick=touch{vm.panel=PocketPanel.Computers}).padding(start=4.dp),
     verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
     Glyph(R.drawable.ic_monitor_smartphone,Sky,16,"Collab")
     Text(remote.model.ifBlank{remote.chat.pretty},color=Ink,fontSize=12.5.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }else ModelControls(picker.model,level,Modifier.weight(1f).graphicsLayer{alpha=(openness-.58f)/.42f},
    !brief&&run==null,vm.fastFor!=null&&vm.fastFor==picker.model?.key,{chooseModel()},{if(openAiPicker)picker.open=true else chooseModel(efforts=true)})
   ActionSlot(long&&!brief&&!expanded){
    InputButton(R.drawable.ic_expand,bi("Развернуть поле ввода","Expand composer"),17){expandDraft(true)}
   }
   InputButton(R.drawable.ic_mic,stringResource(R.string.voice_mic),19,feedback=null,onClick=begin)
   val pending=vm.importing||remote?.submitting==true||run?.submitting!=null||run?.stopping==true
   ActionSlot(pending||hasContent||run!=null||remote?.running==true){
    when{
     pending->Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
      val description=when{vm.importing->stringResource(R.string.importing);run?.stopping==true->bi("Остановка","Stopping");else->bi("Отправка","Sending")}
      CircularProgressIndicator(modifier=Modifier.size(18.dp).semantics{contentDescription=description},strokeWidth=2.dp,color=Sky)
     }
     hasContent->SendButton(run,vm,::send)
     run!=null||remote?.running==true->InputButton(R.drawable.ic_square,stringResource(R.string.stop_task),13,Ink,Ground,Pulse.Stop){vm.stop()}
    }
   }
  }
 }
 val ime=WindowInsets.ime.exclude(WindowInsets.navigationBars)
 val editor=if(expanded)Modifier.fillMaxSize().background(Ground).padding(horizontal=6.dp)
  .semantics{paneTitle=bi("Черновик","Draft")} else
  Modifier.widthIn(max=720.dp).fillMaxWidth().padding(start=11.dp,end=11.dp,top=3.dp)
 val editorAlpha=animateFloatAsState(if(picker.open)0f else 1f,
  if(motion)tween(if(picker.open)130 else 108) else snap(),label="effort editor")
 val shift=if(expanded)32.dp else (-12).dp
 BoxWithConstraints(editor.keyboardGap(ime).then(back).onSizeChanged{if(!expanded)draft.compactHeight=it.height}.graphicsLayer{
  alpha=editorAlpha.value
  translationY=if(fullMotion)shift.toPx()*(1f-draft.visible.value) else 0f
 }){
  val short=maxHeight<210.dp
  val roomForFiles=maxHeight>=140.dp
  // One reversible transition, anchored at the bottom. Keep the buttons
  // and editor mounted in place while the empty line moves between them.
  val goal=if(brief)0f else 1f
  val openness=if(!motion)goal else animateFloatAsState(goal,
   tween(if(fullMotion)235 else 120,easing=FastOutSlowInEasing),label="composer openness").value
  val margin=2.dp*openness
  val photoHeight=if(vm.attachments.any{it.image})(maxHeight*.27f).coerceIn(48.dp,108.dp) else 52.dp
  val line=with(LocalDensity.current){21.sp.toDp()}
  val available=(maxHeight-68.dp-(if(vm.attachments.isEmpty()||!roomForFiles)0.dp else photoHeight+8.dp)
   -(if(waiting.isNotEmpty()&&!short)26.dp else 0.dp)).coerceAtLeast(line)
  val natural=with(LocalDensity.current){textHeight.toDp()}.coerceAtLeast(line)
  val target=if(recording)minOf(available,line*2) else minOf(available,natural,line*6)
  val height by animateDpAsState(target,if(motion)spring(.92f,710f) else snap(),label="editor height")
  // Keep the same BasicTextField and focus connection in both layouts.
  val shape=if(expanded)Modifier.fillMaxSize() else Modifier.fillMaxWidth().pane(Surface2,24)
  Box(shape,contentAlignment=Alignment.Center){
   VoiceAmbient(voice,Modifier.matchParentSize())
   Box(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=margin),contentAlignment=Alignment.Center){
   Column((if(expanded)Modifier.fillMaxSize() else Modifier.fillMaxWidth()).padding(bottom=48.dp*openness)){
    if(waiting.isNotEmpty()&&!short&&!expanded){
     val item=waiting.last()
     val status=if(item.mode==Delivery.Queue)bi("В очереди","Queued") else bi("Уточнение","Steering")
     val count=if(waiting.size>1)" ("+waiting.size+")" else ""
     Text(status+count+"  ·  "+item.line.body.lineSequence().first(),Modifier.padding(start=13.dp,end=13.dp,top=6.dp)
      .semantics{liveRegion=LiveRegionMode.Polite},fontSize=12.sp,lineHeight=18.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
    val showFiles=vm.attachments.isNotEmpty()&&roomForFiles
    if(showFiles)Box(Modifier.padding(end=if(expanded)48.dp else 0.dp)){
     DraftFiles(vm,if(expanded)minOf(photoHeight,68.dp) else photoHeight){
      keyboard?.hide();focus.clearFocus();vm.openFile(it)
     }
    }
    val side=50.dp-38.dp*openness
    val space=lerp(48.dp,height,openness)
    val alignment=BiasAlignment(if(project)-openness else -1f,0f)
    Box(Modifier.fillMaxWidth().weight(1f,fill=expanded).padding(start=side,end=if(expanded&&!showFiles)44.dp else side)
     .padding(top=11.dp*openness,bottom=5.dp*openness)
     .then(if(expanded)Modifier.fillMaxHeight() else Modifier.height(space))
     .then(if(recording)Modifier else Modifier.scrollFade(scroll,if(expanded)Ground else Surface2)),contentAlignment=if(openness<1f)alignment else Alignment.TopStart){
     if(!recording&&value.text.isEmpty())Text(if(remote!=null)bi("Задача для ","Task for ")+remote.chat.pretty else if(project&&vm.attachments.isEmpty())bi("Новый чат","New chat") else stringResource(if(run!=null)R.string.message_next else if(vm.attachments.isEmpty())R.string.message_hint else R.string.message_files),
      color=Muted,fontSize=15.sp,lineHeight=21.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     if(project)LaunchedEffect(vm.focusRequest){
      if(vm.focusProjectInput){
       vm.focusProjectInput=false
       input.requestFocus()
       keyboard?.show()
      }
     }
     BasicTextField(value,{next->
      if(voice.active)return@BasicTextField
      picker.open=false
      if(keyboardModels?.editor===input&&vm.sheet==PocketSheet.Models&&next.text!=value.text)vm.sheet=PocketSheet.None
      editing=next
      if(next.text!=vm.draft)vm.updateDraft(next.text)
     },Modifier.fillMaxSize().then(if(recording)Modifier.alpha(0f).clearAndSetSemantics{} else Modifier).focusRequester(input).verticalScroll(scroll).onPreviewKeyEvent{
      if(it.key==Key.Enter&&(it.isCtrlPressed||it.isMetaPressed)){
       if(it.type==KeyEventType.KeyDown&&it.nativeKeyEvent.repeatCount==0)send(if(it.isShiftPressed)Delivery.Queue else Delivery.Steer)
       true
      }else false
     }.onFocusChanged{focused=it.isFocused},enabled=!recording,onTextLayout={layout=it},
      textStyle=LocalTextStyle.current.copy(color=Ink,fontSize=15.sp,lineHeight=21.sp),cursorBrush=SolidColor(if(project&&brief)Color.Transparent else Sky),
      decorationBox={inner->Box(Modifier.fillMaxWidth().then(if(openness<1f)Modifier.heightIn(min=space) else Modifier),
       contentAlignment=Alignment.CenterStart){inner()}})
     if(recording)VoicePreview(voice,value.text)
    }
   }
   Box(Modifier.align(Alignment.BottomCenter)){controls(openness)}
   if(expanded)Box(Modifier.align(Alignment.TopEnd)){
    InputButton(R.drawable.ic_contract,bi("Свернуть поле ввода","Collapse composer"),18){expandDraft(false)}
   }
   }
  }
 }
}

internal fun Modifier.scrollFade(scroll:ScrollState,surface:Color)=drawWithCache{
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
@Composable private fun ModelControls(model:Model?,effort:String?,modifier:Modifier,enabled:Boolean,fast:Boolean,
 choose:()->Unit,adjust:()->Unit){
 val label=stringResource(R.string.choose_model)
 val name=model?.let{shortModel(it.name)}?:label
 val description=stringResource(R.string.edit_effort)
 BoxWithConstraints(modifier){
  val small=maxWidth<126.dp
  val reserve=if(effort==null)0.dp else minOf(maxWidth*.48f,with(LocalDensity.current){(effort.length*6+if(fast)25 else 10).sp.toDp()}).coerceAtLeast(48.dp)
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
     Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
      if(fast)Glyph(R.drawable.ic_zap,Sky,13,"Fast")
      Text(effort,color=Muted,fontSize=if(small)11.sp else 12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     }
    }
   }
  }
 }
}
