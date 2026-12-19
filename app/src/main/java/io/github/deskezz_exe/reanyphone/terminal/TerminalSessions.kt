package io.github.deskezz_exe.reanyphone.terminal

import android.content.Context
import android.util.Log
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.net.LocalServer
import io.github.deskezz_exe.reanyphone.setup.PhoneFiles
import io.github.deskezz_exe.reanyphone.speech.SpeechScripts
import io.github.deskezz_exe.reanyphone.system.BackgroundJobs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** What a terminal shows: Linux's shell when [program] is null, else the program, and the shell after it. */
data class TerminalTarget(val program: Program?) {
    val id: String get() = program?.let { "program:${it.name}" } ?: "shell"
}

sealed interface TerminalState {
    data object Starting : TerminalState

    /** The terminal page answers at [url]. */
    data class Ready(val url: String) : TerminalState

    /** The shell was left, or the terminal could not start; [log] is the last of what it printed. */
    data class Ended(val log: String) : TerminalState
}

/**
 * Terminals in Linux, apart from the agents: one for each [TerminalTarget], each running until its shell is
 * left or the user closes it, also while the app is in the background.
 */
class TerminalSessions(
    private val context: Context,
    private val paths: LinuxPaths,
    private val linux: LinuxEnvironment,
    private val phoneFiles: PhoneFiles,
    private val jobs: BackgroundJobs,
    private val asset: (String) -> ByteArray,
    /** Told when a terminal ends: what was installed in it may change the home screen. */
    private val onEnded: () -> Unit = {},
) {
    private val _states = MutableStateFlow<Map<String, TerminalState>>(emptyMap())
    val states: StateFlow<Map<String, TerminalState>> = _states.asStateFlow()

    /** Starts the terminal of [target] unless it runs already. Call from the visible app. */
    fun open(target: TerminalTarget, title: String) {
        if (jobs.isRunning(jobId(target))) return
        set(target, TerminalState.Starting)
        jobs.launch(jobId(target), context.getString(R.string.terminal_running, title)) { run(target) }
    }

    fun close(target: TerminalTarget) = jobs.cancel(jobId(target))

    /** Ends every terminal that runs, and what runs in it. */
    fun closeAll() = _states.value.keys.forEach { jobs.cancel("terminal:$it") }

    private suspend fun run(target: TerminalTarget) {
        val log = ArrayDeque<String>()
        fun remember(line: String) = synchronized(log) {
            if (log.size == LOG_LINES) log.removeFirst()
            log.addLast(line)
        }
        try {
            withContext(Dispatchers.IO) {
                TerminalPage.install(paths, asset)
                SpeechScripts.install(paths, asset)
            }
            val port = LocalServer.freePort()
            val token = LocalServer.newPassword()
            coroutineScope {
                val process = launch {
                    val code = linux.run(script(target, port, token), extraBindings = phoneFiles.bindings(), onLine = ::remember)
                    remember("exit code $code")
                }
                val ready = launch {
                    val answered = withTimeoutOrNull(START_TIMEOUT_MS) { LocalServer.awaitAnswer("http://127.0.0.1:$port/") }
                    if (answered != null) {
                        set(target, TerminalState.Ready(TerminalPage.url(port, token)))
                    } else {
                        remember("The terminal did not answer in time")
                        process.cancel()
                    }
                }
                process.join()
                ready.cancel()
            }
        } catch (e: CancellationException) {
            _states.update { it - target.id }
            onEnded()
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "The terminal ${target.id} failed", e)
            remember(e.toString())
        }
        set(target, TerminalState.Ended(synchronized(log) { log.joinToString("\n") }))
        onEnded()
    }

    /** The shell, or the program and then the shell, so that what the program printed stays readable. */
    private fun script(target: TerminalTarget, port: Int, token: String): String {
        val shell = target.program?.let { listOf("bash", "-lc", "${quote(it.guestPath)}; exec bash -l") }
            ?: listOf("bash", "-l")
        return """
            export PATH="${Programs.USER_PATH}:${'$'}PATH"
            mkdir -p ${LinuxPaths.GUEST_WORKSPACE} && cd ${LinuxPaths.GUEST_WORKSPACE}
            exec ${TerminalPage.command(port, token)} ${shell.joinToString(" ", transform = ::quote)}
        """.trimIndent()
    }

    private fun set(target: TerminalTarget, state: TerminalState) = _states.update { it + (target.id to state) }

    private fun jobId(target: TerminalTarget) = "terminal:${target.id}"

    private companion object {
        const val TAG = "TerminalSessions"
        const val START_TIMEOUT_MS = 60_000L
        const val LOG_LINES = 40

        fun quote(text: String) = "'" + text.replace("'", "'\\''") + "'"
    }
}
