package dev.nksv.omp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.function.Consumer
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

// SHA-256 and length refer to the uncompressed files consumed by the native library.
internal data class TinyAsrFile(val name:String, val packed:Int, val bytes:Int, val sha256:String, val url:String = "")
private val pack = JSONObject(BuildConfig.TINY_ASR_PACK)
private fun model(key:String) = pack.getJSONObject(key).run {
    TinyAsrFile(getString("name"), getInt("packed"), getInt("bytes"), getString("sha256"), getString("url"))
}
private val speech = model("speech")
private val activity = model("vad")
private val models = listOf(speech, activity)


internal class TinyAsrError(val messageId:Int, val status:Int = 0, cause:Throwable? = null)
    : IllegalStateException(cause)

internal class TinyAsr(
    private val dir:File,
    private val files:List<TinyAsrFile> = models,
    private val download:(TinyAsrFile, (InputStream) -> Unit) -> Unit = ::fetchModel
) {
    constructor(context:Context):this(File(context.noBackupFilesDir, "tinyasr"))

    companion object {
        const val sampleRate = 16000
        val languages = pack.getJSONArray("languages").run { List(length()) { getString(it) } }
        val downloadMb = (models.sumOf { it.packed } + 999999) / 1000000
        private val lock = Mutex()
    }

    private val staging = File(dir.parentFile, "${dir.name}.part")

    // 0.1.7 stored the stock model with exactly the same decompressed length.
    // Keep it until both replacement files have passed verification.
    fun legacyPack():Boolean = Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS) &&
        Files.isRegularFile(File(dir, "en-ru-uk.tzf").toPath(), NOFOLLOW_LINKS)

    fun installed():Boolean = Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS) && files.all {
        val path = File(dir, it.name)
        Files.isRegularFile(path.toPath(), NOFOLLOW_LINKS) && path.length() == it.bytes.toLong()
    }

    // Only the explicit install action uses the network. A cancelled download can
    // never expose a half-written pack to a new Activity or the native decoder.
    suspend fun install(progress:(Int) -> Unit = {}) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (installed()) {
                progress(100)
                return@withLock
            }
            erase(staging)
            if (!staging.mkdirs()) throw TinyAsrError(R.string.asr_storage)
            try {
                val total = files.sumOf { it.bytes.toLong() }
                var written = 0L
                var previous = 0
                progress(0)
                for (file in files) {
                    ensureActive()
                    download(file) { input ->
                        file.unpack(input, File(staging, file.name)) { n ->
                            ensureActive()
                            written += n
                            val percent = (written * 100 / total).toInt().coerceAtMost(99)
                            if (percent > previous) {
                                previous = percent
                                progress(percent)
                            }
                        }
                    }
                }
                ensureActive()
                erase(dir)
                Files.move(staging.toPath(), dir.toPath(), ATOMIC_MOVE)
                progress(100)
            } catch (e:IOException) {
                ensureActive()
                throw TinyAsrError(R.string.voice_download_error, cause = e)
            } finally {
                erase(staging)
            }
        }
    }

    suspend fun remove() = withContext(Dispatchers.IO) {
        lock.withLock {
            erase(staging)
            erase(dir)
            if (dir.exists() || staging.exists()) throw TinyAsrError(R.string.asr_remove)
        }
    }

    suspend fun transcribe(samples:ShortArray, language:String) = recognize(samples, language, null)

    suspend fun transcribe(feed:SpeechFeed, language:String) = recognize(feed.samples, language, feed)

    // Load once, in parallel with microphone capture. All JNI calls for this
    // recording run sequentially under the same lock as pack removal/install.
    private suspend fun recognize(samples:ShortArray, language:String, feed:SpeechFeed?):String =
      withContext(Dispatchers.Default) {
        lock.withLock {
            if (language !in languages) throw TinyAsrError(R.string.asr_language)
            if (!installed()) throw TinyAsrError(R.string.asr_missing)
            if (samples.isEmpty()) return@withLock ""
            try {
                val handle = TinyAsrNative.load(File(dir, speech.name).path, File(dir, activity.name).path)
                if (handle == 0L) throw TinyAsrError(R.string.asr_open)
                try {
                    ensureActive()
                    if (feed != null) preview(handle, language, feed)
                    val size = feed?.size() ?: samples.size
                    ensureActive()
                    if (size == 0) return@withLock ""
                    // The file pass is authoritative, even if the stream
                    // dropped behind or returned no usable preview.
                    val result = StringBuilder()
                    val ok = TinyAsrNative.decode(handle, language, samples, size) { piece ->
                        ensureActive()
                        if (piece != null) appendWords(result, JSONArray(piece.toString(Charsets.UTF_8)))
                    }
                    if (!ok) throw TinyAsrError(R.string.asr_open)
                    result.toString().trim()
                } finally {
                    TinyAsrNative.free(handle)
                }
            } catch (e:LinkageError) {
                throw TinyAsrError(R.string.asr_engine, cause = e)
            }
        }
    }

    private suspend fun preview(handle:Long, language:String, feed:SpeechFeed) {
        val session = TinyAsrNative.start(handle, language)
        if (session == 0L) return
        try {
            feed.listen { offset, count ->
                TinyAsrNative.push(session, feed.samples, offset, count)
            }
        } catch (_:org.json.JSONException) {
            // A malformed partial must not cost the user the whole recording.
        } finally {
            TinyAsrNative.stop(session)
        }
    }
}

private object TinyAsrNative {
    init { System.loadLibrary("pocket_asr") }
    external fun load(model:String, vad:String):Long
    external fun free(models:Long)
    external fun start(models:Long, language:String):Long
    external fun push(session:Long, pcm:ShortArray, offset:Int, count:Int):ByteArray?
    external fun stop(session:Long)
    external fun decode(models:Long, language:String, pcm:ShortArray, size:Int, sink:Consumer<ByteArray?>):Boolean
}

internal fun appendWords(out:StringBuilder, words:JSONArray) {
    for (i in 0 until words.length()) {
        val word = words.getJSONObject(i)
        val text = word.getString("text")
        if (text.isEmpty()) continue
        if (out.isNotEmpty() && !out.last().isWhitespace() && !word.optBoolean("join")) out.append(' ')
        out.append(text)
    }
}

private fun TinyAsrFile.unpack(input:InputStream, dest:File, count:(Int) -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    var written = 0
    GZIPInputStream(input, 65536).use { decoded ->
        dest.outputStream().use { out ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = decoded.read(buffer)
                if (n < 0) break
                written += n
                if (written > bytes) throw TinyAsrError(R.string.asr_invalid)
                digest.update(buffer, 0, n)
                out.write(buffer, 0, n)
                count(n)
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (written != bytes || hash != sha256) throw TinyAsrError(R.string.asr_invalid)
            out.fd.sync()
        }
    }
}

internal fun modelUrl(url:URL):URL {
    val host = url.host.lowercase()
    val trusted = url.protocol == "https" && url.userInfo == null && url.port in listOf(-1, 443) &&
        (host == "huggingface.co" || host.endsWith(".huggingface.co") || host.endsWith(".hf.co"))
    if (!trusted) throw TinyAsrError(R.string.asr_host)
    return url
}

private fun fetchModel(file:TinyAsrFile, read:(InputStream) -> Unit) {
    var url = URL(file.url)
    repeat(5) {
        val connection = modelUrl(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.setRequestProperty("Accept-Encoding", "identity")
            when (val status = connection.responseCode) {
                301, 302, 303, 307, 308 -> url = URL(url, connection.getHeaderField("Location")
                    ?: throw TinyAsrError(R.string.asr_host))
                200 -> {
                    val length = connection.contentLengthLong
                    if (length != -1L && length != file.packed.toLong()) throw TinyAsrError(R.string.asr_invalid)
                    connection.inputStream.use(read)
                    return
                }
                else -> throw TinyAsrError(R.string.asr_http, status)
            }
        } finally {
            connection.disconnect()
        }
    }
    throw TinyAsrError(R.string.asr_host)
}
