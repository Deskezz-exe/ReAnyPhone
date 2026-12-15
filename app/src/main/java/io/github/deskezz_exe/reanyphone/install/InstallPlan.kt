package io.github.deskezz_exe.reanyphone.install

import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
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
    /**
     * Parts of the environment to have after the installation, base first: what the selection needs and
     * whatever is installed already, such as the other agent.
     */
    val parts: List<String> = buildList {
        add(EnvironmentManifest.BASE)
        add(selection.agent.part)
        if (selection.whisper != null) add(EnvironmentManifest.WHISPER)
        installed?.parts.orEmpty().filter { it in manifest.parts }.sorted().forEach { if (it !in this) add(it) }
    }

    /** The whole system is unpacked again when there is none of this version yet. */
    val replacesLinux: Boolean =
        installed == null || installed.version != manifest.version || EnvironmentManifest.BASE !in installed.parts

    /** Parts to download and unpack: all of them for a new system, otherwise only the missing ones. */
    val added: List<String> = if (replacesLinux) parts else parts - installed?.parts.orEmpty()

    private val model = selection.whisper?.takeUnless { File(paths.whisperModels, it.file).isFile }

    val tasks: List<InstallTask> = buildList {
        added.forEach { name ->
            val part = manifest.part(name)
            add(InstallTask.Download(downloadLabel(name), part.url, part.size, part.sha256, archiveOf(paths, name)))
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
        added.forEach { name ->
            add(InstallTask.Unpack(unpackLabel(name), name, archiveOf(paths, name), manifest.part(name).entries))
        }
        add(InstallTask.Check(StepLabel(R.string.step_check), checkScript()))
    }

    /** Bytes still to download, with the whole of anything partly downloaded. */
    val downloadSize: Long = tasks.filterIsInstance<InstallTask.Download>().sumOf { it.size }

    /** Free space the installation needs: downloads, the unpacked system and some room to work. */
    val requiredSpace: Long =
        downloadSize + added.sumOf { manifest.part(it).unpackedSize } + MARGIN

    /** Archives this plan downloads; anything else in the download folder is left over. */
    val archives: Set<File> = tasks.filterIsInstance<InstallTask.Download>().map { it.target }
        .filter { it.parentFile == paths.downloads }.toSet()

    private fun archiveOf(paths: LinuxPaths, name: String) =
        File(paths.downloads, "$name-${manifest.version}.tar.gz")

    private fun downloadLabel(part: String) = when (part) {
        EnvironmentManifest.BASE -> StepLabel(R.string.step_download_base)
        EnvironmentManifest.WHISPER -> StepLabel(R.string.step_download_whisper)
        else -> StepLabel(R.string.step_download_agent, agentTitle(part))
    }

    private fun unpackLabel(part: String) = when (part) {
        EnvironmentManifest.BASE -> StepLabel(R.string.step_unpack_base)
        EnvironmentManifest.WHISPER -> StepLabel(R.string.step_unpack_whisper)
        else -> StepLabel(R.string.step_unpack_agent, agentTitle(part))
    }

    private fun agentTitle(part: String) = Agent.entries.firstOrNull { it.part == part }?.title ?: part

    /** A program that does not start here would fail later, in the middle of the user's task. */
    private fun checkScript() = buildList {
        add("node --version")
        add("bun --version")
        add("python3 --version")
        add("ffmpeg -hide_banner -version | head -n 1")
        Agent.entries.filter { it.part in parts }.forEach { add(it.versionCommand) }
        if (EnvironmentManifest.WHISPER in parts) add("whisper-cli --help > /dev/null")
    }.joinToString(" && ")

    private companion object {
        const val MARGIN = 300L * 1024 * 1024
    }
}
