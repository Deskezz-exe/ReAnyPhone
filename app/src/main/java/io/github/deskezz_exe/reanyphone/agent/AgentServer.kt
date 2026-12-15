package io.github.deskezz_exe.reanyphone.agent

import android.util.Base64
import android.util.Log
import io.github.deskezz_exe.reanyphone.install.GuestSetup
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.Selection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.SecureRandom

/** A user name and password the web interface asks for. */
data class Login(val user: String, val password: String)

sealed interface AgentState {
    data object Stopped : AgentState
    data object Starting : AgentState

    /** The agent's web interface answers at [url]. */
    data class Ready(val url: String, val login: Login?) : AgentState

    /** The agent keeps stopping; [log] is the last of what it printed. */
    data class Failed(val log: String) : AgentState
}

/** Runs the chosen agent's web server inside Debian and starts it again if it stops. */
class AgentServer(
    private val paths: LinuxPaths,
    private val linux: LinuxEnvironment,
    private val rules: () -> String,
) {
    private val _state = MutableStateFlow<AgentState>(AgentState.Stopped)
    val state: StateFlow<AgentState> = _state.asStateFlow()

    /** A server that was told to stop needs a moment; the next one waits for it. */
    private val turn = Mutex()

    /** Keeps the agent of [selection] running until cancelled or until it fails for good. */
    suspend fun run(selection: Selection) = turn.withLock {
        var failures = 0
        try {
            while (true) {
                _state.value = AgentState.Starting
                val startedAt = System.nanoTime()
                val log = runOnce(selection)
                val livedSeconds = (System.nanoTime() - startedAt) / 1_000_000_000
                Log.w(TAG, "The agent stopped after $livedSeconds s\n$log")
                failures = if (livedSeconds > STABLE_SECONDS) 1 else failures + 1
                if (failures >= MAX_FAILURES) {
                    _state.value = AgentState.Failed(log)
                    return@withLock
                }
                delay(RESTART_DELAY_MS * failures)
            }
        } finally {
            if (_state.value !is AgentState.Failed) _state.value = AgentState.Stopped
        }
    }

    /** Runs one server to its end and returns the last lines it printed. */
    private suspend fun runOnce(selection: Selection): String {
        val log = ArrayDeque<String>()
        val printedUrl = CompletableDeferred<String>()
        fun remember(line: String) {
            synchronized(log) {
                if (log.size == LOG_LINES) log.removeFirst()
                log.addLast(line)
            }
            DSH_URL.find(line)?.let { printedUrl.complete(it.groupValues[1]) }
        }
        try {
            prepare(selection)
            val port = freePort()
            val password = newPassword()
            coroutineScope {
                val process = launch {
                    val code = linux.run(script(selection.agent, port, password), onLine = ::remember)
                    remember("exit code $code")
                }
                val ready = launch {
                    val state = withTimeoutOrNull(START_TIMEOUT_MS) {
                        when (selection.agent) {
                            Agent.OpenCode -> {
                                val login = Login("opencode", password)
                                awaitAnswer("http://127.0.0.1:$port/", login)
                                AgentState.Ready("http://127.0.0.1:$port/", login)
                            }
                            Agent.DeepSeek -> AgentState.Ready(printedUrl.await(), null)
                        }
                    }
                    if (state != null) {
                        _state.value = state
                    } else {
                        remember("The agent did not answer in time")
                        process.cancel()
                    }
                }
                process.join()
                ready.cancel()
            }
        } catch (e: IOException) {
            remember(e.toString())
        }
        return synchronized(log) { log.joinToString("\n") }
    }

    private suspend fun prepare(selection: Selection) = withContext(Dispatchers.IO) {
        val workspace = File(paths.userHome, LinuxPaths.GUEST_WORKSPACE.removePrefix("${LinuxPaths.GUEST_HOME}/"))
        workspace.mkdirs()
        File(workspace, "AGENTS.md").writeText(rules())
        GuestSetup.writeEnvironment(paths, selection)
        if (selection.agent == Agent.OpenCode) {
            val settings = File(paths.userHome, ".config/opencode/opencode.jsonc")
            if (!settings.exists()) {
                settings.parentFile?.mkdirs()
                settings.writeText(OPENCODE_SETTINGS)
            }
        }
    }

    private fun script(agent: Agent, port: Int, password: String) = when (agent) {
        Agent.OpenCode -> """
            export OPENCODE_PASSWORD=$password
            cd ${LinuxPaths.GUEST_WORKSPACE}
            exec opencode serve --hostname 127.0.0.1 --port $port
        """
        // The whole system is the agent's sandbox: Android already keeps it inside the app.
        Agent.DeepSeek -> """
            export DSH_PERMISSION_MODE=danger-full-access
            cd ${LinuxPaths.GUEST_WORKSPACE}
            exec dsh --profile web --no-open --host 127.0.0.1 --port $port
        """
    }.trimIndent()

    /** Waits until [url] answers with a success, retrying while the server starts. */
    private suspend fun awaitAnswer(url: String, login: Login?) = withContext(Dispatchers.IO) {
        while (true) {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 2_000
                    connection.readTimeout = 5_000
                    login?.let {
                        val token = Base64.encodeToString("${it.user}:${it.password}".toByteArray(), Base64.NO_WRAP)
                        connection.setRequestProperty("Authorization", "Basic $token")
                    }
                    if (connection.responseCode in 200..399) return@withContext
                } finally {
                    connection.disconnect()
                }
            } catch (_: IOException) {
                // Not listening yet.
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun freePort(): Int = withContext(Dispatchers.IO) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    }

    /** Other apps on the device can reach the port too, so every run gets its own password. */
    private fun newPassword(): String =
        ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val TAG = "AgentServer"
        const val MAX_FAILURES = 4
        const val STABLE_SECONDS = 60L
        const val RESTART_DELAY_MS = 1_000L
        const val START_TIMEOUT_MS = 180_000L
        const val POLL_INTERVAL_MS = 500L
        const val LOG_LINES = 80

        /** DeepSeek Harness prints its address with a one-time sign-in token: `dsh web: http://…`. */
        val DSH_URL = Regex("""dsh web:\s*(https?://\S+)""")

        /** The agent is locked inside the app's Linux, so it may do anything there without asking. */
        val OPENCODE_SETTINGS = """
            {
              "update": "disable",
              "share": "disabled",
              "lsp": false,
              "permissions": [
                { "action": "*", "resource": "*", "effect": "allow" }
              ]
            }
        """.trimIndent() + "\n"
    }
}
