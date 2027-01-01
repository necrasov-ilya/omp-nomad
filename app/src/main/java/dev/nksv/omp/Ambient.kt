package dev.nksv.omp

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

// Only the visible section drives the light. Never observe streaming text or the draft.
internal enum class AmbientActivity { Idle, Working, Attention, Recording, Decoding }

internal fun Pocket.ambientActivity():AmbientActivity=when(tab){
 Tabs.Chat->when{
  pending!=null||collab.current?.pending!=null->AmbientActivity.Attention
  activeBusy||importing||forking->AmbientActivity.Working
  else->AmbientActivity.Idle
 }
 Tabs.Projects->if(projectPage?.let{importing||workspaceBusy(it)}==true)AmbientActivity.Working else AmbientActivity.Idle
 Tabs.Providers->if(oauth.busy)AmbientActivity.Working else AmbientActivity.Idle
 Tabs.Settings->if(engine.updates.busy)AmbientActivity.Working else AmbientActivity.Idle
}

// This binding lives only inside one scaffold. Voice can move between project and
// chat composers; disposal of an outgoing page must not detach the new recorder.
@Stable internal class AmbientBinding{
 var voice by mutableStateOf<Dictation?>(null)
 var pulse by mutableIntStateOf(0)
}
internal val LocalAmbient=staticCompositionLocalOf<AmbientBinding?>{null}

@Composable internal fun DockAmbient(vm:Pocket,modifier:Modifier,dock:Dp,bars:WindowInsets,
 focus:Float,tracking:Boolean,shown:Boolean=true){
 if(!LocalLook.current.ambientEnabled)return
 val binding=LocalAmbient.current!!
 val voice=binding.voice
 val work by remember(vm){derivedStateOf{vm.ambientActivity()}}
 val activity=voice?.light()?:work
 val event by remember(vm){derivedStateOf{
  when(vm.tab){
   Tabs.Chat->vm.active.id
   Tabs.Projects->vm.projectPage to vm.projects
   Tabs.Providers->vm.chosen to vm.accounts
   Tabs.Settings->listOf(vm.tactile,vm.showThinking,vm.showStats,vm.showSteps,vm.approval)
  }
 }}
 // The pulse follows changes in this section only. Its energy decays independently
 // of the content's recompositions, including long answers with frequent updates.
 // Changing tabs moves the light, but is not itself an event inside a tab.
 var lastTab by remember{mutableStateOf(vm.tab)}
 LaunchedEffect(vm.tab,event,activity,vm.sheet){
  if(vm.tab==lastTab&&vm.sheet==PocketSheet.None)binding.pulse++
  lastTab=vm.tab
 }
 val animated=shown&&!LocalHistoryOpen.current&&vm.sheet==PocketSheet.None
 LightField(modifier,dock+112.dp,focus,activity,tracking,
  voice,binding,animated,inside=false,bars=bars)
}

private fun Dictation.light()=when{
 phase==VoicePhase.Decoding||thinking->AmbientActivity.Decoding
 phase==VoicePhase.Recording->AmbientActivity.Recording
 else->null
}

@Composable internal fun VoiceAmbient(voice:Dictation,modifier:Modifier){
 val look=LocalLook.current
 if(!look.ambientEnabled)return
 val binding=LocalAmbient.current
 if(voice.active&&binding!=null)DisposableEffect(voice,binding){
  binding.voice=voice
  onDispose{if(binding.voice===voice)binding.voice=null}
 }
 val motion=look.motion==Motion.FULL
 if(!motion&&!voice.active)return
 Box(modifier,contentAlignment=Alignment.BottomCenter){
  @Composable fun field(){
   LightField(Modifier.fillMaxWidth(),94.dp,.5f,voice.light()?:AmbientActivity.Idle,
    false,voice,binding,true,inside=true)
  }
  if(motion)androidx.compose.animation.AnimatedVisibility(voice.active,enter=fadeIn(),exit=fadeOut()){field()} else field()
 }
}

// A preview uses exactly the same artwork and travel speed as the dock.
@Composable internal fun Ambient(modifier:Modifier,height:Dp){
 if(LocalLook.current.ambientEnabled)LightField(modifier,height,.5f,AmbientActivity.Idle,
  false,null,null,true,inside=false)
}

internal class LightMotion(initialFocus:Float){
 val speech=SpeechMotion()
 var focus=initialFocus;private set
 var phase=0f;private set
 var energy=0f;private set
 var flash=0f;private set
 private var lastPulse=-1

 fun step(seconds:Float,target:Float,activity:AmbientActivity,level:Float,tracking:Boolean,pulse:Int){
  val dt=seconds.coerceIn(0f,.1f)
  if(lastPulse!=pulse){
   if(lastPulse>=0)flash=1f
   lastPulse=pulse
  }
  flash*=exp(-dt*3.4f)
  val amount=when(activity){
   AmbientActivity.Recording->.12f+.88f*sqrt(speechLight(level))
   AmbientActivity.Decoding->.85f
   AmbientActivity.Attention->.68f
   AmbientActivity.Working->.48f
   AmbientActivity.Idle->0f
  }
  val drive=maxOf(amount,if(tracking).65f else 0f,flash)
  energy+=(drive-energy)*(1f-exp(-dt*(if(drive>energy)22f else 5.2f)))
  focus+=(target-focus)*(1f-exp(-dt*(if(tracking)32f else 13f)))
  phase=(phase+dt*(.105f+energy*.34f))%1f
 }
}

@Composable private fun LightField(modifier:Modifier,height:Dp,focus:Float,activity:AmbientActivity,
 tracking:Boolean,voice:Dictation?,binding:AmbientBinding?,visible:Boolean,inside:Boolean,bars:WindowInsets=WindowInsets(0)){
 val look=LocalLook.current
 val animate=look.motion==Motion.FULL
 val running=animate&&visible&&LocalWindowInfo.current.isWindowFocused
 val target=rememberUpdatedState(focus)
 val state=rememberUpdatedState(activity)
 val drag=rememberUpdatedState(tracking)
 val mic=rememberUpdatedState(voice)
 val light=remember(animate){LightMotion(focus)}
 var frame by remember{mutableLongStateOf(0L)}
 // A single invalidation of the isolated drawing layer per tick. No animated
 // layout, no frame-based recomposition, no work in background or reduced motion.
 if(running)LaunchedEffect(light,binding){
  var previous=withInfiniteAnimationFrameNanos{it}
  while(true){
   val active=state.value!=AmbientActivity.Idle||light.speech.opacity>0f||drag.value||light.flash>.03f||abs(light.focus-target.value)>.002f
   if(!active)delay(40)
   val now=withInfiniteAnimationFrameNanos{it}
   val elapsed=now-previous
   if(elapsed<15_000_000L)continue
   val wave=mic.value?.wave
   val level=if(wave==null)0f else wave.level(wave.count.toFloat())
   light.step(elapsed*1e-9f,target.value,state.value,level,drag.value,binding?.pulse?:0)
   light.speech.step(elapsed*1e-9f,wave,state.value)
   frame=now
   previous=now
  }
 }
 val accent=Sky
 val partner=Violet
 val dark=Ground.luminance()<.5f
 val mono=look.highContrast||look.accent==Accent.MONO
 // Changing a selection, scrubbing, or receiving PCM must not rebuild the texture.
 val layer=remember(height,accent,partner,dark,mono,inside,light){
  Modifier.graphicsLayer().drawWithCache{
   if(size.isEmpty())return@drawWithCache onDrawBehind{}
   val field=PixelTide(size,density,height.toPx(),accent,partner,dark,mono,inside)
   val rtl=layoutDirection==LayoutDirection.Rtl
   onDrawBehind{
    val moving=animate&&frame!=0L
    val position=if(moving)light.focus else target.value
    val center=if(inside).5f else if(rtl)1f-position else position
    if(!animate)light.speech.still(mic.value?.wave,state.value)
    field.draw(drawContext.canvas.nativeCanvas,center,light.phase,light.energy,light.speech)
   }
  }
 }
 Spacer(modifier.then(layer).windowInsetsPadding(bars).height(height))
}

// Fixed cells, including during dictation. Each cell has its own phase and
// sensitivity. All animation is a change of light, never a displaced vertex.
internal class PixelTide(
 size:Size,density:Float,private val body:Float,accent:Color,partner:Color,dark:Boolean,mono:Boolean,private val inside:Boolean
){
 private val w=size.width
 private val h=size.height
 private val pitch=maxOf(4f*density,w/124f,h/56f)
 private val columns=ceil(w/pitch).toInt().coerceAtLeast(1)
 private val rows=ceil(h/pitch).toInt().coerceAtLeast(1)
 private val cells=columns*rows
 private val dx=w/columns
 private val dy=h/rows
 private val pen=Paint(0).apply{strokeCap=Paint.Cap.SQUARE;strokeWidth=min(dx,dy)*.56f}
 private val shift=Matrix()
 private val opacity=(if(dark)1f else .77f)*(if(mono).64f else 1f)
 private val colors=if(mono)listOf(accent,accent) else run{
  val hue=FloatArray(3)
  AndroidColor.colorToHSV(accent.toArgb(),hue)
  fun tone(delta:Float)=Color.hsl((hue[0]+delta+360f)%360f,.98f,if(dark).655f else .44f)
  listOf(tone(12f),tone(-46f),tone(-95f),tone(-134f),partner,tone(48f),tone(12f))
 }
 private val shader=LinearGradient(0f,0f,w*.96f,-w*.16f,
  IntArray(colors.size){colors[it].toArgb()},null,Shader.TileMode.REPEAT)
 private val haze=ComposeShader(LinearGradient(0f,0f,0f,h,
  intArrayOf(0,0,AndroidColor.BLACK),floatArrayOf(0f,.38f,1f),Shader.TileMode.CLAMP),shader,PorterDuff.Mode.SRC_IN)
 private val span=if(inside)w else (min(w,372f*density)-44f*density).coerceAtLeast(0f)
 private val seed=FloatArray(cells)
 private val sine=FloatArray(cells)
 private val cosine=FloatArray(cells)
 private val attenuation=FloatArray(cells)
 private val levels=IntArray(cells)
 private val visibleRows=IntArray(columns)
 private val offsets=IntArray(25)
 private val xy=FloatArray(cells*2)
 private val inset=(h-body).coerceAtLeast(0f)
 init{
  val random=Random(741)
  for(i in 0 until cells){
   val u=(i/rows+.5f)/columns
   val v=(i%rows+.5f)/rows
   val phase=random.nextFloat()*2f*PI.toFloat()
   // Pre-scale the random base and both terms of sin(phase + time).
   seed[i]=.55f*random.nextFloat()+.225f
   sine[i]=.225f*sin(phase)
   cosine[i]=.225f*cos(phase)
   // Keep the system gesture handle and three-button controls readable.
   val cover=if(inset>=36f*density).76f else .52f*(1f-abs(u-.5f)*4f).coerceAtLeast(0f)
   attenuation[i]=if(inset==0f)1f else 1f-cover*(1f-abs(v*h-inset*.5f)/(inset*.5f)).coerceAtLeast(0f)
  }
 }

 private fun ease(x:Float):Float{
  val t=x.coerceIn(0f,1f)
  return t*t*(3f-2f*t)
 }

 fun draw(canvas:AndroidCanvas,position:Float,phase:Float,energy:Float,speech:SpeechMotion?=null){
  val t=phase*2f*PI.toFloat()
  val voice=speech?.opacity?:0f
  shift.setTranslate(phase*w*(.96f+.16f*.16f/.96f),sin(t)*h*.13f)
  shader.setLocalMatrix(shift)
  // Low, diffuse colour at the bottom. Speech only changes the dots below.
  pen.shader=haze
  pen.alpha=((if(inside)24f else 44f)*opacity).roundToInt()
  canvas.drawRect(0f,h*.38f,w,h,pen)
  val focus=.5f+(position-.5f)*span/w
  val twinkle=sin(t*2f)
  val glow=cos(t*2f)
  val light=if(inside).18f else .6f
  val mix=if(inside)voice else voice*.76f
  offsets.fill(0)
  for(col in 0 until columns){
   val u=(col+.5f)/columns
   val local=ease(1f-abs(u-focus)/(.34f+.12f*energy))
   val drift=.5f+.31f*sin(u*8.6f+t)+.19f*cos(u*13f-2f*t)
   val height=.44f+.34f*drift+.11f*local+.09f*energy
   val gain=light*(.63f+.24f*local+.17f*drift+.35f*energy)
   val breath=if(voice>0f&&speech!=null)speech.crest(u,echo=!inside) else 0f
   val reach=if(inside).10f+.50f*breath else (inset+body*(.14f+.53f*breath))/h
   val strength=if(inside).82f+.18f*breath else .65f+.22f*breath
   val n=if(voice>0f)rows else min(rows,ceil(height*rows).toInt())
   visibleRows[col]=n
   for(row in 0 until n){
    val i=col*rows+row
    val v=(row+.5f)/rows
    // Independent, continuous fades instead of a new random sample per frame.
    val grain=seed[i]+twinkle*cosine[i]+glow*sine[i]
    val ambient=gain*ease((height-v)*1.7f)*(.12f+.88f*grain)
    val speaking=if(voice==0f)0f else {
     val mask=ease(.5f+(reach-v)*5.5f+(grain-.5f)*1.6f)
     strength*mask*ease((grain-.08f)*1.18f)
    }
    val alpha=(ambient*(1f-mix)+speaking*mix)*attenuation[i]
    val bucket=(alpha*offsets.lastIndex).roundToInt().coerceIn(0,offsets.lastIndex)
    levels[i]=bucket
    offsets[bucket]+=2
   }
  }
  // Counting sort into one shared point buffer. A bounded number of draw calls,
  // no bitmap updates or per-pixel allocation on a frame.
  var end=0
  for(i in 1..offsets.lastIndex){end+=offsets[i];offsets[i]=end}
  for(col in 0 until columns){
   val x=(col+.5f)*dx
   for(row in 0 until visibleRows[col]){
    val i=col*rows+row
    val bucket=levels[i]
    if(bucket==0)continue
    val j=offsets[bucket]-2
    offsets[bucket]=j
    xy[j]=x
    xy[j+1]=h-(row+.5f)*dy
   }
  }
  pen.shader=shader
  for(i in offsets.lastIndex downTo 1){
   val start=offsets[i]
   if(end>start){
    pen.alpha=(255f*opacity*i/offsets.lastIndex).roundToInt()
    canvas.drawPoints(xy,start,end-start,pen)
    end=start
   }
  }
 }
}
