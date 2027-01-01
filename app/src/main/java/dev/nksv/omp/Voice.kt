package dev.nksv.omp

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.util.Locale

internal const val LanguageKey = "voice.language"
private enum class VoiceStage { Checking, Ready, Downloading, Removing }

// Keep the activity result registered across configuration changes and navigation.
@Composable internal fun rememberSystemVoice(vm: Pocket): () -> Unit {
 var owner by rememberSaveable { mutableStateOf<String?>(null) }
 val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
  val chat = owner
  owner = null
  if (result.resultCode == Activity.RESULT_OK && chat != null) {
   val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
   if (text.isNullOrBlank()) vm.toast(Language.localized(vm.ctx).getString(R.string.voice_no_speech))
   else vm.acceptSystemVoice(chat, text)
  }
 }
 return {
  owner = vm.externalInputOwner()
  try {
   launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
   vm.sheet = PocketSheet.None
  } catch (_: RuntimeException) {
   owner = null
   vm.toast(Language.localized(vm.ctx).getString(R.string.voice_no_service))
  }
 }
}

@Composable internal fun VoiceSheet(vm: Pocket, systemVoice: () -> Unit) {
 val context = LocalContext.current
 val scope = rememberCoroutineScope()
 val engine = remember { TinyAsr(vm.ctx) }
 val inChat = vm.sheet == PocketSheet.Dictate
 var selected by remember {
  val locale = Locale.getDefault().language
  val saved = vm.prefs.getString(LanguageKey, locale)
  mutableIntStateOf(TinyAsr.languages.indexOf(saved).coerceAtLeast(0))
 }
 val names = remember { TinyAsr.languages.map { code ->
  Locale.forLanguageTag(code).let { language ->
   language.getDisplayLanguage(language).replaceFirstChar { it.titlecase(language) }
  }
 } }
 var installed by remember { mutableStateOf(false) }
 var partial by remember { mutableStateOf(false) }
 suspend fun refreshPack() {
  val state = withContext(Dispatchers.IO) { engine.installed() to engine.hasPartial() }
  installed = state.first
  partial = state.second
 }
 var stage by remember { mutableStateOf(VoiceStage.Checking) }
 var job by remember { mutableStateOf<Job?>(null) }
 var progress by remember { mutableIntStateOf(0) }
 var error by remember { mutableStateOf<String?>(null) }
 val denied = inChat && installed
 var confirmRemove by remember { mutableStateOf(false) }
 val chooseLanguage: (Int) -> Unit = {
  selected = it
  vm.prefs.edit().putString(LanguageKey, TinyAsr.languages[it]).apply()
 }
 val close: () -> Unit = { job?.cancel(); vm.sheet = PocketSheet.None }

 fun operate(next: VoiceStage, block: suspend () -> Unit) {
  if (stage != VoiceStage.Ready || job?.isCompleted == false) return
  stage = next
  error = null
  job = scope.launch {
   try {
    block()
   } catch (e: CancellationException) {
    throw e
   } catch (e: Exception) {
    error = when {
     stage == VoiceStage.Downloading -> installError(e, InstallPart.Voice)
     e is TinyAsrError -> context.getString(e.messageId, e.status)
     else -> context.getString(R.string.voice_failed)
    }
   } finally {
    if (isActive) {
     refreshPack()
     stage = VoiceStage.Ready
    }
   }
  }
 }

 LaunchedEffect(engine) {
  refreshPack()
  stage = VoiceStage.Ready
 }
 Sheet(vm, stringResource(R.string.voice_title), close) {
  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=2.dp),
   verticalArrangement=Arrangement.spacedBy(10.dp)) {
   Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=4.dp), verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(10.dp)) {
    Box(Modifier.size(36.dp).pane(Surface2,13), contentAlignment=Alignment.Center) {
     Glyph(R.drawable.ic_audio_lines, Sky, 20)
    }
    Column(Modifier.weight(1f)) {
     Text(stringResource(R.string.voice_local), color=Ink, fontWeight=Medium, fontSize=15.sp)
     if (installed) Text(stringResource(R.string.voice_installed), color=Mint, fontSize=13.sp)
     else Text(stringResource(R.string.voice_description), color=Muted, fontSize=12.5.sp)
    }
    if(!inChat&&(installed||partial)&&stage==VoiceStage.Ready){
     Round(R.drawable.ic_trash_2,stringResource(R.string.voice_delete),androidx.compose.ui.graphics.Color.Transparent,Alarm,36,17){confirmRemove=true}
    }
   }
   when (stage) {
    VoiceStage.Ready -> {
     val languages=stringResource(R.string.voice_language)
     Box(Modifier.semantics{contentDescription=languages}){ChoiceBar(names,selected,chooseLanguage)}
     error?.let { Text(it, Modifier.semantics{liveRegion=LiveRegionMode.Polite}, color=Alarm, fontSize=14.sp) }
     if (denied) {
      Text(stringResource(R.string.voice_permission), color=Alarm)
      TextButton({
       context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+context.packageName)))
      }) { Text(stringResource(R.string.voice_settings), color=Sky) }
     }
     if (!installed) {
      val button = if (partial) bi("Продолжить загрузку", "Resume download")
       else stringResource(R.string.voice_size, TinyAsr.downloadMb)
      Primary(button, icon=R.drawable.ic_download) {
       progress = 0
       operate(VoiceStage.Downloading) {
        engine.install { progress = it }
        if (inChat) vm.sheet = PocketSheet.None
       }
      }
     }
     if (inChat) Item(R.drawable.ic_mic, stringResource(R.string.voice_system),
      stringResource(R.string.voice_system_hint), arrow=false, action=systemVoice)
    }
    VoiceStage.Downloading -> {
     Text(stringResource(R.string.voice_downloading, progress), color=Ink)
     LinearProgressIndicator(progress={progress/100f}, modifier=Modifier.fillMaxWidth(), color=Sky, trackColor=Surface2)
     TextButton(close) { Text(stringResource(R.string.voice_cancel), color=Sky) }
    }
    else -> {
     LinearProgressIndicator(Modifier.fillMaxWidth(), color=Sky, trackColor=Surface2)
    }
   }
  }
 }
 if (confirmRemove) Confirm(stringResource(R.string.voice_delete_question), stringResource(R.string.voice_delete_detail),
  stringResource(R.string.voice_delete), { confirmRemove=false }) {
  confirmRemove = false
  operate(VoiceStage.Removing) { engine.remove() }
 }
}
