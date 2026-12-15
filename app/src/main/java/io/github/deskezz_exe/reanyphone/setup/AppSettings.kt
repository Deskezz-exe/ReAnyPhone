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

    /** Close the agent's page after a while in the background, to give its memory back. */
    val lightAgentPage: StateFlow<Boolean> = _lightAgentPage.asStateFlow()

    fun setLightAgentPage(on: Boolean) {
        preferences.edit { putBoolean(LIGHT_AGENT_PAGE, on) }
        _lightAgentPage.value = on
    }

    private companion object {
        const val LIGHT_AGENT_PAGE = "light_agent_page"
    }
}
