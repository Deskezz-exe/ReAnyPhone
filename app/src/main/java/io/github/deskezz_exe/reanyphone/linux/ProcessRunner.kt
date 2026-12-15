package io.github.deskezz_exe.reanyphone.linux

import android.system.OsConstants
import io.github.deskezz_exe.reanyphone.system.ProcessTable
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
import android.os.Process as AndroidProcess

/** Runs external programs, streaming what they print. */
class ProcessRunner(private val workingDir: File) {
    private val table = ProcessTable()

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
                    process.stop(spec)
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

    /**
     * proot ignores SIGTERM, and on Android [Process.destroyForcibly] sends nothing stronger, so a program
     * stopped that way would go on running. The programs inside get SIGTERM, so that they can save their
     * work; proot ends on its own once they have, and whatever is still there gets SIGKILL.
     */
    private fun Process.stop(spec: CommandSpec) {
        if (!isAlive) return
        val root = pidOf(this) ?: findByArguments(spec.args)
        if (root == null) {
            destroy()
            return
        }
        // Children first, so that a parent does not start new work in their place.
        descendants(root).asReversed().forEach { AndroidProcess.sendSignal(it, OsConstants.SIGTERM) }
        if (waitFor(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return
        descendants(root).forEach(AndroidProcess::killProcess)
        AndroidProcess.killProcess(root)
        waitFor(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        // Closes the output too, in case something that left the family still holds it open.
        destroy()
    }

    /** Android's processes say their number in [toString]: `Process[pid=1234, hasExited=false]`. */
    private fun pidOf(process: Process): Int? = PID.find(process.toString())?.groupValues?.get(1)?.toIntOrNull()

    /** The app's process started with exactly [args], for a device whose processes do not say their number. */
    private fun findByArguments(args: List<String>): Int? =
        table.read(AndroidProcess.myUid()).firstOrNull { it.argv == args }?.pid

    /** Every process below [root], parents before their children. */
    private fun descendants(root: Int): List<Int> {
        val children = table.read(AndroidProcess.myUid()).groupBy({ it.parent }, { it.pid })
        val found = mutableListOf<Int>()
        fun visit(pid: Int) {
            children[pid].orEmpty().forEach {
                found += it
                visit(it)
            }
        }
        visit(root)
        return found
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 2_000L
        val PID = Regex("""pid=(\d+)""")
    }
}
