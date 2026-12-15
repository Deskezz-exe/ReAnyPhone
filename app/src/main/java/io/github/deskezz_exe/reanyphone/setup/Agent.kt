package io.github.deskezz_exe.reanyphone.setup

import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R

/**
 * The AI agents the app can run. [part] names the archive of the environment that holds the agent;
 * [versionCommand] checks inside Linux that it starts.
 */
enum class Agent(
    val id: String,
    val title: String,
    val part: String,
    @StringRes val description: Int,
    val versionCommand: String,
) {
    OpenCode("opencode", "OpenCode", "opencode", R.string.agent_opencode_description, "opencode --version"),
    DeepSeek("deepseek", "DeepSeek", "deepseek", R.string.agent_deepseek_description, "dsh --version"),
    ;

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
    }
}
