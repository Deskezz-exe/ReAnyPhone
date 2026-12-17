package io.github.deskezz_exe.reanyphone.speech

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.install.GuestSetup
import io.github.deskezz_exe.reanyphone.install.InstalledParts
import io.github.deskezz_exe.reanyphone.install.Installer
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.net.Downloader
import io.github.deskezz_exe.reanyphone.net.Http
import io.github.deskezz_exe.reanyphone.setup.AppSettings
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.EnvironmentPart
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import io.github.deskezz_exe.reanyphone.system.BackgroundJobs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface ModelStatus {
    data object Absent : ModelStatus

    /** [waiting] while the network is gone; the download goes on by itself when it is back. */
    data class Downloading(val downloaded: Long, val total: Long, val waiting: Boolean) : ModelStatus {
        val fraction get() = if (total > 0) downloaded.toFloat() / total else 0f
    }

    data object Installed : ModelStatus
    data class Failed(val message: String) : ModelStatus
}

/**
 * Downloads and removes the speech models the user picks on the home screen, and the programs that run them
 * when Linux has none yet. The model the microphone uses is [active].
 */
class SpeechModels(
    private val context: Context,
    private val paths: LinuxPaths,
    private val linux: LinuxEnvironment,
    private val installer: Installer,
    private val settings: AppSettings,
    private val jobs: BackgroundJobs,
) {
    private val downloader = Downloader(::isDiskFull)
    private val _status = MutableStateFlow(SpeechModel.entries.associateWith { ModelStatus.Absent as ModelStatus })
    val status: StateFlow<Map<SpeechModel, ModelStatus>> = _status.asStateFlow()

    private val _active = MutableStateFlow<SpeechModel?>(null)

    /** The model the microphone uses: the one the user picked, or else the first one there is. */
    val active: StateFlow<SpeechModel?> = _active.asStateFlow()

    /** Reads again what is on disk, for example after an installation or a cleanup. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        _status.update { current ->
            current.mapValues { (model, status) ->
                when {
                    jobs.isRunning(jobId(model)) -> status
                    model.isInstalled(paths) -> ModelStatus.Installed
                    status is ModelStatus.Failed -> status
                    else -> ModelStatus.Absent
                }
            }
        }
        updateActive()
    }

    fun select(model: SpeechModel) {
        settings.setSpeechModel(model.id)
        updateActive()
    }

    fun download(model: SpeechModel) {
        jobs.launch(jobId(model), context.getString(R.string.speech_downloading, model.title)) { progress ->
            set(model, ModelStatus.Downloading(0, model.size, waiting = false))
            try {
                withContext(Dispatchers.IO) { fetch(model, progress) }
                set(model, ModelStatus.Installed)
                if (settings.speechModel.value == null) settings.setSpeechModel(model.id)
                updateActive()
            } catch (e: CancellationException) {
                set(model, if (model.isInstalled(paths)) ModelStatus.Installed else ModelStatus.Absent)
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not download ${model.id}", e)
                set(model, ModelStatus.Failed(e.message ?: e.toString()))
            }
        }
    }

    fun cancel(model: SpeechModel) = jobs.cancel(jobId(model))

    /** Deletes [model]'s files, the unfinished ones too. */
    suspend fun delete(model: SpeechModel) {
        cancel(model)
        withContext(Dispatchers.IO) {
            model.files.forEach { file ->
                val target = model.target(paths, file)
                target.delete()
                Http.partialOf(target).delete()
            }
        }
        set(model, ModelStatus.Absent)
        updateActive()
    }

    private suspend fun fetch(model: SpeechModel, progress: (Float?) -> Unit) {
        val runtime = runtimeToAdd()
        val files = model.files.filter { model.target(paths, it).length() != it.size }
        val total = (runtime?.size ?: 0) + files.sumOf { it.size }
        var before = 0L
        val report = { received: Long, waiting: Boolean ->
            set(model, ModelStatus.Downloading(before + received, total, waiting))
            progress(if (total > 0) (before + received).toFloat() / total else null)
        }
        if (runtime != null) {
            val archive = File(paths.downloads, "${EnvironmentManifest.WHISPER}-${installer.manifest.version}.tar.gz")
            downloader.download(runtime.url, archive, runtime.size, runtime.sha256) { r, _, w -> report(r, w) }
            before += runtime.size
            addRuntime(archive)
        }
        files.forEach { file ->
            downloader.download(file.url, model.target(paths, file), file.size, file.sha256) { r, _, w -> report(r, w) }
            before += file.size
        }
    }

    /** The speech programs' part of Linux if it is not installed yet, or null. */
    private fun runtimeToAdd(): EnvironmentPart? {
        val installed = GuestSetup.installed(paths) ?: throw IOException("Linux is not installed")
        if (installer.isRunning) throw IOException("Linux is being installed")
        if (installed.version != installer.manifest.version) throw IOException("Linux is not up to date")
        if (EnvironmentManifest.WHISPER in installed.parts) return null
        return installer.manifest.part(EnvironmentManifest.WHISPER)
    }

    private suspend fun addRuntime(archive: File) {
        linux.unpackIntoInstalled(archive) {}
        val installed = GuestSetup.installed(paths) ?: throw IOException("Linux is not installed")
        GuestSetup.writeInstalled(paths.rootfs, InstalledParts(installed.version, installed.parts + EnvironmentManifest.WHISPER))
        GuestSetup.writeEnvironment(paths)
        archive.delete()
    }

    private fun set(model: SpeechModel, status: ModelStatus) = _status.update { it + (model to status) }

    private fun updateActive() {
        val installed = SpeechModel.entries.filter { _status.value[it] == ModelStatus.Installed }
        val wanted = SpeechModel.byId(settings.speechModel.value)
        _active.value = wanted?.takeIf { it in installed } ?: installed.firstOrNull()
    }

    @SuppressLint("UsableSpace") // The question is whether the last write could have run out of space.
    private fun isDiskFull() = paths.home.usableSpace < 64L * 1024 * 1024

    private fun jobId(model: SpeechModel) = "model:${model.id}"

    private companion object {
        const val TAG = "SpeechModels"
    }
}
