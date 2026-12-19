package io.github.deskezz_exe.reanyphone.ui

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import io.github.deskezz_exe.reanyphone.agent.AgentState
import io.github.deskezz_exe.reanyphone.R
import android.widget.Toast
import android.util.Log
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
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.files.CleanupItem
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Selection
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import java.io.File
import kotlinx.coroutines.withContext
import io.github.deskezz_exe.reanyphone.system.AppProcess
import io.github.deskezz_exe.reanyphone.system.MemorySnapshot
import io.github.deskezz_exe.reanyphone.terminal.Program
import io.github.deskezz_exe.reanyphone.terminal.TerminalTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Loading : Screen
    data object Setup : Screen
    data object Install : Screen
    data object Home : Screen
    data object Settings : Screen
    data object Files : Screen
    data object Cleanup : Screen
    data object Updates : Screen
    data class AgentPage(val agent: Agent) : Screen

    /** A terminal in Linux: the shell, or a program the user installed. */
    data class Terminal(val target: TerminalTarget) : Screen
}

/** Decides which screen to show: the first-launch choice, the installation, the home screen and the rest. */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ReAnyPhoneApp
    val installer = app.installer
    val agentServer = app.agentServer
    val settings = app.settings

    /** Set when the user starts an installation, before the service reports on it. */
    private val requested = MutableStateFlow(false)

    /** Where the user went once something is installed. */
    private val page = MutableStateFlow<Screen>(Screen.Home)

    /** Agents ready to start; read again whenever an installation ends or an agent is removed. */
    val installedAgents: StateFlow<Set<Agent>> = combine(installer.state, installer.changes) { _, _ -> Unit }
        .map { installer.installedAgents() }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val screen: StateFlow<Screen> = combine(installer.state, requested, page, installer.changes) { state, requested, page, _ ->
        when {
            state is InstallState.Running || state is InstallState.Failed -> Screen.Install
            requested && state is InstallState.Idle -> Screen.Install
            else -> {
                val agents = installer.installedAgents()
                when {
                    // With every agent removed, the home screen stays, with their icons to install again.
                    agents.isEmpty() && !installer.hasSystem() -> Screen.Setup
                    page is Screen.AgentPage && page.agent !in agents -> Screen.Home
                    else -> page
                }
            }
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.Eagerly, Screen.Loading)

    val lastSelection: Selection? get() = app.selections.load()

    fun showHome() {
        page.value = Screen.Home
        refreshPrograms()
    }

    fun showSettings() {
        page.value = Screen.Settings
    }

    // Terminals and the programs the user installed in them

    val terminals = app.terminals
    private val _programs = MutableStateFlow<List<Program>>(emptyList())

    /** The user's own programs in Linux, for the home screen. */
    val programs: StateFlow<List<Program>> = _programs.asStateFlow()

    /** Looks for programs again: the user may have installed or removed some in a terminal. */
    fun refreshPrograms() {
        viewModelScope.launch(Dispatchers.IO) { _programs.value = app.programs.scan() }
    }

    fun hideProgram(program: Program) {
        app.programs.hide(program)
        refreshPrograms()
    }

    /** Opens the terminal of [target], starting it if it does not run. */
    fun openTerminal(target: TerminalTarget) {
        val title = target.program?.name ?: app.getString(R.string.terminal_title)
        terminals.open(target, title)
        page.value = Screen.Terminal(target)
    }

    fun closeTerminal(target: TerminalTarget) {
        terminals.close(target)
        showHome()
    }

    fun closeAllTerminals() = terminals.closeAll()

    fun showFiles() {
        page.value = Screen.Files
    }

    fun showCleanup() {
        page.value = Screen.Cleanup
    }

    fun showUpdates() {
        page.value = Screen.Updates
    }

    /** Opens [agent]'s page; the agent starts there, or replaces the other one if that runs. */
    fun openAgent(agent: Agent) {
        app.selections.save(Selection(agent, lastSelection?.speech.orEmpty()))
        page.value = Screen.AgentPage(agent)
    }

    /** Starts [agent] unless it runs already. Another running agent stops first: one runs at a time. */
    fun ensureRunning(agent: Agent) {
        val running = agentServer.agent.value
        when {
            running == agent -> Unit
            running == null -> AgentService.start(app)
            else -> AgentService.restart(app)
        }
    }

    fun stopAgent() = AgentService.stop(app)

    val removingAgents: StateFlow<Set<Agent>> = installer.removing

    /** Stops [agent] if it runs and removes it with its sign-in, settings and chats. */
    fun removeAgent(agent: Agent) {
        app.jobs.launch("agent-remove:${agent.id}", app.getString(R.string.home_removing, agent.title)) {
            try {
                if (agentServer.agent.value == agent && agentServer.state.value !is AgentState.Failed) {
                    AgentService.stop(app)
                    withTimeoutOrNull(STOP_TIMEOUT_MS) { agentServer.agent.first { it != agent } }
                }
                installer.remove(agent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AppViewModel", "Could not remove ${agent.id}", e)
                Toast.makeText(app, app.getString(R.string.home_remove_failed, agent.title), Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * Starts the last agent when the app opens, once per run of the app: it takes half a minute, which
     * then passes while the user is still on the home screen. An agent the user stopped stays stopped.
     */
    fun warmUp() {
        if (app.warmedUp) return
        app.warmedUp = true
        viewModelScope.launch { appUpdates.checkDaily() }
        val agent = lastSelection?.agent ?: return
        if (!settings.startOnOpen.value || agentServer.agent.value != null) return
        if (agent in installer.installedAgents()) AgentService.start(app)
    }

    // Speech recognition

    val speechModels = app.speechModels
    val speechServer = app.speechServer

    fun refreshSpeechModels() {
        viewModelScope.launch { speechModels.refresh() }
    }

    fun deleteSpeechModel(model: SpeechModel) {
        viewModelScope.launch {
            speechServer.stop()
            speechModels.delete(model)
        }
    }

    /** Work that goes on in the background, such as downloads; shown in a notification too. */
    val jobs = app.jobs.jobs

    // Files and cleanup

    val userHome: File get() = app.paths.userHome
    val workspace: File get() = File(app.paths.userHome, LinuxPaths.GUEST_WORKSPACE.removePrefix("${LinuxPaths.GUEST_HOME}/"))

    suspend fun scanCleanup(): List<CleanupItem> = withContext(Dispatchers.IO) {
        val busy = installer.isRunning || app.jobs.jobs.value.keys.any { it.startsWith("model:") }
        val linuxBusy = agentServer.agent.value != null || app.jobs.jobs.value.keys.any { it.startsWith("terminal:") }
        app.cleanup.scan(downloadsBusy = busy, linuxBusy = linuxBusy)
    }

    /** Deletes [items]; an agent that may use them restarts afterwards. Returns the bytes freed. */
    suspend fun clean(items: List<CleanupItem>): Long {
        val freed = withContext(Dispatchers.IO) { app.cleanup.clean(items) }
        if (items.any { it.touchesAgent } && agentServer.agent.value != null) AgentService.restart(app)
        speechModels.refresh()
        return freed
    }

    // Updates

    val appUpdates = app.appUpdates
    val agentUpdates = app.agentUpdates

    /** A newer version of the app is out. */
    val appUpdateAvailable: StateFlow<Boolean> = appUpdates.latest.map { appUpdates.isNewer(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun checkForUpdates() {
        viewModelScope.launch { appUpdates.check() }
    }

    /** Installs [agent] next to what is installed already; its page opens when it is ready. */
    fun installAgent(agent: Agent) = install(Selection(agent))

    fun plan(selection: Selection): InstallPlan = installer.plan(selection)

    fun alreadyDownloaded(plan: InstallPlan): Long = installer.alreadyDownloaded(plan)

    /** Free space for the app, counting caches Android would clear to make room. */
    fun freeSpace(): Long {
        val storage = app.getSystemService(StorageManager::class.java)
        return storage.getAllocatableBytes(storage.getUuidForPath(app.filesDir))
    }

    /** The first installation, which ends on the home screen rather than in the agent. */
    fun installFirst() = install(Selection.FIRST, openAgent = false)

    fun install(selection: Selection, openAgent: Boolean = true) {
        app.selections.save(selection)
        page.value = if (openAgent) Screen.AgentPage(selection.agent) else Screen.Home
        installer.reset()
        requested.value = true
        InstallService.start(app)
    }

    fun cancelInstall() {
        requested.value = false
        page.value = Screen.Home
        InstallService.stop(app)
        installer.reset()
    }

    fun retryInstall() {
        // Ends where the failed one would have: the first installation on the home screen.
        app.selections.load()?.let { install(it, openAgent = page.value is Screen.AgentPage) }
    }

    /** Leaves a failed installation: for the first screen, or home when an agent is installed already. */
    fun backToSetup() {
        requested.value = false
        page.value = Screen.Home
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

    /** Turns the agent's access to the phone's files on or off. */
    fun setPhoneFiles(on: Boolean) {
        phoneFiles.setWanted(on)
        applyPhoneFiles()
    }

    /** Called when the app comes back, for example from the system page where the user gave the permission. */
    fun applyPhoneFiles() {
        val now = phoneFiles.enabled
        if (now == _phoneFilesOn.value) return
        _phoneFilesOn.value = now
        // A running agent restarts to see the change; a stopped one sees it when it starts.
        if (agentServer.agent.value != null) AgentService.restart(app)
    }

    private companion object {
        const val MEMORY_POLL_MS = 3_000L
    }
}

/** How long a removal waits for the agent to stop. */
private const val STOP_TIMEOUT_MS = 15_000L
