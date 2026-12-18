package io.github.deskezz_exe.reanyphone.install

import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.RemoteFile
import io.github.deskezz_exe.reanyphone.setup.Selection
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import java.io.File

/** Text of a step for the screen: a string resource and the value it may take. */
data class StepLabel(@StringRes val text: Int, val argument: String? = null)

sealed interface InstallTask {
    val label: StepLabel

    /** Downloads [files], each into its target, and checks them against their checksums. */
    data class Download(override val label: StepLabel, val files: List<Pair<RemoteFile, File>>) : InstallTask {
        val size: Long get() = files.sumOf { it.first.size }
    }

    /** Unpacks [archive] into the new system. */
    data class Unpack(override val label: StepLabel, val part: String, val archive: File, val entries: Int) :
        InstallTask

    /** Starts the installed programs once. */
    data class Check(override val label: StepLabel, val script: String) : InstallTask

    /**
     * Puts the newest version of [agent] from npm in place of the one its archive brought, if npm has a newer
     * one. The archive's version stays when npm cannot be reached or the new one does not start.
     */
    data class Refresh(override val label: StepLabel, val agent: Agent) : InstallTask

    /** Installs the agent of [part] from npm inside the installed system, which [script] does and checks. */
    data class FromNpm(override val label: StepLabel, val part: String, val script: String) : InstallTask
}

/** Everything that has to happen for [selection] to work, given what is on the device already. */
class InstallPlan(
    val manifest: EnvironmentManifest,
    val selection: Selection,
    paths: LinuxPaths,
    installed: InstalledParts?,
) {
    /** The whole system is unpacked again when there is none of this version yet. */
    val replacesLinux: Boolean =
        installed == null || installed.version != manifest.version || EnvironmentManifest.BASE !in installed.parts

    /**
     * Parts of the environment to have after the installation, base first. A new system gets what the user
     * chose, and the speech programs if a model is on the device already; an agent added to the system of
     * this version keeps what is there, such as the other agent.
     */
    val parts: List<String> = buildList {
        add(EnvironmentManifest.BASE)
        add(selection.agent.part)
        if (selection.speech.isNotEmpty() || SpeechModel.entries.any { it.isInstalled(paths) }) {
            add(EnvironmentManifest.WHISPER)
        }
        if (!replacesLinux) {
            installed?.parts.orEmpty().filter { it in manifest.parts || Agent.fromNpmPart(it) != null }.sorted()
                .forEach { if (it !in this) add(it) }
        }
    }

    /** Parts to install: all of them for a new system, otherwise only the missing ones. */
    val added: List<String> = if (replacesLinux) parts else parts - installed?.parts.orEmpty()

    /** Agents to install from npm once the system is in place; the rest of [added] comes as archives. */
    private val fromNpm: List<Agent> = added.mapNotNull(Agent::fromNpmPart)
    private val archived: List<String> = added.filter { Agent.fromNpmPart(it) == null }

    /** The parts the system has once the archives are in, before anything comes from npm. */
    val partsBeforeNpm: Set<String> = (parts - fromNpm.map { it.part }.toSet()).toSet()

    /** Speech models still to download; one that is there already stays as it is. */
    private val models = selection.speech.sortedBy { it.ordinal }.filterNot { it.isInstalled(paths) }

    val tasks: List<InstallTask> = buildList {
        archived.forEach { name ->
            val part = manifest.part(name)
            val file = RemoteFile(name, part.size, part.sha256, part.url)
            add(InstallTask.Download(downloadLabel(name), listOf(file to archiveOf(paths, name))))
        }
        models.forEach { model ->
            val files = model.files.map { it to model.target(paths, it) }
            add(InstallTask.Download(StepLabel(R.string.step_download_model, model.title), files))
        }
        archived.forEach { name ->
            add(InstallTask.Unpack(unpackLabel(name), name, archiveOf(paths, name), manifest.part(name).entries))
        }
        add(InstallTask.Check(StepLabel(R.string.step_check), checkScript()))
        archived.mapNotNull { name -> Agent.entries.firstOrNull { !it.fromNpm && it.part == name } }.forEach { agent ->
            add(InstallTask.Refresh(StepLabel(R.string.step_refresh_agent, agent.title), agent))
        }
        fromNpm.forEach { agent ->
            add(InstallTask.FromNpm(StepLabel(R.string.step_install_npm_agent, agent.title), agent.part, agent.npmInstallScript()))
        }
    }

    /** Bytes still to download, with the whole of anything partly downloaded. */
    val downloadSize: Long = tasks.filterIsInstance<InstallTask.Download>().sumOf { it.size }

    /** About how much the installation downloads in all, with what npm will bring. */
    val totalDownload: Long = downloadSize + fromNpm.sumOf { it.npmDownload }

    /** Free space the installation needs: downloads, the unpacked system and some room to work. */
    val requiredSpace: Long =
        totalDownload + archived.sumOf { manifest.part(it).unpackedSize } + fromNpm.sumOf { it.npmUnpacked } + MARGIN

    /** Archives this plan downloads; anything else in the download folder is left over. */
    val archives: Set<File> = tasks.filterIsInstance<InstallTask.Download>().flatMap { it.files.map { f -> f.second } }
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
        // An agent from npm checks itself as it is installed.
        Agent.entries.filter { it.part in partsBeforeNpm && !it.fromNpm }.forEach { add(it.versionCommand) }
        if (EnvironmentManifest.WHISPER in parts) add("whisper-cli --help > /dev/null && gigaam --help > /dev/null")
    }.joinToString(" && ")

    private companion object {
        const val MARGIN = 300L * 1024 * 1024
    }
}
