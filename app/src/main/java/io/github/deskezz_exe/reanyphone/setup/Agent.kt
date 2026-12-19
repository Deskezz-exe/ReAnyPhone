package io.github.deskezz_exe.reanyphone.setup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R

/**
 * The AI agents the app can run. [part] names what the agent is installed as: an archive of the environment,
 * or for an agent the environment does not carry ([fromNpm]), the npm package installed on the phone itself.
 * [versionCommand] checks inside Linux that it starts; [icon] is the agent's own app icon. The agent lives
 * in [optDir] inside Linux, installed from the npm package [npmPackage], and starts from [program] there;
 * [component] names its version in the environment's manifest. A [terminal] agent has no web interface of
 * its own: the app shows its terminal.
 */
enum class Agent(
    val id: String,
    val title: String,
    val part: String,
    @StringRes val description: Int,
    val versionCommand: String,
    @DrawableRes val icon: Int,
    val npmPackage: String,
    val optDir: String,
    val program: String,
    val component: String,
    val fromNpm: Boolean = false,
    val terminal: Boolean = false,
    /** For an agent from npm, about how much it downloads and then takes on disk. */
    val npmDownload: Long = 0,
    val npmUnpacked: Long = 0,
    /** Offered on the home screen; one that is not stays in the code, ready to come back. */
    val offered: Boolean = true,
    /** The agent has a terminal version as well as a web one, which the shell shows. */
    val hasTerminal: Boolean = terminal,
) {
    OpenCode(
        "opencode",
        "OpenCode",
        "opencode",
        R.string.agent_opencode_description,
        "opencode --version",
        R.drawable.agent_opencode,
        // Only the native program: the @opencode/cli package would bring a copy for every platform.
        "@opencode/cli-linux-arm64",
        "/opt/opencode",
        "lib/node_modules/@opencode/cli-linux-arm64/bin/opencode",
        "opencode",
        hasTerminal = true,
    ),
    DeepSeek(
        "deepseek",
        "DeepSeek",
        "deepseek",
        R.string.agent_deepseek_description,
        "dsh --version",
        R.drawable.agent_deepseek,
        "@deepseek-ai/dsh",
        "/opt/deepseek",
        "bin/dsh",
        "dsh",
        // No terminal version of its own, so the shell cannot show it; hidden for now.
        offered = false,
    ),

    // Not part of the environment: Claude Code may not be passed on, so the phone installs it from npm,
    // as the user would. Codex is installed the same way, for both to stay current.
    ClaudeCode(
        "claude",
        "Claude Code",
        "claude",
        R.string.agent_claude_description,
        "claude --version",
        R.drawable.agent_claude,
        "@anthropic-ai/claude-code",
        "/opt/claude",
        "bin/claude",
        "claude",
        fromNpm = true,
        terminal = true,
        npmDownload = 167L * MB,
        npmUnpacked = 345L * MB,
    ),
    Codex(
        "codex",
        "Codex",
        "codex",
        R.string.agent_codex_description,
        "codex --version",
        R.drawable.agent_codex,
        "@openai/codex",
        "/opt/codex",
        "bin/codex",
        "codex",
        fromNpm = true,
        terminal = true,
        npmDownload = 165L * MB,
        npmUnpacked = 435L * MB,
    ),
    ;

    /** Where in the home folder the agent keeps its sign-in, settings, chats and cache. */
    val dataPaths: List<String>
        get() = when (this) {
            OpenCode -> listOf(".config/opencode", ".local/share/opencode", ".local/state/opencode", ".cache/opencode")
            DeepSeek -> listOf(".dsh")
            ClaudeCode -> listOf(".claude", ".claude.json", ".claude.json.backup*")
            Codex -> listOf(".codex")
        }

    /**
     * Removes the agent and everything it keeps, whether it came as a part of the environment or from npm.
     * The workspace stays: the user's files there belong to no agent.
     */
    fun removeScript(): String = """
        rm -rf $optDir $optDir.new $optDir.prev $optDir.swap
        rm -f /usr/local/bin/$command
        cd /root && rm -rf ${dataPaths.joinToString(" ")}
    """.trimIndent()

    /** Whether the agent shows its terminal: always for a terminal agent, and in the [shell] for one that has one. */
    fun inTerminal(shell: Boolean) = terminal || (shell && hasTerminal)

    /** The command that starts the agent's own program, as the link in `/usr/local/bin` names it. */
    val command: String get() = versionCommand.substringBefore(' ')

    /** Installs the newest version from npm next to any old one, checks it and only then puts it in place. */
    fun npmInstallScript(version: String = "latest"): String {
        val dir = optDir
        return """
            set -e
            rm -rf $dir.new
            npm install -g --prefix $dir.new --no-audit --no-fund --loglevel=error '$npmPackage@$version'
            $dir.new/$program --version
            rm -rf $dir
            mv $dir.new $dir
            ln -sfn $dir/$program /usr/local/bin/$command
            npm cache clean --force > /dev/null 2>&1 || true
        """.trimIndent()
    }

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }

        /** The agents the app offers, in the order of the home screen. */
        val shown: List<Agent> get() = entries.filter { it.offered }

        /** The agent installed from npm as [part], if [part] is one. */
        fun fromNpmPart(part: String) = entries.firstOrNull { it.fromNpm && it.part == part }
    }
}

private const val MB = 1024L * 1024
