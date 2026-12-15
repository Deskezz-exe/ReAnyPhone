package io.github.deskezz_exe.reanyphone.setup

import android.content.Context
import androidx.core.content.edit

/** What the user picked on the first screen. [whisper] is null if no speech model is wanted. */
data class Selection(val agent: Agent, val whisper: WhisperModel?)

/** Keeps the [Selection] between launches. */
class SelectionStore(context: Context) {
    private val preferences = context.getSharedPreferences("setup", Context.MODE_PRIVATE)

    fun load(): Selection? {
        val agent = Agent.byId(preferences.getString(AGENT, null)) ?: return null
        return Selection(agent, WhisperModel.byId(preferences.getString(WHISPER, null)))
    }

    fun save(selection: Selection) = preferences.edit {
        putString(AGENT, selection.agent.id)
        putString(WHISPER, selection.whisper?.id)
    }

    private companion object {
        const val AGENT = "agent"
        const val WHISPER = "whisper"
    }
}
