package io.github.deskezz_exe.reanyphone.net

import android.os.SystemClock
import android.util.Log
import io.github.deskezz_exe.reanyphone.install.SpeedMeter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A downloaded file did not match its checksum; it has been deleted. */
class CorruptDownloadException(message: String) : IOException(message)

/**
 * Downloads files that must arrive whole: continues after a lost connection at the same byte, waits for the
 * network as long as it takes, and checks the SHA-256 at the end.
 */
class Downloader(private val isDiskFull: () -> Boolean) {

    /** Bytes of [target] already on disk, finished or not. */
    fun currentLength(target: File, size: Long) =
        maxOf(target.length(), Http.partialOf(target).length()).coerceAtMost(size)

    /**
     * Downloads [url] into [target]. [onProgress] gets the bytes so far, the speed in bytes per second if
     * known, and whether it is waiting for the network.
     */
    suspend fun download(
        url: String,
        target: File,
        size: Long,
        sha256: String,
        onProgress: (Long, Long?, Boolean) -> Unit,
    ) {
        target.parentFile?.mkdirs()
        if (target.length() != size) {
            val speed = SpeedMeter()
            var failuresInARow = 0
            while (true) {
                val before = currentLength(target, size)
                try {
                    Http.downloadResumable(url, target, size) { received ->
                        onProgress(received, speed.add(SystemClock.elapsedRealtime(), received), false)
                    }
                    break
                } catch (e: IOException) {
                    if (e is HttpStatusException && e.code in 400..499 && e.code !in RETRIED_CODES) throw e
                    if (isDiskFull()) throw e
                    Log.i(TAG, "Download interrupted: $e")
                    val now = currentLength(target, size)
                    failuresInARow = if (now > before) 0 else failuresInARow + 1
                    onProgress(now, null, true)
                    speed.reset()
                    delay(RETRY_DELAYS_MS[failuresInARow.coerceAtMost(RETRY_DELAYS_MS.lastIndex)])
                }
            }
        }
        verify(target, sha256)
    }

    private suspend fun verify(target: File, expected: String) = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        target.inputStream().use { input ->
            while (true) {
                ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) {
            target.delete()
            throw CorruptDownloadException("${target.name}: SHA-256 is $actual, expected $expected")
        }
    }

    private companion object {
        const val TAG = "Downloader"
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 10_000, 15_000)

        /** Request timeout and too many requests are worth another try, unlike other client errors. */
        val RETRIED_CODES = setOf(408, 429)
    }
}
