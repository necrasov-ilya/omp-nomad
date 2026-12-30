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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
 val dismiss:()->Unit={picker.open=false}
 val back=if(picker.open)effortBack(dismiss) else Modifier
 Box(Modifier.fillMaxSize().then(back),contentAlignment=Alignment.BottomCenter){
  CompositionLocalProvider(LocalEffortPicker provides picker){
   Column(Modifier.fillMaxSize().then(if(picker.open)Modifier.clearAndSetSemantics{} else Modifier),content=body)
  }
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
 val keyboard=LocalSoftwareKeyboardController.current
 val focus=LocalFocusManager.current
 var focused by remember{mutableStateOf(false)}
 val picker=LocalEffortPicker.current
 val brief=compact&&!vm.activeBusy&&!vm.importing&&!focused&&!picker.open&&vm.draft.isEmpty()&&vm.attachments.isEmpty()&&!WindowInsets.isImeVisible
 val busy=vm.activeBusy
 val level=if(picker.values.size>1)vm.effort.takeIf{it in picker.values}?:"inherit" else null
 val hasContent=vm.draft.isNotBlank()||vm.attachments.isNotEmpty()
 fun send(){
  if(!hasContent||busy||vm.importing||picker.open)return
  keyboard?.hide()
  focus.clearFocus()
  vm.send()
 }
 @Composable fun controls(){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   val full=vm.editing&&vm.approval==Approval.Full
   Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
    Round(R.drawable.ic_plus,stringResource(if(full)R.string.add_full_access else R.string.add_action),
     Color.Transparent,if(full)Alarm else Ink,48,25){vm.sheet=PocketSheet.Add}
    if(full)Glyph(R.drawable.ic_alert_triangle,Alarm,13,mod=Modifier.align(Alignment.TopEnd))
   }
   if(brief)Spacer(Modifier.weight(1f))
   else ModelControls(picker.model,level,Modifier.weight(1f),!busy,{vm.pickModels()},{picker.open=true})
   Round(R.drawable.ic_mic,stringResource(R.string.voice_mic),Color.Transparent,Ink,48,22,dictate)
   when{
    busy->Round(R.drawable.ic_square,stringResource(R.string.stop_task),Ink,Ground,48,17){vm.stop()}
    vm.importing->Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
     val description=stringResource(R.string.importing)
     CircularProgressIndicator(modifier=Modifier.size(20.dp).semantics{contentDescription=description},strokeWidth=2.dp,color=Sky)
    }
    hasContent->Round(R.drawable.ic_arrow_up,stringResource(R.string.send_message),Blue,OnBlue,48,23,::send)
   }
  }
 }
 // Keep the same text field, selection and IME connection in all three presentations.
 val visible=if(picker.open)Modifier.alpha(0f) else Modifier
 val bottom=if(WindowInsets.isImeVisible)12.dp else 4.dp
 Column(Modifier.widthIn(max=720.dp).fillMaxWidth().padding(start=16.dp,end=16.dp,top=4.dp,bottom=bottom).then(visible)){
  if(vm.attachments.isNotEmpty())Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   vm.attachments.forEach{a->
    Row(Modifier.pane(Surface2,22),verticalAlignment=Alignment.CenterVertically){
     Row(Modifier.clickable(role=Role.Button,onClickLabel="Открыть файл",onClick=touch{
      keyboard?.hide();focus.clearFocus();vm.openFile(a.name)
     }).heightIn(min=48.dp).padding(start=14.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
      Glyph(fileIcon(a.name.substringAfterLast('.',"")),Sky,18)
      Text(a.name,Modifier.widthIn(max=190.dp),color=Ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     }
     Round(R.drawable.ic_x,"Убрать ${a.name}",Color.Transparent,Muted,48,17){vm.attachments=vm.attachments-a}
    }
   }
  }
  val edge=4.dp+RowGap/2
  Box(Modifier.fillMaxWidth().pane(Surface2,if(brief)28 else 26).padding(horizontal=4.dp).padding(top=if(brief)edge else 0.dp,bottom=edge),
   contentAlignment=Alignment.Center){
   Column(Modifier.fillMaxWidth()){
    BasicTextField(vm.draft,{picker.open=false;vm.updateDraft(it)},Modifier.fillMaxWidth().weight(1f,fill=false).heightIn(max=160.dp)
     .onPreviewKeyEvent{
      if(it.key==Key.Enter&&(it.isCtrlPressed||it.isMetaPressed)){
       if(it.type==KeyEventType.KeyDown&&it.nativeKeyEvent.repeatCount==0)send()
       true
      }else false
     }.padding(horizontal=if(brief)48.dp else 0.dp).onFocusChanged{focused=it.isFocused},
     maxLines=6,textStyle=LocalTextStyle.current.copy(color=Ink,fontSize=16.sp,lineHeight=23.sp),cursorBrush=SolidColor(Sky),
     decorationBox={inner->Box(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=if(brief)6.dp else 13.dp)
      .padding(top=if(brief)0.dp else 10.dp,bottom=if(brief)0.dp else 2.dp),contentAlignment=Alignment.CenterStart){
      if(vm.draft.isEmpty())Text(stringResource(if(busy)R.string.message_next else if(vm.attachments.isEmpty())R.string.message_hint else R.string.message_files),color=Muted,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
      inner()
     }})
    if(!brief)controls()
   }
   if(brief)controls()
  }
 }
}

// Model and effort are independent buttons. On small screens the brain remains a full-size target.
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ModelControls(model:Model?,level:String?,modifier:Modifier,enabled:Boolean,
 choose:()->Unit,adjust:()->Unit){
 val label=stringResource(R.string.choose_model)
 val name=model?.let{shortModel(it.name)}?:label
 val effort=level?.let{levels[it]}
 val description=stringResource(R.string.edit_effort)
 BoxWithConstraints(modifier){
  val textSpace=maxWidth-48.dp
  val showEffort=effort!=null&&textSpace>=with(LocalDensity.current){150.sp.toDp()}
  val effortWidth=if(showEffort)maxWidth*.48f else 48.dp
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Row(Modifier.weight(1f).clip(rounded(18)).semantics{
    contentDescription=label
    if(model!=null)stateDescription=model.name+", "+vendor(model.source).name
   }.clickable(enabled=enabled,role=Role.Button,onClick=touch(choose))
    .heightIn(min=48.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
    Text(name,Modifier.weight(1f,false),fontSize=14.sp,lineHeight=19.sp,fontWeight=Medium,color=Ink,
     maxLines=if(model==null)2 else 1,overflow=TextOverflow.Ellipsis)
    if(enabled)Glyph(R.drawable.ic_chevron_down,Muted,16)
   }
   if(effort!=null){
    TooltipBox(positionProvider=TooltipDefaults.rememberPlainTooltipPositionProvider(),
     tooltip={PlainTooltip{Text("$description · $effort")}},state=rememberTooltipState()){
     Row(Modifier.widthIn(min=48.dp,max=effortWidth).clip(rounded(22))
      .semantics{contentDescription=description;stateDescription=effort}
      .clickable(enabled=enabled,role=Role.Button,onClick=touch(adjust)).heightIn(min=48.dp).padding(horizontal=6.dp),
      verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
      Glyph(R.drawable.ic_brain,Sky,19)
      if(showEffort)Text(effort,Modifier.padding(start=5.dp),color=Sky,fontSize=13.sp,lineHeight=18.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
     }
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
 val haptic=LocalHapticFeedback.current
 val tactile=LocalTouch.current
 fun tick(){if(tactile)haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)}
 fun save(i:Int){if(values[i]!=vm.effort)vm.select(model,values[i])}
 fun step(i:Int):Boolean{
  if(i !in values.indices||i==index)return false
  tick();save(i);return true
 }
 Column(Modifier.widthIn(max=560.dp).fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp).semantics{paneTitle="Уровень рассуждения"}){
  Row(Modifier.fillMaxWidth().padding(bottom=8.dp).background(Ground,rounded(24)),verticalAlignment=Alignment.CenterVertically){
   Row(Modifier.weight(1f).clip(rounded(22)).clickable(role=Role.Button,onClick=touch(openModels))
    .heightIn(min=48.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,
    horizontalArrangement=Arrangement.spacedBy(10.dp)){
    Glyph(R.drawable.ic_brain,Sky,21,stringResource(R.string.choose_model))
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
  Canvas(Modifier.fillMaxWidth().height(64.dp).semantics{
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
  }.onFocusChanged{focused=it.isFocused}.focusable().pointerInput(values,rtl,tactile){
   awaitEachGesture{
    val down=awaitFirstDown();down.consume()
    val radius=size.height/2f
    val span=(size.width-2*radius).coerceAtLeast(1f)
    var previous=values.indexOf(vm.effort).coerceAtLeast(0)
    fun show(x:Float){
     val i=(((if(rtl)size.width-x else x)-radius)/span*last).roundToInt().coerceIn(0,last)
     if(i!=previous){tick();previous=i}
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
