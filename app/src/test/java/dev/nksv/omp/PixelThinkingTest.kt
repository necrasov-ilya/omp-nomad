package dev.nksv.omp

import org.junit.Test
import kotlin.math.abs

class PixelThinkingTest {
 private fun sample(time:Long,tools:Float=0f)=FloatArray(49).also{ThinkingPixels.sample(time,tools,it)}

 @Test fun ringReachesTheRimThenOverlapsTheNextPulse(){
  val start=sample(0)
  check(start[24]==1f&&start[21]<.01f)
  val rim=sample(900)
  check(rim[21]>.65f&&rim[24]<.1f)
  val corners=sample(1200)
  check(corners[0]>.5f&&corners[24]>.7f&&corners[21]<.15f)
  check(start.contentEquals(sample(1330)))
  check(ThinkingPixels.sweep(0)==ThinkingPixels.sweep(2000))
  check(ThinkingPixels.sweep(500) in 0.4f..0.6f&&ThinkingPixels.sweep(1500)<-.43f)
 }

 @Test fun packetsAdvanceOneCellAtATimeAndFlashOnArrival(){
  val start=sample(0,1f)
  check(start[2]==1f&&start[9]<.5f)
  check(sample(439,1f)[9]<.5f&&sample(440,1f)[9]==1f)
  check(sample(660,1f)[2] in 0.5f..0.65f)
  val arrival=sample(1760,1f)
  check(arrival[24]==1f)
  for(i in listOf(17,23,25,31))check(arrival[i]>=.65f)
  check(sample(1940,1f)[24]==1f)
  check(start.contentEquals(sample(8*660L,1f)))
 }

 @Test fun swappingModesHasNoLastFrameJump(){
  for(time in 0L..5300L step 37){
   val ending=sample(time,.999f)
   val tools=sample(time,1f)
   val mix=sample(time,.5f)
   for(i in tools.indices){
    check(abs(ending[i]-tools[i])<.002f)
    check(mix[i] in 0f..1f)
   }
  }
 }
}
