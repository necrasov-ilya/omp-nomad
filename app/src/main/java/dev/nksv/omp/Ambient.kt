package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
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
  pending!=null->AmbientActivity.Attention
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
 focus:Float,tracking:Boolean){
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
 LaunchedEffect(vm.tab,event,activity,vm.sheet){
  if(vm.sheet==PocketSheet.None)binding.pulse++
 }
 val animated=!LocalHistoryOpen.current&&vm.sheet==PocketSheet.None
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
   AmbientActivity.Recording->.12f+.88f*sqrt(level.coerceIn(0f,1f))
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

// The immutable mask contains the glow and a complete, ragged pixel grid.
// Two moving shaders sample it. No per-cell work, blur or bitmap uploads on frames.
internal class PixelTide(
 size:Size,private val density:Float,body:Float,accent:Color,partner:Color,private val dark:Boolean,mono:Boolean,private val inside:Boolean
){
 private val w=size.width
 private val h=size.height
 private val inset=(h-body).coerceAtLeast(0f)
 private var voice:SpeechTide?=null
 private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
 private val shift=Matrix()
 private val opacity=(if(dark)1f else .72f)*(if(mono).52f else 1f)
 private val colors=if(mono)listOf(accent,accent) else run{
  val hue=FloatArray(3)
  AndroidColor.colorToHSV(accent.toArgb(),hue)
  fun tone(delta:Float)=Color.hsl((hue[0]+delta+360f)%360f,.98f,if(dark).655f else .44f)
  listOf(tone(12f),tone(-46f),tone(-95f),tone(-134f),partner,tone(48f),tone(12f))
 }
 private val shader=LinearGradient(0f,0f,w*.96f,-w*.16f,
  IntArray(colors.size){colors[it].toArgb()},null,Shader.TileMode.REPEAT)
 private val spot=RadialGradient(0f,0f,1f,lerp(accent,Color.White,if(dark).34f else .05f).toArgb(),
  android.graphics.Color.TRANSPARENT,Shader.TileMode.CLAMP)
 private val spectrum:ComposeShader
 private val focus:ComposeShader
 private val span=if(inside)w else (min(w,372f*density)-44f*density).coerceAtLeast(0f)
 init{
  val pitch=maxOf(3.1f*density,w/158f,h/72f)
  val columns=ceil(w/pitch).toInt()
  val rows=ceil(h/pitch).toInt()
  val tile=4
  val width=columns*tile
  val pixels=IntArray(width*rows*tile)
  val random=Random(741)
  val threeButtons=inset>=36f*density
  for(col in 0 until columns){
   val u=(col+.5f)/columns
   val a=sin(u*8.6f)
   val b=cos(u*12.7f)
   val crest=.42f+.095f*a+.075f*b
   val foot=.12f+.076f*cos(u*9.4f)
   val reflection=if(threeButtons).64f else .46f*(1f-abs(u-.5f)*4f).coerceAtLeast(0f)
   for(row in 0 until rows){
    val v=(row+.5f)/rows
    val haze=(1f-abs(v-crest)/.48f).coerceAtLeast(0f)
    val core=(1f-abs(v-foot)/.32f).coerceAtLeast(0f)
    val fade=(1f-v).pow(1.48f)
    val safe=if(inset==0f)1f else 1f-reflection*(1f-abs(v*h-inset*.5f)/(inset*.5f)).coerceAtLeast(0f)
    val bodyLight=(.08f+.16f*haze+.20f*core)*fade*safe
    val cell=(.16f+.84f*random.nextFloat())*(.32f+.55f*haze+.33f*core)*fade*safe
    val start=col*tile+(rows-row-1)*tile*width
    val hazeAlpha=(255*bodyLight).roundToInt() shl 24
    val dotAlpha=(255*(bodyLight+cell*(1f-bodyLight))).roundToInt().coerceIn(0,255) shl 24
    for(i in 0 until tile){
     val base=start+i*width
     val mid=if(i==1||i==2)dotAlpha else hazeAlpha
     pixels[base]=hazeAlpha
     pixels[base+1]=mid
     pixels[base+2]=mid
     pixels[base+3]=hazeAlpha
    }
   }
  }
  val mask=Bitmap.createBitmap(pixels,width,rows*tile,Bitmap.Config.ARGB_8888)
  mask.prepareToDraw()
  val texture=BitmapShader(mask,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
  shift.setScale(w/mask.width,h/mask.height)
  texture.setLocalMatrix(shift)
  spectrum=ComposeShader(texture,shader,PorterDuff.Mode.SRC_IN)
  focus=ComposeShader(texture,spot,PorterDuff.Mode.SRC_IN)
 }

 fun draw(canvas:AndroidCanvas,position:Float,phase:Float,energy:Float,speech:SpeechMotion?=null){
  val bed=opacity*(1f-(speech?.opacity?:0f)*(if(inside).68f else .26f))
  val t=phase*2f*PI.toFloat()
  // One period of the gradient projected onto the horizontal axis.
  shift.setTranslate(phase*w*(.96f+.16f*.16f/.96f),sin(t)*h*.13f)
  shader.setLocalMatrix(shift)
  paint.shader=spectrum
  paint.alpha=((if(inside)98+146*energy else 178+77*energy)*bed).roundToInt()
  canvas.drawRect(0f,0f,w,h,paint)
  // The travelling crest takes over from the navigation spotlight.
  val spotAlpha=((if(inside)24+136*energy else 80+96*energy)*bed*(1f-(speech?.opacity?:0f))).roundToInt()
  if(spotAlpha>0){
   val x=w*.5f+(position-.5f)*span
   val drift=if(inside).28f else .04f
   val cx=x+w*drift*sin(t)
   val cy=h*(.84f-.23f*energy)
   val rx=w*(.27f+.15f*energy)
   val ry=h*(.65f+.43f*energy)
   shift.setScale(rx,ry)
   shift.postTranslate(cx,cy)
   spot.setLocalMatrix(shift)
   paint.shader=focus
   paint.alpha=spotAlpha
   canvas.drawRect(max(0f,cx-rx),max(0f,cy-ry),min(w,cx+rx),min(h,cy+ry),paint)
  }
  if(speech!=null&&speech.opacity>0f){
   val tide=voice?:SpeechTide(w,h,density,inset,inside,dark).also{voice=it}
   tide.draw(canvas,shader,speech,opacity)
  }
 }
}
