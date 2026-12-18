package io.github.deskezz_exe.reanyphone.agent

import android.os.SystemClock
import android.util.Base64
import android.util.Log
import io.github.deskezz_exe.reanyphone.install.GuestSetup
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.PhoneFiles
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
    private val phoneFiles: PhoneFiles,
    private val rules: () -> String,
    /** Reads a file the app carries, such as the terminal page. */
    private val asset: (String) -> ByteArray,
    /** Told how long an agent took to start, so the next start can show how far along it is. */
    private val onStarted: (Agent, Long) -> Unit = { _, _ -> },
) {
    private val _state = MutableStateFlow<AgentState>(AgentState.Stopped)
    val state: StateFlow<AgentState> = _state.asStateFlow()

    private val _agent = MutableStateFlow<Agent?>(null)

    /** When the current start began, by [SystemClock.elapsedRealtime]; 0 while no agent starts or runs. */
    @Volatile
    var startedAt = 0L
        private set

    /** The agent this server runs or last failed to run, or null while none does. */
    val agent: StateFlow<Agent?> = _agent.asStateFlow()

    /** A server that was told to stop needs a moment; the next one waits for it. */
    private val turn = Mutex()

    /** Keeps the agent of [selection] running until cancelled or until it fails for good. */
    suspend fun run(selection: Selection) = turn.withLock {
        var failures = 0
        _agent.value = selection.agent
        try {
            while (true) {
                startedAt = SystemClock.elapsedRealtime()
                _state.value = AgentState.Starting
                val runStartedAt = System.nanoTime()
                val log = runOnce(selection)
                val livedSeconds = (System.nanoTime() - runStartedAt) / 1_000_000_000
                Log.w(TAG, "The agent stopped after $livedSeconds s\n$log")
                failures = if (livedSeconds > STABLE_SECONDS) 1 else failures + 1
                if (failures >= MAX_FAILURES) {
                    _state.value = AgentState.Failed(log)
                    return@withLock
                }
                delay(RESTART_DELAY_MS * failures)
            }
        } finally {
            // A failed agent stays named, so the screen can say which one failed.
            if (_state.value !is AgentState.Failed) {
                _state.value = AgentState.Stopped
                _agent.value = null
            }
            startedAt = 0L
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
            val bindings = phoneFiles.bindings()
            prepare(selection, phoneFiles = bindings.isNotEmpty())
            val port = freePort()
            val password = newPassword()
            coroutineScope {
                val process = launch {
                    val code = linux.run(
                        script(selection.agent, port, password),
                        extraBindings = bindings,
                        onLine = ::remember,
                    )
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
                            Agent.ClaudeCode, Agent.Codex -> {
                                awaitAnswer("http://127.0.0.1:$port/", null)
                                AgentState.Ready("http://127.0.0.1:$port/?t=$password", null)
                            }
                        }
                    }
                    if (state != null) {
                        _state.value = state
                        onStarted(selection.agent, SystemClock.elapsedRealtime() - startedAt)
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

    private suspend fun prepare(selection: Selection, phoneFiles: Boolean) = withContext(Dispatchers.IO) {
        val workspace = File(paths.userHome, LinuxPaths.GUEST_WORKSPACE.removePrefix("${LinuxPaths.GUEST_HOME}/"))
        workspace.mkdirs()
        val phoneRules = if (phoneFiles) PHONE_FILES_ON else PHONE_FILES_OFF
        File(workspace, "AGENTS.md").writeText(rules().trimEnd() + "\n\n" + phoneRules)
        GuestSetup.writeEnvironment(paths)
        when (selection.agent) {
            Agent.OpenCode -> writeOnce(".config/opencode/opencode.jsonc", OPENCODE_SETTINGS)
            Agent.DeepSeek -> writeOnce(".dsh/cordis.patch.yml", DSH_SETTINGS)
            // Claude Code does not read AGENTS.md: it gets the rules at its start.
            Agent.ClaudeCode, Agent.Codex -> Unit
        }
        if (selection.agent.terminal) {
            // Written on every start, so that an update of the app brings its terminal along.
            val folder = File(paths.rootfs, TERMINAL_DIR.removePrefix("/"))
            folder.mkdirs()
            TERMINAL_FILES.forEach { File(folder, it).writeBytes(asset("terminal/$it")) }
        }
    }

    /** Writes the agent's settings the first time; after that they are the user's to change. */
    private fun writeOnce(pathInHome: String, text: String) {
        val file = File(paths.userHome, pathInHome)
        if (file.exists()) return
        file.parentFile?.mkdirs()
        file.writeText(text)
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
        // Claude Code takes the whole system as its sandbox only when told that it is one: it runs as root here.
        Agent.ClaudeCode -> """
            export IS_SANDBOX=1 DISABLE_AUTOUPDATER=1
            cd ${LinuxPaths.GUEST_WORKSPACE}
            exec ${terminal(port, password)} claude --dangerously-skip-permissions --append-system-prompt "$(cat AGENTS.md)"
        """
        // Codex's own sandbox needs kernel features proot does not have; the app's Linux is the sandbox.
        Agent.Codex -> """
            cd ${LinuxPaths.GUEST_WORKSPACE}
            exec ${terminal(port, password)} codex --dangerously-bypass-approvals-and-sandbox
        """
    }.trimIndent()

    /** The command that shows a program in the terminal page; the program and its arguments follow it. */
    private fun terminal(port: Int, password: String) =
        "python3 $TERMINAL_DIR/server.py --port $port --token $password --root $TERMINAL_DIR --"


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

        /** The terminal page for agents without a web interface, inside Linux. */
        const val TERMINAL_DIR = "/opt/reanyphone-terminal"
        val TERMINAL_FILES = listOf(
            "server.py", "index.html", "client.js", "xterm.js", "xterm.css", "addon-fit.js", "addon-web-links.js",
        )

        /** DeepSeek Harness prints its address with a one-time sign-in token: `dsh web: http://…`. */
        val DSH_URL = Regex("""dsh web:\s*(https?://\S+)""")

        val PHONE_FILES_ON = """
            # The phone's files

            The user let you see the phone's shared storage: it is at `${LinuxPaths.GUEST_PHONE}` (Download, DCIM,
            Movies, Pictures, Music, Documents and the folders of other apps). These are the user's own files:
            read them freely, but change, move or delete them only when the user asks. Work on copies in
            `${LinuxPaths.GUEST_WORKSPACE}`, and save results the user wants on the phone into
            `${LinuxPaths.GUEST_PHONE}/Download` unless the user names another folder.
        """.trimIndent() + "\n"

        val PHONE_FILES_OFF = """
            # The phone's files

            You do not see the phone's own files (Download, DCIM, Movies…). If the user asks for them, tell them to
            turn on "Phone files" in the app's settings (the gear on its home screen), or to attach the files to
            the chat.
        """.trimIndent() + "\n"

        /**
         * DeepSeek Harness stops a shell command after 60 seconds, too short for video on a phone. A command may
         * now take 10 minutes, or up to an hour when the agent asks for it.
         */
        val DSH_SETTINGS = """
            # Written by ReAnyPhone. Your own changes are kept.
            - id: bash-sandbox
              config:
                timeoutMs: 600000
                maxTimeoutMs: 3600000
        """.trimIndent() + "\n"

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
