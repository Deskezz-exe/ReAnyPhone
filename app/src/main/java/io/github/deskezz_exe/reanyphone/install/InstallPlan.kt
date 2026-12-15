package io.github.deskezz_exe.reanyphone.install

import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.Selection
import java.io.File

/** Text of a step for the screen: a string resource and the value it may take. */
data class StepLabel(@StringRes val text: Int, val argument: String? = null)

sealed interface InstallTask {
    val label: StepLabel

    /** Downloads [url] into [target] and checks it against [sha256]. */
    data class Download(
        override val label: StepLabel,
        val url: String,
        val size: Long,
        val sha256: String,
        val target: File,
    ) : InstallTask

    /** Unpacks [archive] into the new system. */
    data class Unpack(override val label: StepLabel, val part: String, val archive: File, val entries: Int) :
        InstallTask

    /** Starts the installed programs once. */
    data class Check(override val label: StepLabel, val script: String) : InstallTask
}

/** Everything that has to happen for [selection] to work, given what is on the device already. */
class InstallPlan(
    val manifest: EnvironmentManifest,
    val selection: Selection,
    paths: LinuxPaths,
    installed: InstalledParts?,
) {
    /** Parts of the environment the selection needs, base first. */
    val parts: List<String> = buildList {
        add(EnvironmentManifest.BASE)
        add(selection.agent.part)
        if (selection.whisper != null) add(EnvironmentManifest.WHISPER)
    }

    /** The whole system is unpacked again unless the installed one is this version with these parts. */
    val replacesLinux: Boolean =
        installed == null || installed.version != manifest.version || !installed.parts.containsAll(parts)

    private val model = selection.whisper?.takeUnless { File(paths.whisperModels, it.file).isFile }

    val tasks: List<InstallTask> = buildList {
        if (replacesLinux) {
            parts.forEach { name ->
                val part = manifest.part(name)
                add(InstallTask.Download(downloadLabel(name), part.url, part.size, part.sha256, archiveOf(paths, name)))
            }
        }
        model?.let {
            add(
                InstallTask.Download(
                    StepLabel(R.string.step_download_model, it.title),
                    it.url,
                    it.size,
                    it.sha256,
                    File(paths.whisperModels, it.file),
                ),
            )
        }
        if (replacesLinux) {
            parts.forEach { name ->
                add(InstallTask.Unpack(unpackLabel(name), name, archiveOf(paths, name), manifest.part(name).entries))
            }
        }
        add(InstallTask.Check(StepLabel(R.string.step_check), checkScript()))
    }

    /** Bytes still to download, with the whole of anything partly downloaded. */
    val downloadSize: Long = tasks.filterIsInstance<InstallTask.Download>().sumOf { it.size }

    /** Free space the installation needs: downloads, the unpacked system and some room to work. */
    val requiredSpace: Long =
        downloadSize + (if (replacesLinux) parts.sumOf { manifest.part(it).unpackedSize } else 0L) + MARGIN

    /** Archives this plan downloads; anything else in the download folder is left over. */
    val archives: Set<File> = tasks.filterIsInstance<InstallTask.Download>().map { it.target }
        .filter { it.parentFile == paths.downloads }.toSet()

    private fun archiveOf(paths: LinuxPaths, name: String) =
        File(paths.downloads, "$name-${manifest.version}.tar.gz")

    private fun downloadLabel(part: String) = when (part) {
        EnvironmentManifest.BASE -> StepLabel(R.string.step_download_base)
        EnvironmentManifest.WHISPER -> StepLabel(R.string.step_download_whisper)
        else -> StepLabel(R.string.step_download_agent, selection.agent.title)
    }

    private fun unpackLabel(part: String) = when (part) {
        EnvironmentManifest.BASE -> StepLabel(R.string.step_unpack_base)
        EnvironmentManifest.WHISPER -> StepLabel(R.string.step_unpack_whisper)
        else -> StepLabel(R.string.step_unpack_agent, selection.agent.title)
    }

    /** A program that does not start here would fail later, in the middle of the user's task. */
    private fun checkScript() = buildList {
        add("node --version")
        add("bun --version")
        add("python3 --version")
        add("ffmpeg -hide_banner -version | head -n 1")
        add(selection.agent.versionCommand)
        if (selection.whisper != null) add("whisper-cli --help > /dev/null")
    }.joinToString(" && ")

    private companion object {
        const val MARGIN = 300L * 1024 * 1024
    }
}
