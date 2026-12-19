package io.github.deskezz_exe.reanyphone

import android.app.Application
import android.content.Context
import io.github.deskezz_exe.reanyphone.agent.AgentServer
import io.github.deskezz_exe.reanyphone.install.Installer
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.AppLanguage
import io.github.deskezz_exe.reanyphone.setup.AppSettings
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.PhoneFiles
import io.github.deskezz_exe.reanyphone.setup.SelectionStore
import io.github.deskezz_exe.reanyphone.files.Cleanup
import io.github.deskezz_exe.reanyphone.speech.SpeechModels
import io.github.deskezz_exe.reanyphone.speech.SpeechServer
import io.github.deskezz_exe.reanyphone.terminal.Programs
import io.github.deskezz_exe.reanyphone.terminal.TerminalSessions
import io.github.deskezz_exe.reanyphone.system.BackgroundJobs
import io.github.deskezz_exe.reanyphone.system.BackgroundWork
import io.github.deskezz_exe.reanyphone.update.AgentUpdates
import io.github.deskezz_exe.reanyphone.update.AppUpdates
import io.github.deskezz_exe.reanyphone.system.MemoryMonitor

/** Holds the parts of the app that live as long as its process: the installer, the agent and the rest. */
class ReAnyPhoneApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    /** Whether the last agent was started on opening; once per run of the app. */
    var warmedUp = false
    val paths by lazy { LinuxPaths.of(this) }
    val linux by lazy { LinuxEnvironment(paths) }
    val selections by lazy { SelectionStore(this) }
    val phoneFiles by lazy { PhoneFiles(this) }
    val settings by lazy { AppSettings(this) }
    val programs by lazy { Programs(this, paths) }
    val installer by lazy { Installer(paths, linux, EnvironmentManifest.load(this), programs) }
    val memoryMonitor by lazy { MemoryMonitor(this, paths) }
    val backgroundWork by lazy { BackgroundWork(this) }
    val jobs by lazy { BackgroundJobs(this) }
    val speechModels by lazy { SpeechModels(this, paths, linux, installer, settings, jobs) }
    val speechServer by lazy { SpeechServer(linux, paths, ::asset) }
    val cleanup by lazy { Cleanup(paths) }
    val appUpdates by lazy { AppUpdates(this, settings, jobs) }
    val agentUpdates by lazy { AgentUpdates(this, paths, linux, jobs) }
    val terminals by lazy {
        TerminalSessions(this, paths, linux, phoneFiles, jobs, asset = ::asset)
    }
    val agentChats by lazy { io.github.deskezz_exe.reanyphone.shell.AgentChats(paths, linux) }
    val agentTools by lazy { io.github.deskezz_exe.reanyphone.shell.AgentTools(paths, linux) }
    val agentServer by lazy {
        AgentServer(
            paths,
            linux,
            phoneFiles,
            rules = { assets.open("project-rules.md").bufferedReader().use { it.readText() } },
            asset = ::asset,
            onStarted = settings::setStartupMillis,
        )
    }

    /** A file the app brings along, for Linux. */
    private fun asset(name: String): ByteArray = assets.open(name).use { it.readBytes() }
}
