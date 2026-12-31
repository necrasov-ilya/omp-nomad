package dev.nksv.omp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ln

internal const val VoiceSeconds = 90

internal data class VoiceMeter(val seconds: Int = 0, val level: Float = 0f)

internal const val MeterPeriodMs=50

// Display envelope only. Map quiet speech to usable screen height, keep the noise
// floor flat and give the last syllable a short release. Never scale the PCM.
internal class SpeechEnvelope{
 private var level=0f
 fun sample(peak:Int):Float{
  val signal=(peak.coerceIn(0,32768)-80).coerceAtLeast(0)
  val target=(ln(1f+signal/180f)/ln(1f+14000f/180f)).coerceAtMost(1f)
  level=if(target>=level)target else maxOf(target,level*.60f-.018f)
  return level
 }
}

// Meter time follows complete PCM windows, not the wall clock or the sizes
// returned by READ_NON_BLOCKING. An isolated click must not light up a whole bar.
internal class SpeechMeter{
 private val envelope=SpeechEnvelope()
 private var measured=0
 fun read(samples:ShortArray,used:Int,onLevel:(VoiceMeter)->Unit){
  val window=TinyAsr.sampleRate*MeterPeriodMs/1000
  val block=TinyAsr.sampleRate/200 // 5 ms
  while(used-measured>=window){
   val end=measured+window
   var peak=0
   var sustained=0
   while(measured<end){
    var local=0
    repeat(block){local=maxOf(local,abs(samples[measured++].toInt()))}
    sustained=maxOf(sustained,minOf(local,peak))
    peak=maxOf(peak,local)
   }
   onLevel(VoiceMeter(end/TinyAsr.sampleRate,envelope.sample(sustained)))
  }
 }
}

// Never send audio to the agent or create a temporary recording on disk.
internal class VoiceRecorder(private val context: Context) : AudioInput {
 private val finished = AtomicBoolean()
 override fun finish() { finished.set(true) }

 override suspend fun record(feed: SpeechFeed, onLevel: (VoiceMeter) -> Unit): Int = withContext(Dispatchers.IO) {
  if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
   throw SecurityException()
  val rate = TinyAsr.sampleRate
  val channel = AudioFormat.CHANNEL_IN_MONO
  val encoding = AudioFormat.ENCODING_PCM_16BIT
  val minimum = AudioRecord.getMinBufferSize(rate, channel, encoding)
  check(minimum > 0)
  val samples = feed.samples
  val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, channel, encoding,
   maxOf(minimum, rate / 4 * Short.SIZE_BYTES))
  try {
   check(mic.state == AudioRecord.STATE_INITIALIZED)
   ensureActive()
   if (finished.get()) return@withContext 0
   mic.startRecording()
   check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
   var used = 0
   val start = SystemClock.elapsedRealtime()
   var lastRead = start
   val meter=SpeechMeter()
   while (!finished.get() && used < samples.size) {
    ensureActive()
    val now = SystemClock.elapsedRealtime()
    if (now - start >= VoiceSeconds * 1000L) break
    // A non-blocking read keeps Back and lifecycle cancellation responsive even on a silent input.
    val count = mic.read(samples, used, minOf(rate / 20, samples.size - used), AudioRecord.READ_NON_BLOCKING)
    check(count >= 0)
    if (count == 0) {
     check(now - lastRead < 2000)
     delay(15)
     continue
    }
    lastRead = now
    used += count
    feed.available(used)
    meter.read(samples,used,onLevel)
   }
   used
  } finally {
   try {
    if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop()
   } finally {
    mic.release()
   }
  }
 }
}
