package dev.nksv.omp

import kotlin.math.*

// Soft gain for the light only. Silence stays dark, a quiet syllable at
// 10% reaches 28%, and peaks retain headroom. Once per meter sample.
internal fun speechLight(sample:Float):Float{
 val v=sample.coerceIn(0f,1f)
 return v*3.5f/(1f+2.5f*v)
}

// The equalizer reads the same history unmodified. Keep these envelopes separate
// from the microphone and the end-of-phrase detector.
internal class SpeechMotion{
 private var wave:VoiceWave?=null
 // One sample every 50 ms. This covers both shoulders, the delayed reflection,
 // the interpolation taps and two frames of cursor lag. Reading the observable
 // ring inside crest() would subscribe the drawing layer on every column.
 private val history=FloatArray(12)
 private var latest=0
 private var cursor=0f
 private var turn=0f
 private var processing=0f
 var level=0f;private set
 var opacity=0f;private set

 // Reduced motion keeps the silhouette fixed and only follows loudness.
 fun still(samples:VoiceWave?,activity:AmbientActivity){
  val active=samples!=null&&(activity==AmbientActivity.Recording||activity==AmbientActivity.Decoding)
  level=if(active)speechLight(samples.level(samples.count.toFloat())) else 0f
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
   latest=-1
   cursor=0f
   level=0f
   processing=0f
  }
  val count=source.count
  if(latest!=count){
   latest=count
   for(i in history.indices)history[i]=speechLight(source.level((count-i).toFloat()))
  }
  val end=count.toFloat()
  // Smooth a 50 ms meter step, but never play back a backlog on resume.
  cursor=max(cursor,end-2f)
  cursor+=(end-cursor)*(1f-exp(-dt*23f))
  val value=if(speaking)history[0] else 0f
  level+=(value-level)*(1f-exp(-dt*if(value>level)39f else 8f))
  processing+=((if(processingNow)1f else 0f)-processing)*(1f-exp(-dt*9f))
  opacity=min(1f,opacity+dt*7f)
  turn=(turn+dt*(.48f+level*.95f+processing*.42f))%1f
 }

 private fun sample(position:Float):Float{
  if(position<=0f)return 0f
  if(position>=latest)return history[0]
  val start=position.toInt()
  val offset=latest-start
  if(offset>=history.size)return 0f
  val a=history[offset]
  return a+(history[offset-1]-a)*(position-start)
 }

 // A syllable reaches the middle first. The unequal travel times and the
 // counter-moving undertone keep the two shoulders from mirroring each other.
 fun crest(x:Float,echo:Boolean=false):Float{
  if(wave==null)return .12f+.27f*(.5f+.5f*sin(10f*x-.85f))
  val d=x-.44f
  val age=sqrt(d*d+.0025f)*(if(d<0)13f else 11f)
  val at=cursor-age+.5f-(if(echo)1.8f else 0f)
  val envelope=.5f*sample(at)+.25f*(sample(at-1)+sample(at+1))
  val voice=.77f*envelope+.23f*level
  val t=turn*2f*PI.toFloat()-(if(echo).6f else 0f)
  val swell=.58f+.30f*sin(x*11f+t)+.12f*sin(x*19f-2*t)
  val height=(.09f+.91f*voice)*swell
  if(processing==0f)return height
  val peak=.5f+.5f*cos(6.28f*x-t)
  val scan=.05f+.27f*peak*peak*peak
  return height+(scan-height)*processing
 }
}
