package dev.nksv.omp

import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import java.io.File

private const val Camera="camera"

// The system camera receives a temporary grant for just this file. Keep its name
// across process recreation, and only remove the image after the import finishes.
@Composable internal fun rememberImport(vm:Pocket):(String)->Unit {
 var owner by rememberSaveable{mutableStateOf<String?>(null)}
 var capture by rememberSaveable{mutableStateOf<String?>(null)}
 val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){files->
  val chat=owner
  owner=null
  vm.acceptPickedFiles(chat,files)
 }
 val directory=remember(vm){File(vm.ctx.cacheDir,"camera")}
 val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){success->
  val chat=owner
  val photo=capture?.let{File(directory,it)}
  owner=null
  capture=null
  if(photo!=null){
   if(success&&photo.length()>0){
    vm.acceptPickedFiles(chat,listOf(Uri.fromFile(photo))){photo.delete()}
   }else{
    photo.delete()
    if(success)vm.toast(bi("Камера не сохранила снимок","The camera did not save the photo"))
   }
  }
 }
 fun takePhoto(){
  try{
      directory.mkdirs()
      val photo=File.createTempFile("photo-",".jpg",directory)
      capture=photo.name
      camera.launch(FileProvider.getUriForFile(vm.ctx,vm.ctx.packageName+".exports",photo))
  }catch(_:Exception){
   capture?.let{File(directory,it).delete()}
   owner=null;capture=null
   vm.toast(bi("Не удалось открыть камеру","Cannot open camera"))
  }
 }
 val cameraAccess=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(granted)takePhoto() else{owner=null;vm.toast(bi("Нет доступа к камере","Camera permission denied"))}
 }
 return {type->
  when{
   vm.importing->vm.toast(Language.localized(vm.ctx).getString(R.string.import_wait))
   vm.importBlocked->vm.toast(Language.localized(vm.ctx).getString(R.string.import_busy))
   vm.attachments.size>=AttachmentLimit->vm.toast(Language.localized(vm.ctx).getString(R.string.import_full,AttachmentLimit))
   else->{
    owner=vm.externalInputOwner()
    try{
     if(type==Camera){
      if(vm.ctx.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)
       takePhoto() else cameraAccess.launch(android.Manifest.permission.CAMERA)
     }else picker.launch(arrayOf(type))
     vm.sheet=PocketSheet.None
    }catch(_:Exception){
     capture?.let{File(directory,it).delete()}
     owner=null
     capture=null
     vm.toast(if(type==Camera)bi("Не удалось открыть камеру","Could not open camera") else Language.localized(vm.ctx).getString(R.string.import_unavailable))
    }
   }
  }
 }
}

internal val LocalAttachmentPicker=staticCompositionLocalOf<(String)->Unit>{error("Missing attachment picker")}

internal class AddAnchor {
 var origin by mutableStateOf(IntOffset.Zero)
 var button by mutableStateOf(IntRect.Zero)
}

// Keep the menu in the editor's window. A focusable Popup takes the IME
// connection and clips its own shadow to the popup's rectangular bounds.
@Composable internal fun AddBubble(vm:Pocket,anchor:AddAnchor){
 val motion=LocalLook.current.motion
 val visible=vm.sheet==PocketSheet.Add
 val state=remember{MutableTransitionState(false)}
 state.targetState=visible
 if(!visible&&(motion==Motion.OFF||state.isIdle&&!state.currentState))return
 val close={if(vm.sheet==PocketSheet.Add)vm.sheet=PocketSheet.None}
 val title=stringResource(R.string.add_title)
 Box(Modifier.fillMaxSize()){
  Box(Modifier.matchParentSize().semantics{contentDescription=bi("Закрыть меню вложений","Close attachments")}
   .clickable(remember{MutableInteractionSource()},indication=null,role=Role.Button,onClick=close))
  BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
   contentAlignment=Alignment.BottomStart){
   val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
   val density=androidx.compose.ui.platform.LocalDensity.current
   val halo=16.dp
   val button=anchor.button.translate(-anchor.origin)
   val start=with(density){if(rtl)maxWidth-button.right.toDp() else button.left.toDp()}
   val width=minOf(maxWidth,(244+64*(density.fontScale-1f).coerceIn(0f,1f)).dp+halo*2)
   val x=(start-halo).coerceIn(0.dp,maxWidth-width)
   // Prefer the space above the plus. On a short landscape window, slide
   // beside it and let the actions scroll within the visible frame.
   val above=maxHeight-with(density){button.top.toDp()}+2.dp-halo
   val beside=maxHeight-above<140.dp&&start+48.dp+width<=maxWidth
   val bottom=if(beside)0.dp else above.coerceIn(0.dp,(maxHeight-96.dp).coerceAtLeast(0.dp))
   val left=if(beside)start+48.dp else x
   val pivotX=((start+24.dp-left)/width).coerceIn(0f,1f)
   val pivot=TransformOrigin(if(rtl)1f-pivotX else pivotX,1f)
   AnimatedVisibility(state,modifier=Modifier.padding(start=left,bottom=bottom),
    enter=actionEnter(motion,pivot),exit=actionExit(motion,pivot)){
    val face=Ink.copy(alpha=.065f).compositeOver(Panel)
    val curve=(22*LocalLook.current.corners.factor).dp
    val shade=Color.Black.copy(if(Ground.luminance()<.5f).55f else .24f)
    Column(Modifier.width(width).padding(halo).drawWithCache{
     val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
      color=face.toArgb()
      setShadowLayer(11.dp.toPx(),0f,3.dp.toPx(),shade.toArgb())
     }
     val r=curve.toPx()
     onDrawBehind{drawContext.canvas.nativeCanvas.drawRoundRect(0f,0f,size.width,size.height,r,r,paint)}
    }.pane(face,22).border(1.dp,Ink.copy(.08f),rounded(22))
     .then(if(visible)Modifier.semantics{paneTitle=title} else Modifier.clearAndSetSemantics{})
     .verticalScroll(rememberScrollState()).padding(6.dp)){
     AttachmentActions(vm,close)
    }
   }
  }
  if(!visible)Box(Modifier.matchParentSize().clickable(enabled=false){})
 }
}

@Composable private fun AttachmentActions(vm:Pocket,close:()->Unit){
  val pick=LocalAttachmentPicker.current
  BubbleAction(R.drawable.ic_camera,stringResource(R.string.add_camera)){close();pick(Camera)}
  BubbleAction(R.drawable.ic_image,stringResource(R.string.add_photo)){close();pick("image/*")}
  if(!vm.active.remote){
   BubbleAction(R.drawable.ic_paperclip,stringResource(R.string.add_files)){close();pick("*/*")}
   Rule()
   BubbleAction(R.drawable.ic_zap,bi("Быстрые действия","Quick actions")){vm.sheet=PocketSheet.Shortcuts}
   val full=vm.editing&&vm.approval==Approval.Full
   BubbleAction(if(full)R.drawable.ic_alert_triangle else R.drawable.ic_shield_check,
    bi("Доступ к командам","Command permissions"),if(full)Alarm else Ink){vm.sheet=PocketSheet.Access}
  }
  if(vm.collab.showInChat&&!vm.composingInProject){
   BubbleAction(R.drawable.ic_monitor_smartphone,bi("Подключиться к диалогу","Connect to chat")){
    close();vm.panel=PocketPanel.Collab
   }
  }
}
