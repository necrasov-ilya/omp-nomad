package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpeechTideTest{
 @Test fun softSyllablesDriveTheLightWithoutChangingTheMicrophoneHistory(){
  val wave=VoiceWave()
  val speech=SpeechMotion()
  check(speechLight(0f)==0f&&speechLight(1f)==1f)
  check((0 until 100).all{speechLight(it/100f)<speechLight((it+1)/100f)})
  wave.append(.1f)
  speech.step(.05f,wave,AmbientActivity.Recording)
  check(speech.level in 0.22f..0.28f&&wave.level(1f)==.1f)
  wave.append(0f)
  speech.step(.05f,wave,AmbientActivity.Recording)
  check(speech.level in 0.12f..0.2f)
  repeat(10){speech.step(.05f,wave,AmbientActivity.Recording)}
  check(speech.level<.01f)
 }

 @Test fun syllableTravelsOutwardsAndSettlesInSilence(){
  val wave=VoiceWave()
  val speech=SpeechMotion()
  fun sample(level:Float){
   wave.append(level)
   repeat(3){speech.step(1f/60f,wave,AmbientActivity.Recording)}
  }
  repeat(130){sample(0f)} // cross the ring buffer boundary
  repeat(3){sample(1f)}
  val near=speech.crest(.44f)
  val far=speech.crest(.98f)
  check(near>far)
  repeat(6){sample(0f)}
  check(speech.crest(.98f)>speech.crest(.44f))
  repeat(10){sample(0f)}
  check((0..100).all{speech.crest(it*.01f)<.14f})
  repeat(15){speech.step(.016f,null,AmbientActivity.Idle)}
  check(speech.opacity==0f)
  speech.step(.016f,VoiceWave(),AmbientActivity.Recording)
  check(speech.level==0f)
 }

 @Test fun finishingFreezesTheLastContourAndRestartDropsTheOldVoice(){
  val wave=VoiceWave()
  val speech=SpeechMotion()
  repeat(10){
   wave.append(.9f)
   speech.step(.05f,wave,AmbientActivity.Recording)
  }
  repeat(6){speech.step(.05f,wave,AmbientActivity.Decoding)}
  val shape=List(40){speech.crest(it/40f)}
  speech.step(.05f,null,AmbientActivity.Idle)
  check(speech.opacity in 0.7f..0.8f&&shape==List(40){speech.crest(it/40f)})
  speech.step(.05f,VoiceWave(),AmbientActivity.Recording)
  check((0..40).all{speech.crest(it/40f)<.1f})
 }

 @Test fun reducedMotionChangesBrightnessWithoutMovingTheCrest(){
  val wave=VoiceWave()
  val motion=SpeechMotion()
  motion.still(wave,AmbientActivity.Recording)
  val initial=List(100){motion.crest(it*.01f)}
  val opacity=motion.opacity
  wave.append(.9f)
  motion.still(wave,AmbientActivity.Recording)
  check(motion.opacity>opacity&&initial==List(100){motion.crest(it*.01f)})
  motion.still(wave,AmbientActivity.Idle)
  check(motion.opacity==0f)
 }

 @Test fun speechLightsUpHigherRowsOfTheSameGridAndLeavesTheTranscriptClear(){
  val w=740
  val h=188
  val tide=PixelTide(Size(w.toFloat(),h.toFloat()),2f,h.toFloat(),Color.Magenta,Color.Cyan,true,false,true)
  val wave=VoiceWave()
  val speech=SpeechMotion()
  fun render(volume:Float):Bitmap{
   repeat(20){
    wave.append(volume)
    speech.step(.05f,wave,AmbientActivity.Recording)
   }
   return Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also{tide.draw(Canvas(it),.5f,.3f,.6f,speech)}
  }
  val quiet=render(0f)
  val loud=render(1f)
  fun Bitmap.brightPixelsAbove(limit:Int)=(0 until limit).sumOf{y->
   (0 until w).count{x->getPixel(x,y) ushr 24>170}
  }
  check(quiet.brightPixelsAbove(h-40)==0)
  check(loud.brightPixelsAbove(h-40)>w)
  check(loud.brightPixelsAbove(70)==0)
  // At 2x density every 8px cell has a square in its centre. Outside
  // those squares speech must never draw an extra line, ridge or glow.
  val dx=w/93f
  val dy=h/24f
  var risen=0
  for(y in 0 until h)for(x in 0 until w){
   val before=quiet.getPixel(x,y)
   val after=loud.getPixel(x,y)
   if(before==after)continue
   val cx=kotlin.math.abs((x+.5f)%dx-dx*.5f)
   val cy=kotlin.math.abs((h-y-.5f)%dy-dy*.5f)
   check(cx<2.8f&&cy<2.8f){"Voice pixel outside grid at $x,$y"}
   if(y<h-40&&after ushr 24>before ushr 24)risen++
  }
  check(risen>w)
  quiet.recycle()
  loud.recycle()
 }
}
