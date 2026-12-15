package io.github.deskezz_exe.reanyphone

import android.app.Application
import io.github.deskezz_exe.reanyphone.agent.AgentServer
import io.github.deskezz_exe.reanyphone.install.Installer
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.SelectionStore

/** Holds the parts of the app that live as long as its process: the installer and the agent. */
class ReAnyPhoneApp : Application() {
    val paths by lazy { LinuxPaths.of(this) }
    val linux by lazy { LinuxEnvironment(paths) }
    val selections by lazy { SelectionStore(this) }
    val installer by lazy { Installer(paths, linux, EnvironmentManifest.load(this)) }
    val agentServer by lazy {
        AgentServer(paths, linux) { assets.open("project-rules.md").bufferedReader().use { it.readText() } }
    }
}
