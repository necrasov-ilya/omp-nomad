package dev.nksv.omp

import kotlinx.coroutines.*
import org.json.JSONArray
import org.junit.Test

class SpeechFeedTest {
    @Test fun correctionsReplaceOnlyTheOpenSuffixAndCommitsDoNotDuplicateIt() {
        val text = SpeechText()
        fun emit(events:String) = text.update(JSONArray("[$events]"))
        check(emit("""{"type":"partial","open":[],"tail":[{"text":"Про"}]}""") == "Про")
        val phrase = """{"type":"partial","open":[{"text":"Проверь"}],"tail":[{"text":"код"}]}"""
        check(emit(phrase) == "Проверь код")
        check(emit(phrase) == null)
        check(emit("""{"type":"commit","words":[{"text":"Проверь"},{"text":"код."}]},
            {"type":"partial","open":[],"tail":[{"text":"Пожалуйста"}]}""") == "Проверь код. Пожалуйста")
        check(emit("""{"type":"eou","at":1.5,"p":0.95}""") == null)
        check(emit("""{"type":"partial","open":[],"tail":[]}""") == "Проверь код.")
        check(emit("""{"type":"partial","open":[{"text":"Hello"}],"tail":[{"text":"!","join":true}]}""")
            == "Проверь код. Hello!")
        check(emit("""{"type":"replace","words":[{"text":"Готово!"}]}""") == "Готово!")
    }

    @Test fun conflatedCursorsStillDecodeEverySampleExactlyOnceBeforeStop() = runBlocking {
        val shown = mutableListOf<String>()
        val feed = SpeechFeed(shown::add)
        val pcm = ShortArray(16000 + 137) { it.toShort() }
        pcm.copyInto(feed.samples)
        for (i in 0..pcm.size step 171) feed.available(i)
        var heard = 0
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            feed.listen { offset, count ->
                check(offset == heard && count in 1..2048)
                for (i in offset until offset + count) check(feed.samples[i] == pcm[i])
                heard += count
                """[{"type":"partial","open":[],"tail":[{"text":"$heard"}]}]""".toByteArray()
            }
        }
        check(heard in (pcm.size - 2048)..pcm.size && shown.size > 1)
        check(shown.last() == heard.toString())
        feed.finish(pcm.size)
        job.join()
        check(feed.samples.copyOf(feed.size()).contentEquals(pcm))
        feed.clear()
        check(feed.samples.all { it.toInt() == 0 })
    }

    @Test fun stopInsidePushDropsBothLateResultsAndBacklogWithoutTouchingTheFinalPass() = runBlocking {
        val feed = SpeechFeed { error("late preview") }
        val count = TinyAsr.sampleRate * 5 + 13
        feed.samples.fill(53, 0, count)
        feed.available(count)
        var calls = 0
        feed.listen { _, _ ->
            check(++calls == 1)
            feed.finish(count)
            """[{"type":"partial","open":[],"tail":[{"text":"поздно"}]}]""".toByteArray()
        }
        check(calls == 1 && feed.size() == count && feed.samples[count - 1].toInt() == 53)
        feed.clear()
    }

    @Test fun cancellationReleasesAListenerEvenWithoutAnySpeech() = runBlocking {
        val feed = SpeechFeed { error("unexpected preview") }
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            feed.listen { _, _ -> error("no block ready") }
        }
        feed.available(173)
        job.cancelAndJoin()
        check(job.isCancelled && feed.processed == 0)
        feed.clear()
    }

    @Test fun pauseAppearsOnlyAfterSpeechAndStopsWhenCaughtUpOrSpeakingAgain() {
        val pause = SpeechPause()
        repeat(30) { check(!pause.update(0f, 0)) }
        repeat(5) { check(!pause.update(.4f, 0)) }
        repeat(2) { check(!pause.update(0f, 0)) }
        check(pause.update(0f, 0))
        check(!pause.update(.6f, 0))
        repeat(5) { pause.update(0f, 0) }
        check(pause.update(0f, 0))
        repeat(15) { check(pause.update(0f, TinyAsr.sampleRate * 3)) }
        check(!pause.update(0f, TinyAsr.sampleRate * 4))
        repeat(36) { pause.update(0f, 0) }
        check(!pause.update(0f, 0))
    }
}
