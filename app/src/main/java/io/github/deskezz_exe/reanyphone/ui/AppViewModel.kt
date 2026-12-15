package io.github.deskezz_exe.reanyphone.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.storage.StorageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.deskezz_exe.reanyphone.ReAnyPhoneApp
import io.github.deskezz_exe.reanyphone.agent.AgentService
import io.github.deskezz_exe.reanyphone.install.InstallPlan
import io.github.deskezz_exe.reanyphone.install.InstallService
import io.github.deskezz_exe.reanyphone.install.InstallState
import io.github.deskezz_exe.reanyphone.setup.Selection
import io.github.deskezz_exe.reanyphone.system.AppProcess
import io.github.deskezz_exe.reanyphone.system.MemorySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

    fun restartAgent() = AgentService.restart(app)

    private val monitor = app.memoryMonitor
    val backgroundWork = app.backgroundWork

    /** The phone's memory and the app's processes, looked at every few seconds while a screen shows them. */
    val memory: StateFlow<MemorySnapshot?> = flow {
        while (true) {
            emit(monitor.read())
            delay(MEMORY_POLL_MS)
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), null)

    fun stopProcess(process: AppProcess) {
        viewModelScope.launch { monitor.stop(process.family) }
    }

    private val phoneFiles = app.phoneFiles
    private val _phoneFilesOn = MutableStateFlow(phoneFiles.enabled)

    /** Whether the agent sees the phone's files: the user wants it and Android allows it. */
    val phoneFilesOn: StateFlow<Boolean> = _phoneFilesOn

    val phoneFilesAllowedByAndroid: Boolean get() = phoneFiles.allowedByAndroid

    /** The system pages that give the permission, or nothing where Android asks in a dialog instead. */
    fun phoneFilesPermissionIntents(): List<Intent> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            listOf(phoneFiles.permissionIntent(), phoneFiles.permissionListIntent())
        } else {
            emptyList()
        }

    /** Turns the agent's access to the phone's files on or off; the agent restarts to see the change. */
    fun setPhoneFiles(on: Boolean) {
        phoneFiles.setWanted(on)
        applyPhoneFiles()
    }

    /** Called when the app comes back, for example from the system page where the user gave the permission. */
    fun applyPhoneFiles() {
        val now = phoneFiles.enabled
        if (now == _phoneFilesOn.value) return
        _phoneFilesOn.value = now
        AgentService.restart(app)
    }

    private companion object {
        const val MEMORY_POLL_MS = 3_000L
    }
}
