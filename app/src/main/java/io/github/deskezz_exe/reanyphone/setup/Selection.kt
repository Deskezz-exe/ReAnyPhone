package io.github.deskezz_exe.reanyphone.setup

import android.content.Context
import androidx.core.content.edit

/** What an installation brings: the agent and the speech models to download with it. */
data class Selection(val agent: Agent, val speech: Set<SpeechModel> = emptySet()) {
    companion object {
        /** What the first start installs without asking; the home screen offers the rest. */
        val FIRST = Selection(Agent.OpenCode, setOf(SpeechModel.GigaAM))
    }
}

/** Keeps the [Selection] between launches. */
class SelectionStore(context: Context) {
    private val preferences = context.getSharedPreferences("setup", Context.MODE_PRIVATE)

    fun load(): Selection? {
        val agent = Agent.byId(preferences.getString(AGENT, null)) ?: return null
        return Selection(agent, SpeechModel.parse(preferences.getString(SPEECH, null)))
    }

    fun save(selection: Selection) = preferences.edit {
        putString(AGENT, selection.agent.id)
        putString(SPEECH, SpeechModel.format(selection.speech))
    }

    private companion object {
        const val AGENT = "agent"
        const val SPEECH = "speech"
    }
}
