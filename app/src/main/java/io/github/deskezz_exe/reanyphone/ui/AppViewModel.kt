package io.github.deskezz_exe.reanyphone.ui

import android.app.Application
import android.os.storage.StorageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.deskezz_exe.reanyphone.ReAnyPhoneApp
import io.github.deskezz_exe.reanyphone.agent.AgentService
import io.github.deskezz_exe.reanyphone.install.InstallPlan
import io.github.deskezz_exe.reanyphone.install.InstallService
import io.github.deskezz_exe.reanyphone.install.InstallState
import io.github.deskezz_exe.reanyphone.setup.Selection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

sealed interface Screen {
    data object Loading : Screen
    data object Setup : Screen
    data object Install : Screen
    data class Agent(val selection: Selection) : Screen
}

/** Decides which screen to show: the first-launch choice, the installation or the agent. */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ReAnyPhoneApp
    val installer = app.installer
    val agentServer = app.agentServer

    /** Set when the user starts an installation, before the service reports on it. */
    private val requested = MutableStateFlow(false)

    val screen: StateFlow<Screen> = combine(installer.state, requested) { state, requested ->
        when {
            state is InstallState.Running || state is InstallState.Failed -> Screen.Install
            requested && state is InstallState.Idle -> Screen.Install
            else -> {
                val selection = app.selections.load()
                if (selection != null && installer.isInstalled(selection)) Screen.Agent(selection) else Screen.Setup
            }
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.Eagerly, Screen.Loading)

    val lastSelection: Selection? get() = app.selections.load()

    fun plan(selection: Selection): InstallPlan = installer.plan(selection)

    fun alreadyDownloaded(plan: InstallPlan): Long = installer.alreadyDownloaded(plan)

    /** Free space for the app, counting caches Android would clear to make room. */
    fun freeSpace(): Long {
        val storage = app.getSystemService(StorageManager::class.java)
        return storage.getAllocatableBytes(storage.getUuidForPath(app.filesDir))
    }

    fun install(selection: Selection) {
        app.selections.save(selection)
        installer.reset()
        requested.value = true
        InstallService.start(app)
    }

    fun cancelInstall() {
        requested.value = false
        InstallService.stop(app)
        installer.reset()
    }

    fun retryInstall() {
        app.selections.load()?.let(::install)
    }

    fun backToSetup() {
        requested.value = false
        installer.reset()
    }

    fun startAgent() = AgentService.start(app)
}
