package dev.nksv.omp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray

// One append-only buffer per recording. Only the microphone writes it. Sending
// a cursor publishes the immutable prefix to the decoder without queuing audio
// or blocking the recorder. Finish discards preview work, never recorded audio.
internal class SpeechFeed(val preview:(String)->Unit) {
    val samples = ShortArray(TinyAsr.sampleRate * VoiceSeconds)
    private val cursors = Channel<Int>(Channel.CONFLATED)
    private val end = CompletableDeferred<Int>()
    private var sent = 0
    @Volatile var processed = 0
        private set

    fun available(used:Int) {
        val limit = used / Block * Block
        if (limit > sent) {
            sent = limit
            cursors.trySend(limit)
        }
    }

    fun finish(used:Int) {
        require(used in 0..samples.size)
        end.complete(used)
        cursors.close()
    }

    suspend fun size() = end.await()

    suspend fun listen(push:(Int, Int)->ByteArray?) {
        val text = SpeechText()
        for (limit in cursors) {
            while (processed < limit && !end.isCompleted) {
                currentCoroutineContext().ensureActive()
                val piece = push(processed, Block)
                processed += Block
                if (piece != null && !end.isCompleted) {
                    text.update(JSONArray(piece.toString(Charsets.UTF_8)))?.let(preview)
                }
            }
        }
    }

    fun clear() {
        cursors.cancel()
        end.cancel()
        samples.fill(0)
    }

    private companion object {
        const val Block = TinyAsr.sampleRate * 120 / 1000 // 3 TinyASR frames, <= JNI chunk size
    }
}

// Commit extends the stable prefix. Each partial replaces the entire changing
// suffix, including an empty correction. Neither ever enters the saved draft.
internal class SpeechText {
    private val words = StringBuilder()
    private var stable = 0
    private var shown = ""

    fun update(events:JSONArray):String? {
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            when (val type = event.getString("type")) {
                "commit", "replace" -> {
                    words.setLength(if (type == "replace") 0 else stable)
                    appendWords(words, event.getJSONArray("words"))
                    stable = words.length
                }
                "partial" -> {
                    words.setLength(stable)
                    appendWords(words, event.getJSONArray("open"))
                    appendWords(words, event.getJSONArray("tail"))
                }
            }
        }
        val next = words.toString().trim()
        if (shown == next) return null
        shown = next
        return next
    }
}

// Cover the recognizer's end-of-phrase window. Resume immediately on speech
// and never blink during initial silence, even if the decoder has fallen behind.
internal class SpeechPause {
    private var elapsed = 0
    private var heard = -1
    fun update(level:Float, processed:Int):Boolean {
        elapsed += MeterPeriodMs
        if (level >= .14f) heard = elapsed
        return heard >= 0 && elapsed - heard in 150..1750 &&
            processed < (heard + 1500) * (TinyAsr.sampleRate / 1000)
    }
}
