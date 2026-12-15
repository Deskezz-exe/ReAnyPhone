package io.github.deskezz_exe.reanyphone.install

import android.annotation.SuppressLint
import android.os.SystemClock
import android.util.Log
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.net.Http
import io.github.deskezz_exe.reanyphone.net.HttpStatusException
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.Selection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Downloads, verifies, unpacks and checks what a [Selection] needs.
 *
 * Downloads are kept on disk until everything works, so after a lost connection or a killed app
 * [install] goes on from there: a download continues at the same byte, unpacking starts over.
 */
class Installer(
    private val paths: LinuxPaths,
    private val linux: LinuxEnvironment,
    val manifest: EnvironmentManifest,
) {
    private val running = Mutex()
    private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
    val state: StateFlow<InstallState> = _state.asStateFlow()

    val isRunning: Boolean get() = running.isLocked

    fun plan(selection: Selection) = InstallPlan(manifest, selection, paths, GuestSetup.installed(paths))

    /** Agents ready to start: unpacked into a system of this version. */
    fun installedAgents(): Set<Agent> {
        val installed = GuestSetup.installed(paths) ?: return emptySet()
        if (installed.version != manifest.version) return emptySet()
        return Agent.entries.filterTo(mutableSetOf()) { it.part in installed.parts }
    }

    /** Bytes of downloads that an earlier, interrupted attempt left behind. */
    fun alreadyDownloaded(plan: InstallPlan): Long =
        plan.tasks.filterIsInstance<InstallTask.Download>().sumOf(::currentLength)

    /** Forgets a finished or failed attempt, so that the first screen shows again. */
    fun reset() {
        if (!running.isLocked) _state.value = InstallState.Idle
    }

    /** Installs what [selection] needs. A cancelled attempt may still be winding down; this one waits for it. */
    suspend fun install(selection: Selection) = running.withLock { runInstallation(selection) }

    private suspend fun runInstallation(selection: Selection) {
        val plan = plan(selection)
        val statuses = MutableList(plan.tasks.size) { StepStatus.Pending }
        val downloaded = LongArray(plan.tasks.size) { index ->
            (plan.tasks[index] as? InstallTask.Download)?.let(::currentLength) ?: 0
        }
        var progress = InstallProgress(
            steps = emptyList(),
            downloaded = downloaded.sum(),
            toDownload = plan.downloadSize,
            unpacked = 0,
            toUnpack = plan.tasks.filterIsInstance<InstallTask.Unpack>().sumOf { it.entries },
            checked = false,
        )

        fun show(force: Boolean = false, change: (InstallProgress) -> InstallProgress = { it }) {
            progress = change(progress)
            val now = SystemClock.elapsedRealtime()
            if (!force && now - lastShown < SHOW_INTERVAL_MS) return
            lastShown = now
            _state.value = InstallState.Running(
                progress.copy(steps = plan.tasks.mapIndexed { i, task -> StepView(task.label, statuses[i]) }),
            )
        }

        var current = 0
        try {
            withContext(Dispatchers.IO) {
                prepareDownloads(plan)
                if (plan.replacesLinux) linux.beginReplacement()
                var unpackedBefore = 0
                plan.tasks.forEachIndexed { index, task ->
                    current = index
                    statuses[index] = StepStatus.Running
                    show(force = true)
                    when (task) {
                        is InstallTask.Download -> download(task) { received, rate, waiting ->
                            downloaded[index] = received
                            show(force = waiting) {
                                it.copy(
                                    downloaded = downloaded.sum(),
                                    bytesPerSecond = if (waiting) null else rate ?: it.bytesPerSecond,
                                    waitingForNetwork = waiting,
                                )
                            }
                        }
                        is InstallTask.Unpack -> {
                            val onEntry = { done: Int ->
                                show { it.copy(unpacked = unpackedBefore + done, bytesPerSecond = null) }
                            }
                            // A part added to a working system goes straight in: it has its own folder there.
                            if (plan.replacesLinux) {
                                linux.unpackIntoReplacement(task.archive, onEntry)
                            } else {
                                linux.unpackIntoInstalled(task.archive, onEntry)
                            }
                            unpackedBefore += task.entries
                        }
                        is InstallTask.Check -> {
                            val installed = InstalledParts(manifest.version, plan.parts.toSet())
                            if (plan.replacesLinux) {
                                GuestSetup.writeInstalled(paths.rootfsPartial, installed)
                                linux.finishReplacement()
                            } else if (plan.added.isNotEmpty()) {
                                GuestSetup.writeInstalled(paths.rootfs, installed)
                            }
                            GuestSetup.writeEnvironment(paths, selection)
                            check(task.script)
                            show { it.copy(checked = true) }
                        }
                    }
                    statuses[index] = StepStatus.Done
                    show(force = true)
                }
                plan.archives.forEach(File::delete)
            }
            _state.value = InstallState.Installed
        } catch (e: CancellationException) {
            _state.value = InstallState.Idle
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Installation failed at ${plan.tasks[current].label}", e)
            statuses[current] = StepStatus.Failed
            show(force = true)
            val shown = (_state.value as? InstallState.Running)?.progress ?: progress
            _state.value = InstallState.Failed(shown, reasonOf(e), e.message ?: e.toString())
        }
    }

    private var lastShown = 0L

    /** Leaves only the files this plan needs. */
    private fun prepareDownloads(plan: InstallPlan) {
        paths.downloads.mkdirs()
        val wanted = plan.archives.flatMap { listOf(it, Http.partialOf(it)) }.toSet()
        paths.downloads.listFiles().orEmpty().filterNot { it in wanted }.forEach { it.delete() }
        paths.whisperModels.mkdirs()
    }

    /** Downloads [task] and verifies it. [onProgress] gets the bytes so far, the speed and a lost connection. */
    private suspend fun download(task: InstallTask.Download, onProgress: (Long, Long?, Boolean) -> Unit) {
        if (task.target.length() != task.size) {
            val speed = SpeedMeter()
            var failuresInARow = 0
            while (true) {
                val before = currentLength(task)
                try {
                    Http.downloadResumable(task.url, task.target, task.size) { received ->
                        onProgress(received, speed.add(SystemClock.elapsedRealtime(), received), false)
                    }
                    break
                } catch (e: IOException) {
                    if (e is HttpStatusException && e.code in 400..499 && e.code !in RETRIED_CODES) throw e
                    if (isDiskFull()) throw e
                    Log.i(TAG, "Download interrupted: $e")
                    val now = currentLength(task)
                    failuresInARow = if (now > before) 0 else failuresInARow + 1
                    // Waits for the connection as long as it takes; the user can stop the installation.
                    onProgress(now, null, true)
                    speed.reset()
                    delay(RETRY_DELAYS_MS[failuresInARow.coerceAtMost(RETRY_DELAYS_MS.lastIndex)])
                }
            }
        }
        verify(task)
    }

    private fun currentLength(task: InstallTask.Download) =
        maxOf(task.target.length(), Http.partialOf(task.target).length()).coerceAtMost(task.size)

    private suspend fun verify(task: InstallTask.Download) = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        task.target.inputStream().use { input ->
            while (true) {
                ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        if (sha256 != task.sha256) {
            task.target.delete()
            throw CorruptDownloadException("${task.target.name}: SHA-256 is $sha256, expected ${task.sha256}")
        }
    }

    private suspend fun check(script: String) {
        val output = ArrayDeque<String>()
        val code = linux.run(script) {
            if (output.size == MAX_OUTPUT_LINES) output.removeFirst()
            output.addLast(it)
        }
        if (code != 0) throw ToolCheckException("exit code $code\n${output.joinToString("\n")}")
    }

    private fun reasonOf(e: Exception) = when {
        e is CorruptDownloadException -> InstallFailure.Corrupt
        e is ToolCheckException -> InstallFailure.ToolsDoNotStart
        e is HttpStatusException -> InstallFailure.Unavailable
        e is IOException && isDiskFull() -> InstallFailure.NoSpace
        else -> InstallFailure.Unknown
    }

    @SuppressLint("UsableSpace") // The question is whether the last write could have run out of space.
    private fun isDiskFull() = paths.home.usableSpace < DISK_FULL_BYTES

    private class CorruptDownloadException(message: String) : IOException(message)
    private class ToolCheckException(message: String) : IOException(message)

    private companion object {
        const val TAG = "Installer"
        const val SHOW_INTERVAL_MS = 250L
        const val DISK_FULL_BYTES = 64L * 1024 * 1024
        const val MAX_OUTPUT_LINES = 40
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 10_000, 15_000)

        /** Request timeout and too many requests are worth another try, unlike other client errors. */
        val RETRIED_CODES = setOf(408, 429)
    }
}
