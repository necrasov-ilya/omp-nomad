package dev.nksv.omp

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable internal fun rememberImport(vm: Pocket): (String) -> Unit {
 var owner by rememberSaveable { mutableStateOf<String?>(null) }
 val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
  val chat = owner
  owner = null
  vm.acceptPickedFiles(chat, files)
 }
 return { type ->
  when {
   vm.importing -> vm.toast(vm.ctx.getString(R.string.import_wait))
   vm.importBlocked -> vm.toast(vm.ctx.getString(R.string.import_busy))
   vm.attachments.size >= AttachmentLimit -> vm.toast(vm.ctx.getString(R.string.import_full, AttachmentLimit))
   else -> {
    owner = vm.externalInputOwner()
    try {
     picker.launch(arrayOf(type))
     vm.sheet = PocketSheet.None
    } catch (_: ActivityNotFoundException) {
     owner = null
     vm.toast(vm.ctx.getString(R.string.import_unavailable))
    }
   }
  }
 }
}

// Keep the activity result launcher in Root even when the menu disappears.
internal val LocalAttachmentPicker = staticCompositionLocalOf<(String)->Unit> { error("Missing attachment picker") }

@Composable internal fun AddBubble(vm:Pocket) {
 val pick=LocalAttachmentPicker.current
 val close={vm.sheet=PocketSheet.None}
 ActionBubble(stringResource(R.string.add_title),anchorGap=0.dp,close=close) {
  BubbleAction(R.drawable.ic_image,stringResource(R.string.add_photo)){close();pick("image/*")}
  BubbleAction(R.drawable.ic_paperclip,stringResource(R.string.add_files)){close();pick("*/*")}
  BubbleAction(R.drawable.ic_folder_open,stringResource(R.string.add_workspace)){close();vm.panel=PocketPanel.Files}
  Rule()
  BubbleAction(R.drawable.ic_zap,"Быстрые действия"){vm.sheet=PocketSheet.Shortcuts}
  if(vm.editing&&vm.approval==Approval.Full)
   BubbleAction(R.drawable.ic_alert_triangle,"Полный доступ",Alarm){vm.sheet=PocketSheet.Access}
 }
}
