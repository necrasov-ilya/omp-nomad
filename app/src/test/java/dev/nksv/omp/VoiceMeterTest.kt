package dev.nksv.omp

import org.junit.Test

class VoiceMeterTest{
 @Test fun smallSyllablesRegisterAboveTheNoiseFloor(){
  val envelope=SpeechEnvelope()
  check(envelope.sample(0)==0f && envelope.sample(64)==0f)
  val quiet=envelope.sample(512)
  check(quiet in .24f.. .38f)
  check(envelope.sample(3000)>quiet)
  check(envelope.sample(32768)==1f)
  val tail=envelope.sample(0)
  check(tail in .4f.. .7f)
  repeat(8){envelope.sample(0)}
  check(envelope.sample(0)==0f)
 }
}
