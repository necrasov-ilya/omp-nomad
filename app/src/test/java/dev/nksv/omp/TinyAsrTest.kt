package dev.nksv.omp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class TinyAsrTest {
    @get:Rule val folder = TemporaryFolder()
    private val dir get() = File(folder.root, "test-models")
    private val data = "тест".toByteArray()
    private val compressed = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(data) }
    }.toByteArray()
    private val file = TinyAsrFile("asr", compressed.size, data.size,
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) })
    private val vad = file.copy(name = "vad")

    @Test fun oneDownloadForConcurrentRequestsAndNoAudioWithoutAPack() {
        var requests = 0
        val engine = TinyAsr(dir, listOf(file, vad)) { _, read ->
            assertFalse(dir.exists())
            requests++
            read(compressed.inputStream())
        }
        val progress = mutableListOf<Int>()
        assertFalse(engine.installed())
        assertThrows(IllegalStateException::class.java) {
            runBlocking { engine.transcribe(shortArrayOf(1), "ru") }
        }
        assertEquals(0, requests)
        runBlocking {
            listOf(async { engine.install { progress.add(it) } }, async { engine.install() }).awaitAll()
            assertTrue(engine.installed())
            assertArrayEquals(data, File(dir, file.name).readBytes())
            assertArrayEquals(data, File(dir, vad.name).readBytes())
            assertEquals(2, requests)
            assertEquals(100, progress.last())
            assertEquals(progress.sorted(), progress)
            assertEquals("", engine.transcribe(shortArrayOf(), "uk"))
            engine.remove()
            assertFalse(engine.installed())
            assertFalse(dir.exists())
        }
    }


    @Test fun badSecondFileDoesNotExposeFirstOrLeaveTempFiles() {
        for (invalid in listOf(vad.copy(bytes = data.size - 1), vad.copy(sha256 = "0".repeat(64)))) {
            val engine = TinyAsr(dir, listOf(file, invalid)) { _, read -> read(compressed.inputStream()) }
            assertThrows(IllegalStateException::class.java) { runBlocking { engine.install() } }
            assertFalse(engine.installed())
            assertTrue(folder.root.list()!!.isEmpty())
        }
    }

    @Test fun cancellationPropagatesAndCleanRetryWorks() {
        val engine = TinyAsr(dir, listOf(file, vad)) { _, read -> read(compressed.inputStream()) }
        assertThrows(CancellationException::class.java) {
            runBlocking { engine.install { if (it > 0) throw CancellationException() } }
        }
        assertTrue(folder.root.list()!!.isEmpty())
        runBlocking { engine.install() }
        assertTrue(engine.installed())
        File(dir, vad.name).writeBytes(byteArrayOf())
        assertFalse(engine.installed())
        runBlocking { engine.install() }
        assertTrue(engine.installed())
    }

    @Test fun sameLengthTelegramWeightsAreReplacedOnlyAfterVerification() {
        val pack = org.json.JSONObject(BuildConfig.TINY_ASR_PACK)
        val next = pack.getJSONObject("speech")
        assertEquals(38257705, next.getInt("bytes"))
        assertTrue(next.getString("url").contains("/alesha-pro/TinyASR-RU-IT/resolve/"))
        assertTrue(pack.getJSONObject("vad").getString("url").contains("/TelegramMessenger/TinyASR/"))
        val legacy = File(dir.apply { mkdirs() }, "en-ru-uk.tzf").also { it.writeBytes(data) }
        File(dir, vad.name).writeBytes(data)
        val models = listOf(file.copy(name = next.getString("name")), vad)
        val engine = TinyAsr(dir, models) { _, read -> read(compressed.inputStream()) }
        assertFalse(engine.installed())
        assertTrue(engine.legacyPack())
        assertThrows(CancellationException::class.java) {
            runBlocking { engine.install { if (it > 0) throw CancellationException() } }
        }
        assertArrayEquals(data, legacy.readBytes())
        runBlocking { engine.install() }
        assertTrue(engine.installed())
        assertFalse(engine.legacyPack())
    }

    @Test fun onlyHttpsHuggingFaceRedirects() {
        for (host in listOf("huggingface.co", "us.aws.cdn.hf.co", "cdn-lfs.huggingface.co")) {
            assertEquals(host, modelUrl(URL("https://$host/path")).host)
        }
        for (url in listOf("http://huggingface.co", "https://us.aws.cdn.hf.co.example.org",
                "https://someone@huggingface.co", "https://huggingface.co:81", "file:///tmp/test")) {
            assertThrows(IllegalStateException::class.java) { modelUrl(URL(url)) }
        }
    }

    @Test fun joinsMultilingualTextAcrossChunksWithoutExtraSpaces() {
        val out = StringBuilder()
        appendWords(out, JSONArray("""[{"text":"Привет"},{"text":",","join":true}]"""))
        appendWords(out, JSONArray("[]"))
        appendWords(out, JSONArray("""[{"text":"світ!"},{"text":"\n","join":true},{"text":"Hello"}]"""))
        assertEquals("Привет, світ!\nHello", out.toString())
    }
}
