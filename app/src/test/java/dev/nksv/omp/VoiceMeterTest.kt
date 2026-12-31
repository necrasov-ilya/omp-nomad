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

 @Test fun startupWaitsForAFullWindowAndRejectsAnIsolatedClickWithoutChangingAudio(){
  val window=TinyAsr.sampleRate*MeterPeriodMs/1000
  val samples=ShortArray(3*window)
  samples[0]=Short.MIN_VALUE
  samples.fill(512,window,window*2)
  samples[window+1]=Short.MAX_VALUE
  samples.fill(Short.MIN_VALUE,window*2,samples.size)
  val original=samples.copyOf()
  val levels=mutableListOf<VoiceMeter>()
  val meter=SpeechMeter()
  meter.read(samples,1,levels::add)
  meter.read(samples,window-1,levels::add)
  check(levels.isEmpty())
  meter.read(samples,window+7,levels::add)
  check(levels.single().level==0f)
  meter.read(samples,samples.size,levels::add)
  check(levels.size==3&&levels[1].level in .24f.. .38f&&levels[2].level==1f)
  check(samples.contentEquals(original))
 }

 @Test fun arbitraryReadSizesProduceTheSameTimelineAndDuration(){
  val samples=ShortArray(TinyAsr.sampleRate+137){((it*19)%1200-600).toShort()}
  val all=mutableListOf<VoiceMeter>()
  SpeechMeter().read(samples,samples.size,all::add)
  val chunks=mutableListOf<VoiceMeter>()
  val meter=SpeechMeter()
  for(end in 0..samples.size step 171)meter.read(samples,end,chunks::add)
  meter.read(samples,samples.size,chunks::add)
  check(chunks==all&&all.size==1000/MeterPeriodMs)
  check(all.dropLast(1).all{it.seconds==0}&&all.last().seconds==1)
 }

 @Test fun newPeaksDoNotMoveAPartiallyDrawnFrameEvenAcrossBufferWrap(){
  val wave=VoiceWave()
  check(wave.level(0f)==0f)
  wave.append(.5f)
  check(wave.level(.5f)==.25f)
  repeat(400){
   val frame=wave.count-.5f
   val previous=wave.level(frame)
   wave.append(if(it%2==0)1f else 0f)
   check(wave.level(frame)==previous)
   if(it>0)check(wave.level(frame+1f)==.5f)
  }
  check(wave.count==401&&wave.level(1f)==0f)
 }
}
