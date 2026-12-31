package dev.nksv.omp

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.*

// The equalizer reads the same history unmodified. Keep these envelopes separate
// from the microphone and the end-of-phrase detector.
internal class SpeechMotion{
 private var wave:VoiceWave?=null
 private var cursor=0f
 private var turn=0f
 private var processing=0f
 var level=0f;private set
 var opacity=0f;private set

 // Reduced motion keeps the silhouette fixed and only follows loudness.
 fun still(samples:VoiceWave?,activity:AmbientActivity){
  val active=samples!=null&&(activity==AmbientActivity.Recording||activity==AmbientActivity.Decoding)
  level=if(active)samples.level(samples.count.toFloat()) else 0f
  opacity=if(active).48f+.52f*level else 0f
 }

 fun step(seconds:Float,samples:VoiceWave?,activity:AmbientActivity){
  val speaking=activity==AmbientActivity.Recording
  val processingNow=activity==AmbientActivity.Decoding
  val source=if(speaking||processingNow)samples else null
  val dt=seconds.coerceIn(0f,.1f)
  if(source==null){
   // Fade the last contour in place. Dropping the history on the first frame
   // of a cancellation would snap it to the reduced-motion silhouette.
   opacity=max(0f,opacity-dt*5f)
   if(opacity==0f)wave=null
   return
  }
  if(source!==wave){
   wave=source
   cursor=0f
   level=0f
   processing=0f
  }
  val end=source.count.toFloat()
  // Smooth a 50 ms meter step, but never play back a backlog on resume.
  cursor=max(cursor,end-2f)
  cursor+=(end-cursor)*(1f-exp(-dt*23f))
  val value=if(speaking)source.level(end) else 0f
  level+=(value-level)*(1f-exp(-dt*if(value>level)28f else 10f))
  processing+=((if(processingNow)1f else 0f)-processing)*(1f-exp(-dt*9f))
  opacity=min(1f,opacity+dt*7f)
  turn=(turn+dt*(.48f+level*.95f+processing*.42f))%1f
 }

 // A syllable reaches the middle first. The unequal travel times and the
 // counter-moving undertone keep the two shoulders from mirroring each other.
 fun crest(x:Float,echo:Boolean=false):Float{
  val v=wave?:return .12f+.27f*(.5f+.5f*sin(10f*x-.85f))
  val d=x-.44f
  val age=sqrt(d*d+.0025f)*(if(d<0)13f else 11f)
  val at=cursor-age+.5f-(if(echo)1.8f else 0f)
  val history=.5f*v.level(at)+.25f*(v.level(at-1)+v.level(min(at+1f,v.count.toFloat())))
  val voice=.77f*history+.23f*level
  val t=turn*2f*PI.toFloat()-(if(echo).6f else 0f)
  val swell=.58f+.30f*sin(x*11f+t)+.12f*sin(x*19f-2*t)
  val height=(.09f+.91f*voice)*swell
  val scan=.05f+.27f*(.5f+.5f*cos(6.28f*x-t)).pow(3)
  return height+(scan-height)*processing
 }
}

// One reusable path and eight batches of square lights, independent of screen
// resolution. All coordinates are local to the bottom edge of the current pane.
internal class SpeechTide(
 private val w:Float,private val h:Float,density:Float,inset:Float,
 private val inside:Boolean,private val dark:Boolean
){
 private val columns=ceil(min(w/(3.1f*density),158f)).toInt().coerceAtLeast(1)
 private val pitch=w/columns
 private val span=if(inside)min(h*.51f,48f*density) else min(h*.46f,72f*density)
 private val base=when{
  inside->5f*density
  inset>=36f*density->inset+4f*density // above the system navigation buttons
  else->inset*.55f+4f*density
 }
 private val ridge=Path()
 private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeCap=Paint.Cap.SQUARE;strokeJoin=Paint.Join.ROUND}
 private val dots=Array(8){FloatArray(columns*24)}
 private val count=IntArray(dots.size)

 fun draw(canvas:Canvas,shader:Shader,motion:SpeechMotion,alpha:Float){
  count.fill(0)
  ridge.rewind()
  val opacity=alpha*motion.opacity*(if(inside)1f else .61f)
  // The dock is a slightly wider reflection of the wave behind the meter.
  for(i in 0 until columns){
   val u=(i+.5f)/columns
   val x=w*u
   val value=motion.crest(if(inside)u else u*.92f+.04f,echo=!inside)
   val y=h-base-span*value
   if(i==0)ridge.moveTo(x,y) else ridge.lineTo(x,y)
   val row=(h-y)/pitch-.5f
   val middle=row.roundToInt()
   for(j in max(0,middle-6)..middle+4){
    val distance=row-j
    val fuzz=((i*173+j*79+i*j*37) and 255)/255f
    val falloff=if(distance>0f).20f else .33f
    val intensity=1f-abs(distance)*falloff-(if(abs(distance)<1f)0f else .32f*fuzz)
    if(intensity<=0f)continue
    // Keep the pale meter bars distinct where the brightest pixels pass.
    val underMeter=inside&&u>.13f&&u<.74f&&abs((j+.5f)*pitch-h*.28f)<h*.13f
    val bin=(intensity*(if(underMeter)5.5f else 7f)).roundToInt()
    val ix=count[bin]
    dots[bin][ix]=x
    dots[bin][ix+1]=h-(j+.5f)*pitch
    count[bin]=ix+2
   }
  }
  pen.shader=shader
  pen.isAntiAlias=true
  pen.style=Paint.Style.STROKE
  val strength=opacity*(.62f+.38f*motion.level)
  for(i in 1..2){
   pen.alpha=((8+22*i)*strength).roundToInt()
   pen.strokeWidth=pitch*(if(i==1)6f else 2.6f)
   canvas.drawPath(ridge,pen)
  }
  pen.isAntiAlias=false
  pen.style=Paint.Style.FILL
  for(i in dots.indices){
   if(count[i]==0)continue
   val weight=i/7f
   pen.strokeWidth=pitch*(.33f+.36f*weight)
   pen.alpha=((20+235*weight)*opacity).roundToInt()
   canvas.drawPoints(dots[i],0,count[i],pen)
  }
  if(dark&&count[7]>0){
   pen.shader=null
   pen.color=Color.WHITE
   pen.alpha=(182*strength).roundToInt()
   pen.strokeWidth=pitch*.42f
   canvas.drawPoints(dots[7],0,count[7],pen)
  }
 }
}
