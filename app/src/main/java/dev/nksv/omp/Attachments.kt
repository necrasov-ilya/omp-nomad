package dev.nksv.omp

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
    if(success)vm.toast("Камера не сохранила снимок")
   }
  }
 }
 return {type->
  when{
   vm.importing->vm.toast(vm.ctx.getString(R.string.import_wait))
   vm.importBlocked->vm.toast(vm.ctx.getString(R.string.import_busy))
   vm.attachments.size>=AttachmentLimit->vm.toast(vm.ctx.getString(R.string.import_full,AttachmentLimit))
   else->{
    owner=vm.externalInputOwner()
    try{
     if(type==Camera){
      directory.mkdirs()
      val photo=File.createTempFile("photo-",".jpg",directory)
      capture=photo.name
      camera.launch(FileProvider.getUriForFile(vm.ctx,vm.ctx.packageName+".exports",photo))
     }else picker.launch(arrayOf(type))
     vm.sheet=PocketSheet.None
    }catch(_:Exception){
     capture?.let{File(directory,it).delete()}
     owner=null
     capture=null
     vm.toast(if(type==Camera)"Не удалось открыть камеру" else vm.ctx.getString(R.string.import_unavailable))
    }
   }
  }
 }
}

internal val LocalAttachmentPicker=staticCompositionLocalOf<(String)->Unit>{error("Missing attachment picker")}

@Composable internal fun AddBubble(vm:Pocket){
 val close={vm.sheet=PocketSheet.None}
 ActionBubble(stringResource(R.string.add_title),anchorGap=2.dp,close=close,visible=vm.sheet==PocketSheet.Add){
  val pick=LocalAttachmentPicker.current
  BubbleAction(R.drawable.ic_camera,stringResource(R.string.add_camera)){close();pick(Camera)}
  BubbleAction(R.drawable.ic_image,stringResource(R.string.add_photo)){close();pick("image/*")}
  BubbleAction(R.drawable.ic_paperclip,stringResource(R.string.add_files)){close();pick("*/*")}
  Rule()
  BubbleAction(R.drawable.ic_zap,"Быстрые действия"){vm.sheet=PocketSheet.Shortcuts}
  val full=vm.editing&&vm.approval==Approval.Full
  BubbleAction(if(full)R.drawable.ic_alert_triangle else R.drawable.ic_shield_check,
   "Доступ к командам",if(full)Alarm else Ink){vm.sheet=PocketSheet.Access}
 }
}
