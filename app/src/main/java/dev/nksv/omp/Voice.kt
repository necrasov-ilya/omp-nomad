package dev.nksv.omp

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import java.util.Locale

private const val LanguageKey = "voice.language"
private enum class VoiceStage { Checking, Ready, Downloading, Recording, Decoding, Removing }

// Keep the activity result registered across configuration changes and navigation.
@Composable internal fun rememberSystemVoice(vm: Pocket): () -> Unit {
 var owner by rememberSaveable { mutableStateOf<String?>(null) }
 val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
  val chat = owner
  owner = null
  if (result.resultCode == Activity.RESULT_OK && chat != null) {
   val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
   if (text.isNullOrBlank()) vm.toast(vm.ctx.getString(R.string.voice_no_speech))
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
   vm.toast(vm.ctx.getString(R.string.voice_no_service))
  }
 }
}

private fun Context.canRecord() =
 checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun timer(seconds: Int) = "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)

@Composable internal fun VoiceSheet(vm: Pocket, systemVoice: () -> Unit) {
 val context = LocalContext.current
 val lifecycle = LocalLifecycleOwner.current.lifecycle
 val scope = rememberCoroutineScope()
 val engine = remember { TinyAsr(vm.ctx) }
 val chat = remember { vm.active.id }
 val inChat = vm.sheet == PocketSheet.Dictate
 var quickStart by rememberSaveable { mutableStateOf(inChat) }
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
 var waitingPermission by remember { mutableStateOf(false) }
 var installed by remember { mutableStateOf(false) }
 var stage by remember { mutableStateOf(VoiceStage.Checking) }
 var job by remember { mutableStateOf<Job?>(null) }
 var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
 var progress by remember { mutableIntStateOf(0) }
 var meter by remember { mutableStateOf(VoiceMeter()) }
 var error by remember { mutableStateOf<String?>(null) }
 var denied by remember { mutableStateOf(false) }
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
     stage == VoiceStage.Recording -> context.getString(R.string.voice_unavailable)
     e is TinyAsrError -> context.getString(e.messageId, e.status)
     stage == VoiceStage.Downloading -> context.getString(R.string.voice_download_error)
     else -> context.getString(R.string.voice_failed)
    }
   } finally {
    recorder = null
    if (isActive) {
     installed = withContext(Dispatchers.IO) { engine.installed() }
     stage = VoiceStage.Ready
    }
   }
  }
 }

 fun start() {
  if (!inChat || vm.active.id != chat || !installed || !context.canRecord() ||
   !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
  denied = false
  operate(VoiceStage.Recording) {
   meter = VoiceMeter()
   val mic = VoiceRecorder(vm.ctx)
   recorder = mic
   val audio = mic.record { meter = it }
   stage = VoiceStage.Decoding
   val result = try {
    if (audio.isEmpty()) "" else engine.transcribe(audio, TinyAsr.languages[selected])
   } finally { audio.fill(0) }
   currentCoroutineContext().ensureActive()
   if (result.isBlank()) error = context.getString(R.string.voice_no_speech)
   else if (vm.appendDictation(chat, result)) vm.sheet = PocketSheet.None
  }
 }
 val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
  denied = !allowed
  if (allowed && waitingPermission && vm.sheet == PocketSheet.Dictate) start()
  waitingPermission = false
 }
 // Opening settings, returning from the background and rotation never start the mic.
 DisposableEffect(lifecycle) {
  val observer = LifecycleEventObserver { _, event ->
   if (event == Lifecycle.Event.ON_STOP) {
    waitingPermission = false
    quickStart = false
    if (stage == VoiceStage.Recording) {
     job?.cancel()
     stage = VoiceStage.Ready
     error = context.getString(R.string.voice_paused)
    }
   }
   if (event == Lifecycle.Event.ON_RESUME && context.canRecord()) denied = false
  }
  lifecycle.addObserver(observer)
  onDispose { lifecycle.removeObserver(observer) }
 }
 LaunchedEffect(engine) {
  installed = withContext(Dispatchers.IO) { engine.installed() }
  stage = VoiceStage.Ready
  val begin = quickStart
  quickStart = false
  if (begin && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
 }
 Sheet(vm, stringResource(R.string.voice_title), close) {
  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=6.dp),
   verticalArrangement=Arrangement.spacedBy(12.dp)) {
   Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
    Box(Modifier.size(46.dp).pane(Surface2,23), contentAlignment=Alignment.Center) {
     Glyph(R.drawable.ic_audio_lines, Sky, 24)
    }
    Column(Modifier.weight(1f)) {
     Text(stringResource(R.string.voice_local), color=Ink, fontWeight=Medium, fontSize=17.sp)
     if (installed) Text(stringResource(R.string.voice_installed), color=Mint, fontSize=13.sp)
    }
   }
   when (stage) {
    VoiceStage.Ready -> {
     Text(stringResource(R.string.voice_description), color=Muted, fontSize=14.sp, lineHeight=20.sp)
     Text(stringResource(R.string.voice_language), color=Ink, fontSize=14.sp, fontWeight=Medium)
     ChoiceBar(names, selected, chooseLanguage)
     error?.let { Text(it, Modifier.semantics{liveRegion=LiveRegionMode.Polite}, color=Alarm, fontSize=14.sp) }
     if (denied) {
      Text(stringResource(R.string.voice_permission), color=Alarm)
      TextButton({
       context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+context.packageName)))
      }) { Text(stringResource(R.string.voice_settings), color=Sky) }
     }
     if (!installed) {
      Primary(stringResource(R.string.voice_size, TinyAsr.downloadMb), icon=R.drawable.ic_download) {
       progress = 0
       operate(VoiceStage.Downloading) { engine.install { progress = it } }
      }
     } else if (inChat) {
      Primary(stringResource(R.string.voice_start), icon=R.drawable.ic_mic) {
       if (context.canRecord()) start() else {
        waitingPermission = true
        permission.launch(Manifest.permission.RECORD_AUDIO)
       }
      }
     }
     if (inChat) Item(R.drawable.ic_mic, stringResource(R.string.voice_system),
      stringResource(R.string.voice_system_hint), arrow=false, action=systemVoice)
     else if (installed) Item(R.drawable.ic_trash_2, stringResource(R.string.voice_delete), tint=Alarm, arrow=false) { confirmRemove=true }
    }
    VoiceStage.Recording -> {
     Text(stringResource(R.string.voice_recording, timer(meter.seconds), timer(VoiceSeconds)), color=Ink)
     LinearProgressIndicator(progress={meter.level}, modifier=Modifier.fillMaxWidth().height(8.dp), color=Sky, trackColor=Surface2)
     Primary(stringResource(R.string.voice_finish), icon=R.drawable.ic_check) { recorder?.finish() }
     // Decoding starts only after the user finishes recording.
     ChoiceBar(names, selected, chooseLanguage)
     TextButton(close, Modifier.fillMaxWidth()) { Text(stringResource(R.string.voice_stop), color=Alarm) }
    }
    VoiceStage.Downloading -> {
     Text(stringResource(R.string.voice_downloading, progress), color=Ink)
     LinearProgressIndicator(progress={progress/100f}, modifier=Modifier.fillMaxWidth(), color=Sky, trackColor=Surface2)
     TextButton(close) { Text(stringResource(R.string.voice_cancel), color=Sky) }
    }
    else -> {
     LinearProgressIndicator(Modifier.fillMaxWidth(), color=Sky, trackColor=Surface2)
     if (stage == VoiceStage.Decoding) Text(stringResource(R.string.voice_processing), color=Ink)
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
