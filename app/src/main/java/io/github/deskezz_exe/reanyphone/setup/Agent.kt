package io.github.deskezz_exe.reanyphone.setup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R

/**
 * The AI agents the app can run. [part] names the archive of the environment that holds the agent;
 * [versionCommand] checks inside Linux that it starts; [icon] is the agent's own app icon.
 */
enum class Agent(
    val id: String,
    val title: String,
    val part: String,
    @StringRes val description: Int,
    val versionCommand: String,
    @DrawableRes val icon: Int,
) {
    OpenCode(
        "opencode",
        "OpenCode",
        "opencode",
        R.string.agent_opencode_description,
        "opencode --version",
        R.drawable.agent_opencode,
    ),
    DeepSeek(
        "deepseek",
        "DeepSeek",
        "deepseek",
        R.string.agent_deepseek_description,
        "dsh --version",
        R.drawable.agent_deepseek,
    ),
    ;

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
    }
}
