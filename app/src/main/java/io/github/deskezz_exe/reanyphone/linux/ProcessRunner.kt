package io.github.deskezz_exe.reanyphone.linux

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs external programs, streaming what they print. */
class ProcessRunner(private val workingDir: File) {

    /**
     * Starts [spec], passes every line of its output (stdout and stderr together) to [onLine] and returns
     * the exit code. Cancelling the coroutine stops the program.
     */
    suspend fun run(spec: CommandSpec, onLine: (String) -> Unit): Int = withContext(Dispatchers.IO) {
        workingDir.mkdirs()
        val process = ProcessBuilder(spec.args)
            .directory(workingDir)
            .redirectErrorStream(true)
            .apply { environment().putAll(spec.environment) }
            .start()
        coroutineScope {
            // Reading blocks and ignores cancellation, so the program is stopped from the side.
            val killer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    process.stop()
                }
            }
            try {
                process.outputStream.close()
                try {
                    process.inputStream.bufferedReader().useLines { lines -> lines.forEach(onLine) }
                } catch (e: IOException) {
                    // The stream breaks when the program is stopped; report that as a cancellation.
                    ensureActive()
                    throw e
                }
                ensureActive()
                process.waitFor()
            } finally {
                killer.cancel()
            }
        }
    }

    private fun Process.stop() {
        if (!isAlive) return
        // proot needs a chance to take its children down with it.
        destroy()
        if (!waitFor(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) destroyForcibly()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 2_000L
    }
}
