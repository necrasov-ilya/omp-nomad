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
import kotlin.math.sqrt

internal const val VoiceSeconds = 90

internal data class VoiceMeter(val seconds: Int = 0, val level: Float = 0f)

// Never send audio to the agent or create a temporary recording on disk.
internal class VoiceRecorder(private val context: Context) : AudioInput {
 private val finished = AtomicBoolean()
 override fun finish() { finished.set(true) }

 override suspend fun record(onLevel: (VoiceMeter) -> Unit): ShortArray = withContext(Dispatchers.IO) {
  if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
   throw SecurityException()
  val rate = TinyAsr.sampleRate
  val channel = AudioFormat.CHANNEL_IN_MONO
  val encoding = AudioFormat.ENCODING_PCM_16BIT
  val minimum = AudioRecord.getMinBufferSize(rate, channel, encoding)
  check(minimum > 0)
  val samples = ShortArray(rate * VoiceSeconds)
  val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, channel, encoding,
   maxOf(minimum, rate / 4 * Short.SIZE_BYTES))
  try {
   check(mic.state == AudioRecord.STATE_INITIALIZED)
   ensureActive()
   mic.startRecording()
   check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
   var used = 0
   val start = SystemClock.elapsedRealtime()
   var lastRead = start
   var lastMeter = 0L
   var peak = 0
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
    for (i in used until used + count) peak = maxOf(peak, abs(samples[i].toInt()))
    used += count
    if (now - lastMeter >= 80) {
     onLevel(VoiceMeter(used / rate, sqrt(peak / 32768f)))
     peak = 0
     lastMeter = now
    }
   }
   samples.copyOf(used)
  } finally {
   try {
    if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop()
   } finally {
    mic.release()
    samples.fill(0)
   }
  }
 }
}
