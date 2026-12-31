package dev.nksv.omp

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import java.util.Locale

internal interface AudioInput {
 suspend fun record(feed:SpeechFeed,onLevel:(VoiceMeter)->Unit):Int
 fun finish()
}

internal enum class VoicePhase { Idle, Recording, Decoding }

// One owner and one child job per recording. Cancel also invalidates a native
// decode already in flight, so its result cannot modify a later draft.
internal class Dictation(private val vm:Pocket,private val scope:CoroutineScope,
 private val recorder:()->AudioInput,private val transcribe:suspend (SpeechFeed)->String){
 private val owner=vm.active.id
 private var job:Job?=null
 private var input:AudioInput?=null
 private var delivery:Delivery?=null
 private var target:LiveRun?=null
 var phase by mutableStateOf(VoicePhase.Idle);private set
 val active get()=phase!=VoicePhase.Idle
 var seconds by mutableIntStateOf(0);private set
 var wave by mutableStateOf(VoiceWave());private set
 var partial by mutableStateOf("");private set
 var thinking by mutableStateOf(false);private set

 fun start(){
  if(active||owner!=vm.active.id||vm.sheet!=PocketSheet.None)return
  val mic=recorder()
  input=mic
  delivery=null
  target=null
  seconds=0
  wave=VoiceWave()
  phase=VoicePhase.Recording
  job=scope.launch(start=CoroutineStart.LAZY){
   val session=coroutineContext.job
   val pause=SpeechPause()
   val feed=SpeechFeed{text->
    launch(Dispatchers.Main.immediate){
     if(job===session&&phase==VoicePhase.Recording&&owner==vm.active.id)partial=text
    }
   }
   try{
    val phrase=coroutineScope{
     val result=async{transcribe(feed)}
     val used=mic.record(feed){value->
      launch(Dispatchers.Main.immediate){
       if(job===session&&phase==VoicePhase.Recording){
        seconds=value.seconds
        wave.append(value.level)
        thinking=pause.update(value.level,feed.processed)
       }
      }
     }
     ensureActive()
     phase=VoicePhase.Decoding
     thinking=false
     feed.finish(used)
     if(used==0){result.cancel();""}else result.await()
    }
    ensureActive()
    if(owner!=vm.active.id||job!==session)return@launch
    if(phrase.isBlank())vm.toast(vm.ctx.getString(R.string.voice_no_speech))
    else if(vm.appendDictation(owner,phrase)){
     delivery?.let{mode->if(vm.sheet==PocketSheet.None)vm.sendTo(target,mode)}
    }
   }catch(e:CancellationException){throw e}
   catch(e:Exception){
    if(isActive&&job===session&&owner==vm.active.id)vm.toast(when{
     e is TinyAsrError->vm.ctx.getString(e.messageId,e.status)
     phase==VoicePhase.Recording->vm.ctx.getString(R.string.voice_unavailable)
     else->vm.ctx.getString(R.string.voice_failed)
    })
   }finally{
    // Both AudioRecord and the JNI reader have stopped before we erase PCM.
    feed.clear()
    if(job===session)reset()
   }
  }
  job?.start()
 }
 fun finish(mode:Delivery?=null){
  if(phase!=VoicePhase.Recording)return
  delivery=mode
  target=vm.activeRun
  phase=VoicePhase.Decoding
  thinking=false
  input?.finish()
 }
 fun cancel(){
  // Main.immediate can run finally synchronously during cancel(). Detach first,
  // then stop this exact microphone even if a new recording has already begun.
  val mic=input
  val oldJob=job
  reset()
  oldJob?.cancel()
  mic?.finish()
 }
 private fun reset(){
  input=null;job=null;delivery=null;target=null
  partial="";thinking=false
  phase=VoicePhase.Idle
 }
}

internal val LocalHistoryOpen=compositionLocalOf{false}

@Composable internal fun rememberDictation(vm:Pocket,setup:()->Unit):Pair<Dictation,()->Unit>{
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 val scope=rememberCoroutineScope()
 val engine=remember{TinyAsr(vm.ctx)}
 val voice=remember(vm.active.id){
  Dictation(vm,scope,{VoiceRecorder(vm.ctx)}){audio->
   val languages=TinyAsr.languages
   val language=vm.prefs.getString(LanguageKey,Locale.getDefault().language)
   engine.transcribe(audio,language?.takeIf{it in languages}?:languages.first())
  }
 }
 val pulse=rememberPulse()
 LaunchedEffect(voice,voice.phase){
  if(voice.phase==VoicePhase.Recording)pulse(Pulse.Record)
 }
 var waiting by remember(voice){mutableStateOf(false)}
 val available by rememberUpdatedState(!LocalHistoryOpen.current&&vm.sheet==PocketSheet.None&&
  (vm.tab==Tabs.Chat||vm.composingInProject)&&vm.panel==PocketPanel.None&&!vm.filtering)
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(waiting&&available&&lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)){
   if(granted)voice.start() else setup()
  }
  waiting=false
 }
 DisposableEffect(voice,lifecycle){
  val observer=LifecycleEventObserver{_,event->
   if(event==Lifecycle.Event.ON_STOP){
    waiting=false
    voice.cancel()
   }
  }
  lifecycle.addObserver(observer)
  onDispose{lifecycle.removeObserver(observer);waiting=false;voice.cancel()}
 }
 LaunchedEffect(available,voice){
  if(!available){waiting=false;voice.cancel()}
 }
 val begin:()->Unit={
  if(available&&!waiting&&!voice.active){
   waiting=true
   scope.launch{
    val installed=withContext(Dispatchers.IO){engine.installed()}
    if(waiting&&available&&lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)){
     when{
      !installed->{waiting=false;setup()}
      vm.ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED->{
       waiting=false
       voice.start()
      }
      else->permission.launch(Manifest.permission.RECORD_AUDIO)
     }
    }else waiting=false
   }
  }
 }
 return voice to begin
}

@Composable internal fun VoicePreview(voice:Dictation,draft:String){
 val text=voice.partial
 val listen=if(voice.phase==VoicePhase.Decoding)stringResource(R.string.voice_processing)
  else if(voice.thinking)"Распознаю…" else "Слушаю…"
 val motion=LocalLook.current.motion==Motion.FULL
 val scroll=rememberScrollState(Int.MAX_VALUE)
 val anim=remember{Animatable(1f)}
 var previous by remember{mutableStateOf("")}
 val start=remember(text){previous.commonPrefixWith(text).length}
 LaunchedEffect(text,motion){
  previous=text
  if(motion&&text.isNotEmpty()){
   anim.snapTo(0f)
   anim.animateTo(1f,tween(150))
  }else anim.snapTo(1f)
 }
 LaunchedEffect(scroll.maxValue){
  if(scroll.maxValue==Int.MAX_VALUE)return@LaunchedEffect
  if(motion)scroll.animateScrollTo(scroll.maxValue,tween(145)) else scroll.scrollTo(scroll.maxValue)
 }
 val ink=Ink
 val muted=Muted
 val copy=buildAnnotatedString{
  if(draft.isNotEmpty())withStyle(SpanStyle(color=muted)){append(draft);if(!draft.last().isWhitespace())append(" ")}
  if(text.isEmpty())withStyle(SpanStyle(color=muted)){append(listen)}
  else{
   append(text.substring(0,start))
   withStyle(SpanStyle(color=lerp(muted,ink,anim.value))){append(text.substring(start))}
  }
 }
 Text(copy,Modifier.fillMaxWidth().verticalScroll(scroll),color=ink,fontSize=15.sp,lineHeight=21.sp)
}

@Composable internal fun VoiceBar(voice:Dictation,run:LiveRun?,vm:Pocket){
 val decoding=voice.phase==VoicePhase.Decoding
 val seconds=voice.seconds
 val duration="%d:%02d".format(Locale.ROOT,seconds/60,seconds%60)
 val label=stringResource(R.string.voice_recording,duration,"1:30")
 val motion=LocalLook.current.motion==Motion.FULL
 val split=remember{Animatable(if(motion)0f else 1f)}
 LaunchedEffect(motion){if(motion)split.animateTo(1f,tween(200))else split.snapTo(1f)}
 val button=Ink.copy(.095f).compositeOver(Surface2)
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
  Row(Modifier.weight(1f).padding(start=12.dp).clearAndSetSemantics{
   contentDescription=if(decoding)"Распознаю на телефоне" else label
  },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
   Dot(if(decoding||voice.thinking)Sky else Alarm,7)
   Text(duration,fontSize=13.sp,lineHeight=17.sp,fontWeight=Medium,color=if(seconds>=VoiceSeconds-10)Alarm else Ink)
   if(voice.partial.isNotEmpty()){
    androidx.compose.animation.Crossfade(if(decoding||voice.thinking)"Распознаю…" else "Слушаю…",
     animationSpec=if(motion)tween(150) else snap(),label="voice status"){
     Text(it,color=Muted,fontSize=12.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }
  }
  if(!decoding){
   Box(Modifier.graphicsLayer{translationX=(1f-split.value)*48.dp.toPx();alpha=split.value}){
    InputButton(R.drawable.ic_check,stringResource(R.string.voice_finish),18,button,Ink,Pulse.Stop){voice.finish()}
   }
  }
  InputButton(R.drawable.ic_x,stringResource(R.string.voice_stop),17,button,Ink,Pulse.Cancel,voice::cancel)
  if(decoding)Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
   CircularProgressIndicator(Modifier.size(17.dp),strokeWidth=2.dp,color=Sky)
  }else SendButton(run,vm){voice.finish(it)}
 }
}

// A fixed-size history and an absolute cursor let the animation continue from
// its last drawn position when the next sample arrives, even after a buffer wrap.
internal class VoiceWave {
 private val levels=FloatArray(128)
 var count by mutableIntStateOf(0);private set
 fun append(level:Float){
  levels[count%levels.size]=level.coerceIn(0f,1f)
  count++
 }
 private fun at(index:Int):Float{
  if(index<0||index>=count||index<count-levels.size)return 0f
  return levels[index%levels.size]
 }
 fun level(position:Float):Float{
  if(position<=0f)return 0f
  val past=position.toInt()
  val last=at(past-1)
  return last+(at(past)-last)*(position-past)
 }
}
