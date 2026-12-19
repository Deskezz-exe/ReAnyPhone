package io.github.deskezz_exe.reanyphone.shell

import io.github.deskezz_exe.reanyphone.setup.Agent

/**
 * The agent's own commands behind the shell's buttons: each button types the command into the agent's
 * terminal, and the agent shows its own menu. Null where the agent has no such command.
 */
data class ShellCommands(
    val model: String?,
    val newChat: String?,
    val pastChats: String?,
    val compact: String?,
    val login: String?,
    val mcp: String?,
    val plugins: String?,
) {
    companion object {
        fun of(agent: Agent): ShellCommands = when (agent) {
            Agent.ClaudeCode -> ShellCommands(
                model = "/model",
                newChat = "/clear",
                pastChats = "/resume",
                compact = "/compact",
                login = "/login",
                mcp = "/mcp",
                plugins = "/plugin",
            )
            Agent.Codex -> ShellCommands(
                model = "/model",
                newChat = "/new",
                pastChats = "/resume",
                compact = "/compact",
                login = null,
                mcp = "/mcp",
                plugins = null,
            )
            Agent.OpenCode -> ShellCommands(
                model = "/models",
                newChat = "/new",
                pastChats = "/sessions",
                compact = "/compact",
                login = "/connect",
                mcp = null,
                plugins = null,
            )
            Agent.DeepSeek -> ShellCommands(null, null, null, null, null, null, null)
        }
    }
}
