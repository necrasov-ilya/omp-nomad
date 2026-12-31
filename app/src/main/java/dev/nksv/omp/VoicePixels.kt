package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import kotlin.math.*

// Each transition starts at the last displayed position, including a new
// recording started while the old dots are still returning to the microphone.
internal class VoiceMotion {
 private val from=FloatArray(Columns)
 val flight=FloatArray(Columns)
 var open=false;private set
 private var turning=false
 private var elapsed=0f
 private var turnTime=0f
 private var startCenter=.5f
 private var startPack=0f
 private var startGrowth=0f
 var center=.5f;private set
 var pack=0f;private set
 var growth=0f;private set
 var volume=0f;private set
 var time=0f;private set
 val visible get()=open||elapsed<900f&&flight.any{it>0f}

 fun target(active:Boolean,thinking:Boolean){
  if(open!=active){
   if(active&&!visible){center=.5f;pack=0f;growth=0f;turning=false;volume=0f}
   flight.copyInto(from)
   startGrowth=growth
   elapsed=0f
   open=active
  }
  if(open&&turning!=thinking){
   turning=thinking;startCenter=center;startPack=pack;turnTime=0f
  }
 }

 fun advance(ms:Float,level:Float){
  elapsed+=ms;time+=ms
  if(open){
   val tau=if(level>volume)80f else 250f
   volume+=(level-volume)*(1f-exp(-ms/tau))
   growth=startGrowth+(1f-startGrowth)*ease((elapsed-700f)/400f)
   turnTime+=ms
   val p=ease((turnTime-if(turning)100f else 0f)/500f)
   pack=startPack+((if(turning)1f else 0f)-startPack)*p
   center=if(turning&&turnTime>600f){
    val t=(turnTime-600f)%1600f
    if(t<800f)1f-ease(t/500f) else ease((t-800f)/500f)
   }else startCenter+((if(turning)1f else .5f)-startCenter)*p
  }
  if(elapsed-ms<=900f){
   val p=if(open)(elapsed-200f)/500f else (elapsed-100f)/800f
   for(i in flight.indices){
    val front=ease((p-.57f*(1f-i.toFloat()/flight.lastIndex))/.43f)
    flight[i]=if(open)from[i]+(1f-from[i])*front else from[i]*(1f-front)
   }
  }
 }

 fun still(level:Float){
  volume=level;center=.5f;pack=0f;growth=1f
  elapsed=1100f;time=0f;turning=false
  flight.fill(if(open)1f else 0f)
 }
 companion object{
  const val Columns=107
  private fun ease(x:Float):Float{val p=x.coerceIn(0f,1f);return p*p*(3f-2f*p)}
 }
}

@Composable internal fun VoicePixels(voice:Dictation,hasSend:Boolean,modifier:Modifier){
 val active=voice.active
 val turning=voice.thinking||voice.phase==VoicePhase.Decoding
 val look=LocalLook.current
 val animate=look.motion==Motion.FULL
 val state=remember{VoiceMotion()}
 var clock by remember{mutableLongStateOf(0L)}
 var tail by remember{mutableStateOf(false)}
 val wave=voice.wave
 LaunchedEffect(active,turning,animate){
  state.target(active,turning)
  if(!animate||!state.visible){tail=false;return@LaunchedEffect}
  tail=true
  var last=withInfiniteAnimationFrameNanos{it}
  while(state.visible){
   val now=withInfiniteAnimationFrameNanos{it}
   state.advance(((now-last)/1_000_000f).coerceIn(0f,80f),wave.level(wave.count.toFloat()))
   clock=now;last=now
  }
  tail=false
 }
 if(!active&&!tail)return
 val tint=if(look.highContrast||look.accent==Accent.MONO)Sky else Color.Unspecified
 val tiles=remember(tint){VoiceTiles(tint)}
 Canvas(modifier.graphicsLayer()){
  if(animate){if(clock==0L)return@Canvas}
  else {state.target(active,false);state.still(wave.level(wave.count.toFloat()))}
  val end=if(hasSend)76.dp.toPx() else 28.dp.toPx()
  val target=drawContext.canvas.nativeCanvas
  val save=target.save()
  if(layoutDirection==androidx.compose.ui.unit.LayoutDirection.Rtl)target.scale(-1f,1f,size.width/2f,0f)
  tiles.draw(target,state,size.width,size.height,end,26.dp.toPx(),24.dp.toPx()*look.corners.factor,!animate)
  target.restoreToCount(save)
 }
}

// Prebaked, premultiplied square + coloured halo. No per-dot gradients,
// bitmap allocation or full-surface blur on the frame path.
private class VoiceTiles(tint:Color){
 private val hues=72
 private val lights=6
 private val tile=30
 private val atlas=Bitmap.createBitmap(hues*tile,lights*tile,Bitmap.Config.ARGB_8888)
 private val ink=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
 private val src=Rect()
 private val dst=RectF()
 private val color=IntArray(hues*lights)
 private val seed=kotlin.random.Random(3719).run{FloatArray(VoiceMotion.Columns*10){nextFloat()}}
 init{
  val image=AndroidCanvas(atlas)
  for(i in color.indices){
   val col=i%hues
   val row=i/hues
   val shade=if(tint.isSpecified)lerp(tint,Color.White,.45f*row/(lights-1))
    else Color.hsl(col*360f/hues,1f,.58f+.27f*row/(lights-1))
   val x=(col+.5f)*tile
   val y=(row+.5f)*tile
   color[i]=shade.toArgb()
   ink.shader=RadialGradient(x,y,14f,shade.copy(.43f).toArgb(),shade.copy(0f).toArgb(),Shader.TileMode.CLAMP)
   image.drawCircle(x,y,14f,ink)
   ink.shader=null
   ink.color=color[i]
   image.drawRect(x-3.6f,y-3.6f,x+3.6f,y+3.6f,ink)
  }
  atlas.prepareToDraw()
 }

 fun draw(canvas:AndroidCanvas,s:VoiceMotion,w:Float,h:Float,end:Float,buttonY:Float,corner:Float,still:Boolean){
  if(w<=0f||h<=0f)return
  val pitch=minOf(w/VoiceMotion.Columns,h/15f)
  val gap=w/VoiceMotion.Columns
  val t=s.time*.001f
  val center=s.center
  val amp=if(still)1f else .13f+.87f*sqrt(s.volume.coerceIn(0f,1f))
  val width=.175f-.06f*s.pack
  val peak=(.6f+6.6f*amp*s.growth)*(1f-s.pack)+s.pack*3.2f
  val alpha=if(still).30f+.70f*s.volume else 1f
  val flightX=w-end
  val flightY=h-buttonY
  val glow=pitch*1.25f
  for(i in s.flight.indices){
   val p=s.flight[i]
   if(p<=0f)continue
   val x=(i+.5f)*gap
   val u=x/w
   val d=(u-center)/width
   val bell=exp(-d*d*.5f)
   val hue=((u*550f+40f*t+265f)%360f*hues/360f).toInt()
   val rim=(corner-min(x,w-x)).coerceAtLeast(0f)
   val arc=corner-sqrt((corner*corner-rim*rim).coerceAtLeast(0f))
   val ripple=.43f*sin(i*.27f+t*4.8f)+.28f*sin(i*.17f-t*7f)
   val elevation=h-arc-pitch*.5f
   val span=peak*bell+ripple*bell
   val shade=alpha*p
   if(span>.42f){
    ink.color=color[hue]
    ink.alpha=(13*shade*bell).roundToInt()
    canvas.drawCircle(x,elevation-span*pitch*.35f,(span+2)*pitch*.72f,ink)
   }
   for(j in 0..8){
    val r=seed[i*10+j]
    val flicker=.5f+.5f*sin(14f*t+r*76f)
    val mask=(span-j+.72f-r*1.35f+.45f*flicker).coerceIn(0f,1f)
    val trail=if(j<2&&s.pack>.3f&&r>.58f) .47f*s.pack*flicker else 0f
    val lit=max(mask,trail)
    if(lit<=.02f)continue
    val shine=bell*(1f-abs(j-span*.36f)/3.2f).coerceAtLeast(0f)
    val light=(shine*(lights-1)).roundToInt()
    val col=(hue+hues-j/2)%hues
    val y=elevation-j*pitch
    val sail=p*(1f-p)*4f
    val cx=flightX+(x-flightX)*p
    val cy=flightY+(y-flightY)*p+sail*(2f+r*8f)*pitch
    if(sail>.02f){
     val direction=if(s.open)1f else -1f
     ink.color=color[light*hues+col]
     ink.alpha=(155f*sail*lit).roundToInt()
     ink.strokeWidth=pitch*.21f
     canvas.drawLine(cx,cy,cx+direction*sail*(3.4f+r*1.5f)*pitch,cy-sail*pitch,ink)
    }
    ink.alpha=(255f*lit*shade).roundToInt().coerceIn(0,255)
    src.set(col*tile,light*tile,(col+1)*tile,(light+1)*tile)
    dst.set(cx-glow,cy-glow,cx+glow,cy+glow)
    canvas.drawBitmap(atlas,src,dst,ink)
   }
  }
 }
}
