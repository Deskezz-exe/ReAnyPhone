package io.github.deskezz_exe.reanyphone.setup

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The app's own settings, apart from the agents' and from [PhoneFiles]. */
class AppSettings(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _lightAgentPage = MutableStateFlow(preferences.getBoolean(LIGHT_AGENT_PAGE, true))
    private val _startOnOpen = MutableStateFlow(preferences.getBoolean(START_ON_OPEN, true))
    private val _speechModel = MutableStateFlow(preferences.getString(SPEECH_MODEL, null))
    private val _shell = MutableStateFlow(preferences.getBoolean(SHELL, true))
    private val _folders = MutableStateFlow(preferences.getStringSet(FOLDERS, emptySet()).orEmpty().sorted())

    /** Show the agents in the shell: their terminal with the app's controls around it. */
    val shell: StateFlow<Boolean> = _shell.asStateFlow()

    fun setShell(on: Boolean) {
        preferences.edit { putBoolean(SHELL, on) }
        _shell.value = on
    }

    /** The working folders the user keeps chats in, as paths in Linux. */
    val folders: StateFlow<List<String>> = _folders.asStateFlow()

    fun addFolder(path: String) = setFolders(_folders.value + path)

    fun removeFolder(path: String) = setFolders(_folders.value - path)

    private fun setFolders(list: List<String>) {
        val unique = list.distinct().sorted()
        preferences.edit { putStringSet(FOLDERS, unique.toSet()) }
        _folders.value = unique
    }

    /** The folder the shell last started an agent in. */
    var shellFolder: String?
        get() = preferences.getString(SHELL_FOLDER, null)
        set(value) = preferences.edit { putString(SHELL_FOLDER, value) }

    /** The width of the shell's sidebar the user dragged it to, in dp, or 0 for the usual width. */
    var sidebarWidth: Float
        get() = preferences.getFloat(SIDEBAR_WIDTH, 0f)
        set(value) = preferences.edit { putFloat(SIDEBAR_WIDTH, value) }

    /** The id of the speech model the user picked for the microphone, or null before the first pick. */
    val speechModel: StateFlow<String?> = _speechModel.asStateFlow()

    fun setSpeechModel(id: String) {
        preferences.edit { putString(SPEECH_MODEL, id) }
        _speechModel.value = id
    }

    /** When the app last asked GitHub for a newer version, by the wall clock. */
    var lastUpdateCheck: Long
        get() = preferences.getLong(LAST_UPDATE_CHECK, 0)
        set(value) = preferences.edit { putLong(LAST_UPDATE_CHECK, value) }

    /** Close the agent's page after a while in the background, to give its memory back. */
    val lightAgentPage: StateFlow<Boolean> = _lightAgentPage.asStateFlow()

    /** Start the last agent as soon as the app opens, so that it is ready by the time the user wants it. */
    val startOnOpen: StateFlow<Boolean> = _startOnOpen.asStateFlow()

    fun setLightAgentPage(on: Boolean) {
        preferences.edit { putBoolean(LIGHT_AGENT_PAGE, on) }
        _lightAgentPage.value = on
    }

    fun setStartOnOpen(on: Boolean) {
        preferences.edit { putBoolean(START_ON_OPEN, on) }
        _startOnOpen.value = on
    }

    /** How long [agent] took to start last time, in milliseconds, or 0 if it never has. */
    fun startupMillis(agent: Agent): Long = preferences.getLong(STARTUP_PREFIX + agent.id, 0)

    fun setStartupMillis(agent: Agent, millis: Long) = preferences.edit { putLong(STARTUP_PREFIX + agent.id, millis) }

    private companion object {
        const val LIGHT_AGENT_PAGE = "light_agent_page"
        const val START_ON_OPEN = "start_on_open"
        const val STARTUP_PREFIX = "startup_ms_"
        const val SPEECH_MODEL = "speech_model"
        const val LAST_UPDATE_CHECK = "last_update_check"
        const val SHELL = "shell"
        const val FOLDERS = "shell_folders"
        const val SHELL_FOLDER = "shell_folder"
        private const val SIDEBAR_WIDTH = "sidebar_width"
    }
}
