package dev.nksv.omp

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.math.*

internal interface AudioInput {
 suspend fun record(onLevel:(VoiceMeter)->Unit):ShortArray
 fun finish()
}

internal enum class VoicePhase { Idle, Recording, Decoding }

// One owner and one child job per recording. Cancel also invalidates a native
// decode already in flight, so its result cannot modify a later draft.
internal class Dictation(private val vm:Pocket,private val scope:CoroutineScope,
 private val recorder:()->AudioInput,private val transcribe:suspend (ShortArray)->String){
 private val owner=vm.active.id
 private var job:Job?=null
 private var input:AudioInput?=null
 private var delivery:Delivery?=null
 private var target:LiveRun?=null
 var phase by mutableStateOf(VoicePhase.Idle);private set
 val active get()=phase!=VoicePhase.Idle
 var seconds by mutableIntStateOf(0);private set
 var wave by mutableStateOf(VoiceWave());private set

 fun start(){
  if(active||owner!=vm.active.id||vm.sheet!=PocketSheet.None)return
  val mic=recorder()
  input=mic
  delivery=null
  target=null
  seconds=0
  wave=VoiceWave()
  phase=VoicePhase.Recording
  job=scope.launch{
   try{
    val samples=mic.record{value->
     launch(Dispatchers.Main.immediate){
      if(input===mic&&phase==VoicePhase.Recording){
       seconds=value.seconds
       wave.append(value.level)
      }
     }
    }
    val phrase=try{
     ensureActive()
     phase=VoicePhase.Decoding
     if(samples.isEmpty())"" else transcribe(samples)
    }finally{samples.fill(0)}
    ensureActive()
    if(owner!=vm.active.id||input!==mic)return@launch
    if(phrase.isBlank())vm.toast(vm.ctx.getString(R.string.voice_no_speech))
    else if(vm.appendDictation(owner,phrase)){
     delivery?.let{mode->if(vm.sheet==PocketSheet.None)vm.sendTo(target,mode)}
    }
   }catch(e:CancellationException){throw e}
   catch(e:Exception){
    if(isActive)vm.toast(when{
     phase==VoicePhase.Recording->vm.ctx.getString(R.string.voice_unavailable)
     e is TinyAsrError->vm.ctx.getString(e.messageId,e.status)
     else->vm.ctx.getString(R.string.voice_failed)
    })
   }finally{
    if(input===mic)reset()
   }
  }
 }
 fun finish(mode:Delivery?=null){
  if(phase!=VoicePhase.Recording)return
  delivery=mode
  target=vm.activeRun
  phase=VoicePhase.Decoding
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
  phase=VoicePhase.Idle
 }
}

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
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(waiting&&lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)){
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
  onDispose{lifecycle.removeObserver(observer);voice.cancel()}
 }
 LaunchedEffect(vm.sheet,vm.tab,vm.panel){
  if(vm.sheet!=PocketSheet.None||(vm.tab!=Tabs.Chat&&!vm.composingInProject)||vm.panel!=PocketPanel.None)voice.cancel()
 }
 val begin:()->Unit={
  if(!waiting&&!voice.active){
   waiting=true
   scope.launch{
    val installed=withContext(Dispatchers.IO){engine.installed()}
    if(waiting&&lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)){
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

@Composable internal fun VoiceBar(voice:Dictation,run:LiveRun?,vm:Pocket){
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
  InputButton(R.drawable.ic_x,stringResource(R.string.voice_stop),17,Panel,Ink,Pulse.Cancel,voice::cancel)
  if(voice.phase==VoicePhase.Decoding){
   Text(stringResource(R.string.voice_processing),Modifier.weight(1f).padding(horizontal=8.dp)
    .semantics{liveRegion=LiveRegionMode.Polite},color=Muted,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp),strokeWidth=2.dp,color=Sky)
  }else{
   val seconds=voice.seconds
   val duration="%d:%02d".format(Locale.ROOT,seconds/60,seconds%60)
   val label=stringResource(R.string.voice_recording,duration,"1:30")
   Waveform(voice.wave,Modifier.weight(1f).padding(horizontal=5.dp).height(36.dp).semantics{contentDescription=label})
   if(seconds>=VoiceSeconds-10)Text(duration,fontSize=12.sp,color=Alarm)
   InputButton(R.drawable.ic_square,stringResource(R.string.voice_finish),13,Panel,Ink,Pulse.Stop){voice.finish()}
   SendButton(run,vm){voice.finish(it)}
  }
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

@Composable internal fun Waveform(wave:VoiceWave,modifier:Modifier){
 val ink=Ink
 val motion=LocalMotion.current
 val cursor=animateFloatAsState(wave.count.toFloat(),
  if(motion)spring(dampingRatio=1f,stiffness=1600f) else snap(),label="voice meter")
 Canvas(modifier){
  val pitch=6.dp.toPx()
  val count=max(1,(size.width/pitch).toInt())
  val width=2.7.dp.toPx()
  val origin=(size.width-(count-1)*pitch)/2
  val head=cursor.value
  for(i in 0 until count){
   val position=head-(count-1-i)
   val level=wave.level(position)
   val span=level*(size.height-width)*.5f
   val x=origin+i*pitch
   val color=ink.copy(alpha=.23f+.17f*position.coerceIn(0f,1f)+.52f*level)
   if(span<.3f)drawCircle(color,width/2,Offset(x,center.y))
   else drawLine(color,Offset(x,center.y-span),Offset(x,center.y+span),width,StrokeCap.Round)
  }
 }
}
