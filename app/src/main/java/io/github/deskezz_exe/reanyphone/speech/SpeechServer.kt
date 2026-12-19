package io.github.deskezz_exe.reanyphone.speech

import android.util.Log
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.SpeechEngine
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.UUID

/**
 * Turns the microphone's recordings into text with a server inside Linux. The server starts while the user
 * speaks and stops as soon as the text is ready, which gives its memory back; loading the model again takes
 * a moment only. A recording that is never sent still frees it after [UNUSED_MS].
 */
class SpeechServer(
    private val linux: LinuxEnvironment,
    private val paths: LinuxPaths,
    private val asset: (String) -> ByteArray,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var server: Running? = null
    private var idle: Job? = null

    private class Running(val model: SpeechModel, val port: Int, val process: Job, val log: ArrayDeque<String>)

    /** Starts the server for [model] ahead of time, for example while the user is still speaking. */
    fun warmUp(model: SpeechModel) {
        scope.launch {
            try {
                lock.withLock { ensure(model) }
            } catch (e: IOException) {
                Log.w(TAG, "Could not start the speech server", e)
            }
        }
    }

    /** Recognizes [wav], 16 kHz mono 16-bit, with [model]. */
    suspend fun transcribe(model: SpeechModel, wav: ByteArray): String = lock.withLock {
        val running = ensure(model)
        try {
            withContext(Dispatchers.IO) { request(running, wav) }
        } finally {
            stopNow()
        }
    }

    /** Stops the server now, for example when the recording was too short to send. */
    fun stop() {
        scope.launch { lock.withLock { stopNow() } }
    }

    private suspend fun ensure(model: SpeechModel): Running {
        idle?.cancel()
        server?.let { if (it.model == model && it.process.isActive) return it }
        stopNow()
        withContext(Dispatchers.IO) { SpeechScripts.install(paths, asset) }
        val port = freePort()
        val log = ArrayDeque<String>()
        val process = scope.launch {
            val code = linux.run(script(model, port)) { line ->
                synchronized(log) {
                    if (log.size == LOG_LINES) log.removeFirst()
                    log.addLast(line)
                }
            }
            synchronized(log) { log.addLast("exit code $code") }
        }
        val running = Running(model, port, process, log)
        server = running
        val ready = withTimeoutOrNull(START_TIMEOUT_MS) {
            while (process.isActive && !answers(port)) delay(POLL_MS)
            process.isActive
        }
        if (ready != true) {
            stopNow()
            throw IOException("The speech server did not start\n" + synchronized(log) { log.joinToString("\n") })
        }
        stopUnused()
        return running
    }

    private suspend fun stopNow() {
        idle?.cancel()
        server?.process?.let {
            it.cancel()
            it.join()
        }
        server = null
    }

    private fun stopUnused() {
        idle?.cancel()
        idle = scope.launch {
            delay(UNUSED_MS)
            lock.withLock {
                // This job is done waiting; stopping must not cancel it halfway.
                idle = null
                stopNow()
            }
        }
    }

    private fun script(model: SpeechModel, port: Int): String {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_THREADS)
        return when (model.engine) {
            // Whisper guesses the language of each recording.
            SpeechEngine.Whisper ->
                "exec whisper-server -m '${model.guestPath}' --host 127.0.0.1 --port $port -t $threads -l auto"
            SpeechEngine.GigaAM ->
                "exec /opt/speech/bin/gigaam-server --model '${model.guestPath}' --port $port --threads $threads"
        }
    }

    private fun answers(port: Int): Boolean = try {
        val connection = URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 1_000
            connection.readTimeout = 2_000
            connection.responseCode
            true
        } finally {
            connection.disconnect()
        }
    } catch (_: IOException) {
        false
    }

    private fun request(server: Running, wav: ByteArray): String {
        val connection = URL("http://127.0.0.1:${server.port}/inference").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = REQUEST_TIMEOUT_MS
            connection.requestMethod = "POST"
            connection.doOutput = true
            when (server.model.engine) {
                SpeechEngine.GigaAM -> {
                    connection.setRequestProperty("Content-Type", "audio/wav")
                    connection.setFixedLengthStreamingMode(wav.size)
                    connection.outputStream.use { it.write(wav) }
                }
                SpeechEngine.Whisper -> {
                    val boundary = "----ReAnyPhone" + UUID.randomUUID().toString().replace("-", "")
                    connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                    connection.outputStream.use { out ->
                        fun field(name: String, value: String) = out.write(
                            "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray(),
                        )
                        field("response_format", "json")
                        field("temperature", "0.0")
                        out.write(
                            ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n" +
                                "Content-Type: audio/wav\r\n\r\n").toByteArray(),
                        )
                        out.write(wav)
                        out.write("\r\n--$boundary--\r\n".toByteArray())
                    }
                }
            }
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("Speech server answered $code: $body")
            val text = Json.parseToJsonElement(body).jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
            return clean(text)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun freePort(): Int = withContext(Dispatchers.IO) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    }

    companion object {
        private const val TAG = "SpeechServer"
        /** Longer than the longest recording, so that the server waits for it. */
        private const val UNUSED_MS = 6 * 60 * 1000L
        private const val START_TIMEOUT_MS = 120_000L
        private const val REQUEST_TIMEOUT_MS = 300_000
        private const val POLL_MS = 300L
        private const val LOG_LINES = 40
        private const val MAX_THREADS = 4

        /** Whisper marks silence and sounds in brackets, such as `[BLANK_AUDIO]` or `(music)`. */
        private val MARKS = Regex("""\[[^\]]*]|\([^)]*\)""")

        fun clean(text: String) = text.replace(MARKS, " ").replace(Regex("""\s+"""), " ").trim()
    }
}
