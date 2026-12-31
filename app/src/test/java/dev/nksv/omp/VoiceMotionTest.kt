package dev.nksv.omp

import org.junit.Test
import kotlin.math.abs

class VoiceMotionTest{
 @Test fun flightIsClosestFirstAndInterruptible(){
  val wave=VoiceMotion()
  wave.target(true,false)
  wave.advance(200f,1f)
  check(wave.flight.all{it==0f})
  wave.advance(250f,.7f)
  check(wave.flight.first()==0f&&wave.flight.last()==1f)
  wave.advance(250f,.5f)
  check(wave.flight.all{it>.999f}&&wave.growth==0f)
  wave.advance(400f,.6f)
  check(wave.growth==1f)
  wave.target(false,false)
  wave.advance(100f,0f)
  check(wave.flight.all{it>.999f})
  wave.advance(400f,0f)
  check(wave.flight.last()==0f&&wave.flight.first()>.999f)
  val before=wave.flight.copyOf()
  wave.target(true,false)
  wave.advance(12f,.1f)
  check(before.contentEquals(wave.flight))
  wave.advance(1100f,.9f)
  check(wave.visible&&wave.flight.all{it>.999f})
  wave.target(false,false)
  wave.advance(900f,0f)
  check(!wave.visible)
 }
 @Test fun pauseRunsIntoTheCornerAndWaitsForThreeTenths(){
  val wave=VoiceMotion()
  wave.target(true,false)
  wave.advance(80f,1f)
  check(wave.volume in .63f.. .64f)
  wave.advance(250f,0f)
  check(wave.volume in .23f.. .24f)
  wave.target(true,true)
  wave.advance(100f,0f);check(wave.center==.5f)
  wave.advance(500f,0f);check(wave.center==1f&&wave.pack==1f)
  wave.advance(500f,0f);check(wave.center==0f)
  wave.advance(300f,0f);check(wave.center==0f)
  wave.advance(500f,0f);check(wave.center==1f)
  wave.target(true,false)
  wave.advance(500f,.9f)
  check(abs(wave.center-.5f)<.001f&&wave.pack==0f)
  wave.still(.3f)
  check(wave.time==0f&&wave.volume==.3f&&wave.growth==1f)
 }
}
