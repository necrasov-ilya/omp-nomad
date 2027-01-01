package dev.nksv.omp

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

internal fun modelUrl(url:URL):URL {
    val host = url.host.lowercase()
    val trusted = url.protocol == "https" && url.userInfo == null && (url.port == -1 || url.port == 443) &&
        (host == "huggingface.co" || host.endsWith(".huggingface.co") || host == "hf.co" || host.endsWith(".hf.co"))
    if (!trusted) throw TinyAsrError(R.string.asr_host)
    return url
}

internal inline fun <T> modelStorage(block:() -> T):T = try {
    block()
} catch (e:IOException) {
    throw TinyAsrError(R.string.asr_storage, cause = e)
}

// Persist only bytes for the pinned model. Each retry starts at the original
// URL so an expired signed CDN location is never reused or written to disk.
internal class TinyAsrDownload(
    private val pause:suspend (Long) -> Unit = { delay(it) },
    private val open:(URL) -> HttpURLConnection = { it.openConnection() as HttpsURLConnection }
) {
    suspend fun fetch(file:TinyAsrFile, part:File, progress:(Long) -> Unit) {
        val size = file.packed.toLong()
        if (!Files.isRegularFile(part.toPath(), NOFOLLOW_LINKS) || part.length() > size) erase(part)
        if (Files.exists(part.toPath(), NOFOLLOW_LINKS) && !Files.isRegularFile(part.toPath(), NOFOLLOW_LINKS))
            throw TinyAsrError(R.string.asr_storage)
        progress(part.length())
        if (part.length() == size) return
        val origin = modelUrl(URL(file.url))
        for (attempt in 0..2) {
            currentCoroutineContext().ensureActive()
            try {
                val url = if (attempt == 0 || origin.query != null) origin else URL("$origin?download=true")
                transfer(url, part, size, progress)
                return
            } catch (e:Exception) {
                currentCoroutineContext().ensureActive()
                val retry = when (e) {
                    is TinyAsrError -> e.messageId == R.string.asr_http &&
                        (e.status in listOf(403, 408, 416, 429) || e.status in 500..599)
                    is SSLHandshakeException, is SSLPeerUnverifiedException, is MalformedURLException -> false
                    else -> e is IOException
                }
                if (!retry || attempt == 2) throw e
                pause(500L shl attempt)
            }
        }
    }

    private suspend fun transfer(start:URL, part:File, size:Long, progress:(Long) -> Unit) {
        val offset = part.length()
        var url = start
        repeat(6) {
            currentCoroutineContext().ensureActive()
            val connection = open(modelUrl(url))
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.setRequestProperty("User-Agent", "OMP-Bivak")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Cache-Control", "no-cache")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
                when (val status = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location")?.takeIf { it.isNotBlank() }
                            ?: throw TinyAsrError(R.string.asr_host)
                        url = try { URL(url, location) } catch (_:MalformedURLException) {
                            throw TinyAsrError(R.string.asr_host)
                        }
                    }
                    200, 206 -> {
                        // A server ignoring Range sends the full archive. Never append that response.
                        val from = if (status == 206) offset else 0L
                        if (status == 206 && connection.getHeaderField("Content-Range") != "bytes $from-${size-1}/$size") {
                            erase(part)
                            throw TinyAsrError(R.string.asr_invalid)
                        }
                        val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
                        val length = connection.contentLengthLong
                        if (type.startsWith("text/") || type.endsWith("json") || type.endsWith("xml") ||
                            (length != -1L && length != size - from)) throw TinyAsrError(R.string.asr_invalid)
                        copy(connection, part, from, size, progress)
                        return
                    }
                    else -> {
                        if (status == 416) erase(part)
                        throw TinyAsrError(R.string.asr_http, status)
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        throw TinyAsrError(R.string.asr_host)
    }

    private suspend fun copy(connection:HttpURLConnection, part:File, from:Long, size:Long, progress:(Long) -> Unit) {
        val buffer = ByteArray(65536)
        var received = from
        connection.inputStream.use { input ->
            modelStorage { FileOutputStream(part, from > 0) }.use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    received += n
                    if (received > size) {
                        erase(part)
                        throw TinyAsrError(R.string.asr_invalid)
                    }
                    modelStorage { out.write(buffer, 0, n) }
                    progress(received)
                }
                if (received < size) throw EOFException()
            }
        }
    }
}
