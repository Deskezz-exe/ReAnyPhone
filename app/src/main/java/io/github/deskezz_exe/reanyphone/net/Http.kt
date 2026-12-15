package io.github.deskezz_exe.reanyphone.net

import io.github.deskezz_exe.reanyphone.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The server answered, but not with what was asked for. */
class HttpStatusException(val code: Int, url: String) : IOException("HTTP $code for $url")

/** Small HTTP client: fetches text and downloads files with progress and a checksum. */
object Http {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 60_000

    suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            open(url).use { connection ->
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                connection.requireOk()
                connection.inputStream.bufferedReader().use { it.readText() }
            }
        }

    /**
     * Downloads [url] into [target] and returns the SHA-256 of what was written, as lowercase hex.
     * [onProgress] gets the bytes received so far and the expected total (or -1 if unknown).
     */
    suspend fun download(url: String, target: File, onProgress: (Long, Long) -> Unit): String =
        withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256")
            val partial = partialOf(target)
            open(url).use { connection ->
                connection.readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                connection.requireOk()
                val total = connection.contentLengthLong
                var received = 0L
                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            received += read
                            onProgress(received, total)
                        }
                    }
                }
                if (total >= 0 && received != total) throw IOException("Incomplete download: $received of $total")
            }
            if (!partial.renameTo(target)) throw IOException("Could not move the download into place")
            digest.digest().joinToString("") { "%02x".format(it) }
        }

    /**
     * Downloads [url] into [target], continuing where an interrupted attempt stopped. The unfinished file
     * stays next to [target] with the suffix `.part`. The caller checks the result: a resumed file may mix
     * two versions if the server replaced it meanwhile.
     */
    suspend fun downloadResumable(url: String, target: File, size: Long, onProgress: (Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val partial = partialOf(target)
            if (partial.length() > size) partial.delete()
            if (partial.length() < size) {
                open(url).use { connection ->
                    connection.readTimeout = READ_TIMEOUT_MS
                    val start = partial.length()
                    if (start > 0) connection.setRequestProperty("Range", "bytes=$start-")
                    connection.requireOk()
                    // A server that ignores the range sends the whole file again.
                    val append = connection.responseCode == HttpURLConnection.HTTP_PARTIAL
                    var received = if (append) start else 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(partial, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                received += read
                                onProgress(received)
                            }
                        }
                    }
                    if (received != size) throw IOException("Incomplete download: $received of $size")
                }
            }
            if (!partial.renameTo(target)) throw IOException("Could not move the download into place")
        }

    fun partialOf(target: File) = File(target.parentFile, target.name + ".part")

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ReAnyPhone/${BuildConfig.APP_VERSION}")
        }

    private fun HttpURLConnection.requireOk() {
        val code = responseCode
        if (code !in 200..299) throw HttpStatusException(code, url.toString())
    }

    private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T =
        try {
            block(this)
        } finally {
            disconnect()
        }
}
