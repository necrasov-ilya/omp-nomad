package dev.nksv.omp

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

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
   vm.workspaceBusy(vm.active.workspaceId) -> vm.toast(vm.ctx.getString(R.string.import_busy))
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

@Composable private fun RowScope.AttachmentTile(icon: Int, label: String, onTap: () -> Unit) {
 Column(Modifier.weight(1f).clip(rounded(20)).background(Surface2)
  .clickable(role=Role.Button, onClick=touch(onTap)).padding(horizontal=4.dp, vertical=14.dp),
  horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.spacedBy(8.dp)) {
  Glyph(icon, Sky, 24)
  Text(label, color=Ink, fontWeight=Medium, fontSize=14.sp, lineHeight=18.sp, textAlign=TextAlign.Center)
 }
}

@Composable internal fun AddSheet(vm: Pocket, pick: (String) -> Unit) {
 Sheet(vm, stringResource(R.string.add_title)) {
  Column(Modifier.verticalScroll(rememberScrollState())) {
   Row(Modifier.fillMaxWidth().padding(top=4.dp).height(IntrinsicSize.Min), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    AttachmentTile(R.drawable.ic_image, stringResource(R.string.add_photo)) { pick("image/*") }
    AttachmentTile(R.drawable.ic_paperclip, stringResource(R.string.add_files)) { pick("*/*") }
    AttachmentTile(R.drawable.ic_folder_open, stringResource(R.string.add_workspace)) { vm.sheet=PocketSheet.None; vm.panel=PocketPanel.Files }
   }
   Text(stringResource(R.string.add_limit, vm.attachments.size, AttachmentLimit, MaxFileMiB),
    Modifier.padding(vertical=12.dp).fillMaxWidth(), color=Muted, textAlign=TextAlign.Center, fontSize=13.sp)
   Rule()
   SearchItem(vm)
   Item(R.drawable.ic_zap, "Команды и Magic Words") { vm.sheet=PocketSheet.Shortcuts }
   if (vm.editing && vm.approval == Approval.Full)
    Item(R.drawable.ic_alert_triangle, "Полный доступ", "Команды и изменения без подтверждения", tint=Alarm) { vm.sheet=PocketSheet.Access }
   else Item(R.drawable.ic_shield_check, "Доступ к командам", extra=if(vm.editing) vm.approval.label else "Чтение") { vm.sheet=PocketSheet.Access }
   Item(R.drawable.ic_layers, "Провайдеры") { vm.sheet=PocketSheet.None; vm.tab=Tabs.Providers }
  }
 }
}
