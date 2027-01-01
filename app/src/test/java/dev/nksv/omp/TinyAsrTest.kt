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
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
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
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) },
        "https://huggingface.co/example/model/resolve/rev/asr.gz")
    private val vad = file.copy(name = "vad", url = file.url.replace("asr.gz", "vad.gz"))

    private inner class Reply(
        url:URL, private val code:Int = 200, private val body:ByteArray = compressed,
        private val headers:Map<String,String> = emptyMap()
    ):HttpURLConnection(url) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getContentLengthLong() = headers["Content-Length"]?.toLong() ?: body.size.toLong()
        override fun getHeaderField(name:String) = headers[name]
        override fun getInputStream() = body.inputStream()
    }

    private val source = TinyAsrDownload { Reply(it) }

    @Test fun oneDownloadForConcurrentRequestsAndNoAudioWithoutAPack() {
        var requests = 0
        val engine = TinyAsr(dir, listOf(file, vad), TinyAsrDownload {
            assertFalse(dir.exists())
            requests++
            Reply(it)
        })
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
            val engine = TinyAsr(dir, listOf(file, invalid), source)
            assertThrows(IllegalStateException::class.java) { runBlocking { engine.install() } }
            assertFalse(engine.installed())
            assertTrue(folder.root.list()!!.isEmpty())
        }
    }

    @Test fun cancellationPropagatesAndCleanRetryWorks() {
        val engine = TinyAsr(dir, listOf(file, vad), source)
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
        val engine = TinyAsr(dir, models, source)
        assertFalse(engine.installed())
        assertThrows(CancellationException::class.java) {
            runBlocking { engine.install { if (it > 0) throw CancellationException() } }
        }
        assertArrayEquals(data, legacy.readBytes())
        runBlocking { engine.install() }
        assertTrue(engine.installed())
    }

    @Test fun partialRangeIsResumedAcrossRedirectsAndAppRestarts() {
        var requests = 0
        val offline = TinyAsrDownload(pause = {}) { url ->
            requests++
            when (requests) {
                1 -> Reply(url) // Fully cached speech file must survive VAD failure.
                2 -> Reply(url, body = compressed.copyOf(5), headers = mapOf("Content-Length" to "${compressed.size}"))
                else -> throw UnknownHostException()
            }
        }
        val models = listOf(file, vad)
        assertThrows(UnknownHostException::class.java) { runBlocking { TinyAsr(dir, models, offline).install() } }
        assertFalse(dir.exists())
        assertEquals(4, requests)
        assertTrue(TinyAsr(dir, models, offline).hasPartial())

        val connections = mutableListOf<Reply>()
        val online = TinyAsrDownload(pause = {}) { url ->
            val cdn = "cas-bridge.xethub.hf.co"
            if (url.host == cdn) {
                Reply(url, 206, compressed.copyOfRange(5, compressed.size), mapOf(
                    "Content-Range" to "bytes 5-${compressed.lastIndex}/${compressed.size}"))
            } else {
                assertEquals(vad.url, url.toString())
                Reply(url, 302, headers = mapOf("Location" to "https://$cdn/file"))
            }.also { connections.add(it) }
        }
        val engine = TinyAsr(dir, models, online)
        runBlocking { engine.install() }
        assertTrue(engine.installed())
        assertFalse(engine.hasPartial())
        assertEquals(2, connections.size)
        connections.forEach {
            assertEquals("bytes=5-", it.getRequestProperty("Range"))
            assertEquals("identity", it.getRequestProperty("Accept-Encoding"))
            assertFalse(it.instanceFollowRedirects)
        }
        assertEquals(listOf(dir.name), folder.root.list()!!.toList())
        runBlocking { TinyAsr(dir, models, offline).install() }
        assertEquals(4, requests)
    }

    @Test fun serverMayRestartTransferOrRejectStaleRange() = runBlocking {
        for (reject in listOf(false, true)) {
            val part = folder.newFile()
            part.writeBytes(compressed.copyOf(4))
            val calls = mutableListOf<Reply>()
            val downloader = TinyAsrDownload(pause = {}) { url ->
                Reply(url, if (calls.isEmpty() && reject) 416 else 200).also { calls.add(it) }
            }
            downloader.fetch(file, part) {}
            assertEquals("bytes=4-", calls.first().getRequestProperty("Range"))
            if (reject) assertNull(calls.last().getRequestProperty("Range"))
            assertArrayEquals(compressed, part.readBytes())
        }
    }

    @Test fun invalidRangeAndRedirectAreRejectedBeforeWriting() {
        val part = folder.newFile()
        part.writeBytes(compressed.copyOf(4))
        val badRange = TinyAsrDownload { url ->
            Reply(url, 206, headers = mapOf("Content-Range" to "bytes 0-${compressed.lastIndex}/${compressed.size}"))
        }
        val error = assertThrows(TinyAsrError::class.java) { runBlocking { badRange.fetch(file, part) {} } }
        assertEquals(R.string.asr_invalid, error.messageId)
        assertFalse(part.exists())
        val insecure = TinyAsrDownload { url ->
            assertEquals(file.url, url.toString())
            Reply(url, 307, headers = mapOf("Location" to "http://cdn.hf.co/file"))
        }
        val hostError = assertThrows(TinyAsrError::class.java) { runBlocking { insecure.fetch(file, part) {} } }
        assertEquals(R.string.asr_host, hostError.messageId)
    }

    @Test fun transientFailuresRetryOnlyPinnedSourceAndReportTerminalStatus() {
        val calls = mutableListOf<URL>()
        val downloader = TinyAsrDownload(pause = {}) { url ->
            calls.add(url)
            when (calls.size) {
                1 -> throw UnknownHostException()
                2 -> Reply(url, 503)
                else -> Reply(url, 429)
            }
        }
        val error = assertThrows(TinyAsrError::class.java) {
            runBlocking { downloader.fetch(file, folder.newFile()) {} }
        }
        assertEquals(429, error.status)
        assertEquals(3, calls.size)
        assertEquals("download=true", calls.last().query)
        calls.forEach { assertEquals(file.url, it.toString().substringBefore('?')) }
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
