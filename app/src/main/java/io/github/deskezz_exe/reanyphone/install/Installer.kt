package io.github.deskezz_exe.reanyphone.install

import android.annotation.SuppressLint
import android.os.SystemClock
import android.util.Log
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.net.CorruptDownloadException
import io.github.deskezz_exe.reanyphone.net.Downloader
import io.github.deskezz_exe.reanyphone.net.Http
import io.github.deskezz_exe.reanyphone.net.HttpStatusException
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.Selection
import io.github.deskezz_exe.reanyphone.terminal.Programs
import io.github.deskezz_exe.reanyphone.update.NpmVersions
import io.github.deskezz_exe.reanyphone.update.Versions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException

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
    /** Told what the system brings, so that only the user's own programs show on the home screen. */
    private val programs: Programs,
) {
    private val running = Mutex()
    private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
    val state: StateFlow<InstallState> = _state.asStateFlow()

    val isRunning: Boolean get() = running.isLocked

    fun plan(selection: Selection) = InstallPlan(manifest, selection, paths, GuestSetup.installed(paths))

    private val _changes = MutableStateFlow(0)

    /** Counts changes to what is installed that happen without an installation, such as a removed agent. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private val _removing = MutableStateFlow<Set<Agent>>(emptySet())

    /** Agents being removed now. */
    val removing: StateFlow<Set<Agent>> = _removing.asStateFlow()

    /** Whether a system of this version is there, with or without agents. */
    fun hasSystem(): Boolean {
        val installed = GuestSetup.installed(paths) ?: return false
        return installed.version == manifest.version && EnvironmentManifest.BASE in installed.parts
    }

    /** Removes [agent] with its sign-in, settings and chats. It must not be running. */
    suspend fun remove(agent: Agent) {
        _removing.update { it + agent }
        try {
            running.withLock {
                withContext(Dispatchers.IO) {
                    val output = ArrayDeque<String>()
                    val code = linux.run(agent.removeScript()) {
                        if (output.size == MAX_OUTPUT_LINES) output.removeFirst()
                        output.addLast(it)
                    }
                    if (code != 0) throw IOException("exit code $code\n${output.joinToString("\n")}")
                    GuestSetup.installed(paths)?.let {
                        GuestSetup.writeInstalled(paths.rootfs, it.copy(parts = it.parts - agent.part))
                    }
                }
            }
        } finally {
            _removing.update { it - agent }
            _changes.update { it + 1 }
        }
    }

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
                val programsBefore = if (plan.replacesLinux) null else programs.systemCommands()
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
                            val installed = InstalledParts(manifest.version, plan.partsBeforeNpm)
                            if (plan.replacesLinux) {
                                GuestSetup.writeInstalled(paths.rootfsPartial, installed)
                                linux.finishReplacement()
                            } else if (plan.added.isNotEmpty()) {
                                GuestSetup.writeInstalled(paths.rootfs, installed)
                            }
                            GuestSetup.writeEnvironment(paths)
                            programs.recordSystem(programsBefore)
                            check(task.script)
                            show { it.copy(checked = true) }
                        }
                        is InstallTask.Refresh -> refresh(task.agent)
                        is InstallTask.FromNpm -> {
                            check(task.script)
                            // Counted as installed only once it starts.
                            val installed = GuestSetup.installed(paths) ?: InstalledParts(manifest.version, emptySet())
                            GuestSetup.writeInstalled(paths.rootfs, installed.copy(parts = installed.parts + task.part))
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
            // A file error's message is only the path; its type says what went wrong.
            val details = if (e is FileSystemException) e.toString() else e.message ?: e.toString()
            _state.value = InstallState.Failed(shown, reasonOf(e), details)
        }
    }

    private var lastShown = 0L

    /** Leaves only the files this plan needs. */
    private fun prepareDownloads(plan: InstallPlan) {
        paths.downloads.mkdirs()
        val wanted = plan.archives.flatMap { listOf(it, Http.partialOf(it)) }.toSet()
        paths.downloads.listFiles().orEmpty().filterNot { it in wanted }.forEach { it.delete() }
    }

    private val downloader = Downloader(::isDiskFull)

    /** Downloads every file of [task] and verifies it. [onProgress] gets the bytes so far, the speed and a lost connection. */
    private suspend fun download(task: InstallTask.Download, onProgress: (Long, Long?, Boolean) -> Unit) {
        var before = 0L
        task.files.forEach { (file, target) ->
            downloader.download(file.url, target, file.size, file.sha256) { received, rate, waiting ->
                onProgress(before + received, rate, waiting)
            }
            before += file.size
        }
    }

    private fun currentLength(task: InstallTask.Download) =
        task.files.sumOf { (file, target) -> downloader.currentLength(target, file.size) }

    private suspend fun check(script: String) {
        val output = ArrayDeque<String>()
        val code = linux.run(script) {
            if (output.size == MAX_OUTPUT_LINES) output.removeFirst()
            output.addLast(it)
        }
        if (code != 0) throw ToolCheckException("exit code $code\n${output.joinToString("\n")}")
    }

    /** The newest version of [agent] from npm, if it is newer than the archive's and starts; else nothing changes. */
    private suspend fun refresh(agent: Agent) {
        val latest = NpmVersions.latest(agent) ?: return
        val current = NpmVersions.installed(paths, agent)
        if (current != null && !Versions.isNewer(latest, current)) return
        try {
            check(agent.npmInstallScript(latest))
        } catch (e: IOException) {
            // The new version goes in next to the old one and replaces it only once it starts.
            Log.w(TAG, "Kept ${agent.id} $current: $latest did not install", e)
        }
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

    private class ToolCheckException(message: String) : IOException(message)

    private companion object {
        const val TAG = "Installer"
        const val SHOW_INTERVAL_MS = 250L
        const val DISK_FULL_BYTES = 64L * 1024 * 1024
        const val MAX_OUTPUT_LINES = 40
    }
}
