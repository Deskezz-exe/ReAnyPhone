package io.github.deskezz_exe.reanyphone

import android.app.Application
import io.github.deskezz_exe.reanyphone.agent.AgentServer
import io.github.deskezz_exe.reanyphone.install.Installer
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.AppSettings
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.PhoneFiles
import io.github.deskezz_exe.reanyphone.setup.SelectionStore
import io.github.deskezz_exe.reanyphone.system.BackgroundWork
import io.github.deskezz_exe.reanyphone.system.MemoryMonitor

/** Holds the parts of the app that live as long as its process: the installer and the agent. */
class ReAnyPhoneApp : Application() {
    val paths by lazy { LinuxPaths.of(this) }
    val linux by lazy { LinuxEnvironment(paths) }
    val selections by lazy { SelectionStore(this) }
    val phoneFiles by lazy { PhoneFiles(this) }
    val settings by lazy { AppSettings(this) }
    val installer by lazy { Installer(paths, linux, EnvironmentManifest.load(this)) }
    val memoryMonitor by lazy { MemoryMonitor(this, paths) }
    val backgroundWork by lazy { BackgroundWork(this) }
    val agentServer by lazy {
        AgentServer(paths, linux, phoneFiles) { assets.open("project-rules.md").bufferedReader().use { it.readText() } }
    }
}
