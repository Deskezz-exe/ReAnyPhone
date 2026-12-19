package io.github.deskezz_exe.reanyphone.shell

import android.util.Log
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.io.File

/**
 * An MCP server or a plugin of an agent, as the agent itself lists it. [canToggle] and [canRemove] say what
 * the agent lets one change from outside its terminal.
 */
data class AgentTool(
    val id: String,
    val name: String,
    val detail: String,
    val enabled: Boolean?,
    val canToggle: Boolean,
    val canRemove: Boolean,
)

/** A plugin the agent's marketplaces offer, not installed yet. */
data class ToolOffer(val id: String, val name: String, val detail: String)

/** What a change did: [ok], and the agent's own words when it refused. */
data class ToolChange(val ok: Boolean, val message: String = "")

/**
 * The agents' MCP servers and plugins: read and changed with the agents' own commands where they have one
 * (`claude mcp`, `codex mcp`, `opencode plugin` and the like), and in their settings files where they keep
 * a switch only there. A change reaches a running agent when it starts again.
 */
class AgentTools(private val paths: LinuxPaths, private val linux: LinuxEnvironment) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }
    private val home get() = paths.userHome

    // MCP servers

    suspend fun mcp(agent: Agent, cwd: String): List<AgentTool> = safe {
        when (agent) {
            Agent.ClaudeCode -> claudeMcp(cwd)
            Agent.Codex -> codexMcp()
            Agent.OpenCode -> openCodeMcp()
            Agent.DeepSeek -> emptyList()
        }
    }

    private suspend fun claudeMcp(cwd: String): List<AgentTool> {
        val disabled = claudeProject(cwd)?.strings("disabledMcpServers").orEmpty()
        // Health checks start every server: this takes a few seconds.
        val output = sh("cd ${q(cwd)} 2>/dev/null || cd ${LinuxPaths.GUEST_WORKSPACE}; claude mcp list").second
        val listed = output.lineSequence().mapNotNull { line ->
            val match = CLAUDE_MCP_LINE.matchEntire(line.trim()) ?: return@mapNotNull null
            val (name, target, status) = match.destructured
            AgentTool(
                id = name,
                name = name,
                detail = listOf(status.trim().trimStart('✔', '✗', '-', ' ', '⏸', '!'), target).filter { it.isNotBlank() }.joinToString(" · "),
                enabled = name !in disabled,
                canToggle = true,
                // Connectors of the claude.ai account are added and removed in the account.
                canRemove = !name.startsWith(CLAUDE_CONNECTOR),
            )
        }.toList()
        // A server switched off may be left out of the list: it still gets its switch.
        val missing = disabled.filter { name -> listed.none { it.name == name } }
            .map { AgentTool(it, it, "", enabled = false, canToggle = true, canRemove = !it.startsWith(CLAUDE_CONNECTOR)) }
        return listed + missing
    }

    private suspend fun codexMcp(): List<AgentTool> {
        val list = parseArray(sh("codex mcp list --json").second) ?: return emptyList()
        return list.mapNotNull { element ->
            val server = element as? JsonObject ?: return@mapNotNull null
            val name = server.text("name") ?: return@mapNotNull null
            AgentTool(name, name, describe(server["transport"]), server.flag("enabled") ?: true, canToggle = true, canRemove = true)
        }
    }

    private fun openCodeMcp(): List<AgentTool> = openCodeServers(openCodeConfig()?.second).map { (name, value) ->
        val server = value as? JsonObject
        // OpenCode connects to a server switched off in its settings all the same: it can only be removed.
        AgentTool(name, name, describe(value), server?.flag("enabled") ?: true, canToggle = false, canRemove = true)
    }

    suspend fun setMcpEnabled(agent: Agent, cwd: String, name: String, on: Boolean): ToolChange = change {
        when (agent) {
            Agent.ClaudeCode -> editClaudeProject(cwd) { project ->
                val disabled = project.strings("disabledMcpServers").orEmpty().toMutableList()
                disabled.remove(name)
                if (!on) disabled += name
                JsonObject(project + ("disabledMcpServers" to JsonArray(disabled.map(::JsonPrimitive))))
            }
            Agent.Codex -> editCodexServer(name, on)
            Agent.OpenCode -> editOpenCodeServers { servers ->
                val server = servers[name] as? JsonObject ?: return@editOpenCodeServers servers
                servers + (name to JsonObject(server + ("enabled" to JsonPrimitive(on))))
            }
            Agent.DeepSeek -> ToolChange(false)
        }
    }

    suspend fun removeMcp(agent: Agent, cwd: String, name: String): ToolChange = change {
        when (agent) {
            Agent.ClaudeCode -> command("cd ${q(cwd)} 2>/dev/null || cd ${LinuxPaths.GUEST_WORKSPACE}; claude mcp remove ${q(name)}")
            Agent.Codex -> command("codex mcp remove ${q(name)}")
            // OpenCode has no command to remove a server: it leaves its settings.
            Agent.OpenCode -> editOpenCodeServers { it - name }
            Agent.DeepSeek -> ToolChange(false)
        }
    }

    /** Adds a server: [target] is its address (http…) or the command that starts it, with its arguments. */
    suspend fun addMcp(agent: Agent, name: String, target: String): ToolChange = change {
        val remote = target.startsWith("http://") || target.startsWith("https://")
        val words = target.trim().split(Regex("\\s+")).joinToString(" ") { q(it) }
        val script = when (agent) {
            Agent.ClaudeCode -> if (remote) "claude mcp add -s user -t http ${q(name)} ${q(target.trim())}" else "claude mcp add -s user ${q(name)} -- $words"
            Agent.Codex -> if (remote) "codex mcp add ${q(name)} --url ${q(target.trim())}" else "codex mcp add ${q(name)} -- $words"
            Agent.OpenCode -> if (remote) "opencode mcp add ${q(name)} --global --url ${q(target.trim())}" else "opencode mcp add ${q(name)} --global -- $words"
            Agent.DeepSeek -> return@change ToolChange(false)
        }
        command("cd ${LinuxPaths.GUEST_WORKSPACE}; $script")
    }

    // Plugins

    suspend fun plugins(agent: Agent): List<AgentTool> = safe {
        when (agent) {
            Agent.ClaudeCode -> parseArray(sh("claude plugin list --json").second).orEmpty().mapNotNull { element ->
                val plugin = element as? JsonObject ?: return@mapNotNull null
                val id = plugin.text("id") ?: return@mapNotNull null
                val builtIn = id.endsWith("@builtin") || plugin.text("scope") == "synced"
                AgentTool(
                    id = id,
                    name = plugin.text("displayName") ?: id.substringBefore('@'),
                    detail = plugin.text("summary") ?: id.substringAfter('@', ""),
                    enabled = plugin.flag("enabled"),
                    canToggle = true,
                    canRemove = !builtIn,
                )
            }
            Agent.Codex -> parseArray(sh("codex plugin list --json").second).orEmpty().mapNotNull { element ->
                val plugin = element as? JsonObject ?: return@mapNotNull null
                val id = plugin.text("pluginId") ?: plugin.text("id") ?: return@mapNotNull null
                AgentTool(id, plugin.text("name") ?: id.substringBefore('@'), id.substringAfter('@', ""), plugin.flag("enabled"), canToggle = false, canRemove = true)
            }
            Agent.OpenCode -> (openCodeConfig()?.second?.get("plugin") as? JsonArray).orEmpty().mapNotNull { element ->
                val spec = (element as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                AgentTool(spec, spec, "npm", enabled = null, canToggle = false, canRemove = true)
            }
            Agent.DeepSeek -> emptyList()
        }
    }

    /**
     * Plugins the agent's marketplaces offer and it has not installed, the most installed first. The lists
     * run to thousands of entries and megabytes: Python in Linux keeps of each only its id, name and the
     * start of its description.
     */
    suspend fun offers(agent: Agent): List<ToolOffer> = safe {
        val list = when (agent) {
            Agent.ClaudeCode -> "claude plugin list --available --json"
            Agent.Codex -> "codex plugin list --available --json"
            else -> return@safe emptyList()
        }
        val offers = mutableListOf<ToolOffer>()
        linux.run("$list </dev/null 2>/dev/null | python3 -c \"\$OFFERS\"", mapOf("OFFERS" to OFFERS_SCRIPT)) { line ->
            val entry = runCatching { json.parseToJsonElement(line) as? JsonArray }.getOrNull() ?: return@run
            val values = entry.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
            if (values.size == 3 && values[0].isNotEmpty()) offers += ToolOffer(values[0], values[1], values[2])
        }
        offers
    }

    suspend fun setPluginEnabled(agent: Agent, id: String, on: Boolean): ToolChange = change {
        if (agent != Agent.ClaudeCode) return@change ToolChange(false)
        command("claude plugin ${if (on) "enable" else "disable"} ${q(id)}")
    }

    suspend fun installPlugin(agent: Agent, id: String): ToolChange = change {
        when (agent) {
            Agent.ClaudeCode -> command("claude plugin install ${q(id)}")
            Agent.Codex -> command("codex plugin add ${q(id)}")
            Agent.OpenCode -> command("cd ${LinuxPaths.GUEST_WORKSPACE}; opencode plugin add ${q(id.trim())}")
            Agent.DeepSeek -> ToolChange(false)
        }
    }

    suspend fun removePlugin(agent: Agent, id: String): ToolChange = change {
        when (agent) {
            Agent.ClaudeCode -> command("claude plugin uninstall ${q(id)} -y")
            Agent.Codex -> command("codex plugin remove ${q(id)}")
            Agent.OpenCode -> command("cd ${LinuxPaths.GUEST_WORKSPACE}; opencode plugin remove ${q(id)}")
            Agent.DeepSeek -> ToolChange(false)
        }
    }

    /** Stops OpenCode's background server, which outlives its terminal; the next OpenCode starts a new one. */
    suspend fun stopOpenCodeService() {
        change { command("opencode service stop") }
    }

    // Effort

    /** Codex's reasoning effort and the levels its model has, from its settings and its list of models. */
    fun codexEffort(): Pair<String?, List<String>> {
        val config = File(home, ".codex/config.toml").takeIf { it.isFile }?.readText().orEmpty()
        val model = tomlString("model").find(config.substringBefore("\n["))?.groupValues?.get(1)
        val effort = tomlString("model_reasoning_effort").find(config.substringBefore("\n["))?.groupValues?.get(1)
        val models = (readJson(File(home, ".codex/models_cache.json"))?.get("models") as? JsonArray).orEmpty()
        val levels = models.firstNotNullOfOrNull { element ->
            val entry = element as? JsonObject ?: return@firstNotNullOfOrNull null
            if (entry.text("slug") != model) return@firstNotNullOfOrNull null
            (entry["supported_reasoning_levels"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.text("effort") }
        }
        return effort to (levels?.takeIf { it.isNotEmpty() } ?: CODEX_LEVELS)
    }

    /**
     * The level Claude Code keeps after `/effort`: for each model under `modelSettings`, keyed by the model's
     * full name, where the settings may name the model by a short one such as `haiku`.
     */
    fun claudeEffort(): String? {
        val settings = readJson(File(home, ".claude/settings.json")) ?: return null
        settings.text("effortLevel")?.let { return it }
        val model = settings.text("model")
        val perModel = settings["modelSettings"] as? JsonObject ?: return null
        val entry = perModel.entries.firstOrNull { (name, _) -> model != null && (name == model || name.contains(model)) }
            ?: perModel.entries.singleOrNull()
        return (entry?.value as? JsonObject)?.text("effortLevel")
    }

    /** The variant OpenCode uses for its current model, if it has picked one. */
    fun openCodeVariant(): String? {
        val state = readJson(File(home, ".local/state/opencode/model.json")) ?: return null
        val recent = (state["recent"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val key = "${recent.text("providerID")}/${recent.text("modelID")}"
        return ((state["variant"] as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull
    }

    /** Sets Codex's reasoning effort in its settings; Codex reads it when it starts. */
    suspend fun setCodexEffort(level: String): ToolChange = change {
        val file = File(home, ".codex/config.toml")
        val text = if (file.isFile) file.readText() else ""
        val top = text.substringBefore("\n[")
        val rest = text.removePrefix(top)
        val line = "model_reasoning_effort = \"$level\""
        val pattern = Regex("""(?m)^model_reasoning_effort\s*=.*$""")
        val newTop = if (pattern.containsMatchIn(top)) pattern.replace(top, line) else top.trimEnd('\n') + (if (top.isBlank()) "" else "\n") + line
        file.parentFile?.mkdirs()
        file.writeText(newTop + rest)
        ToolChange(true)
    }

    // Settings files

    private fun claudeProject(cwd: String): JsonObject? =
        ((readJson(File(home, ".claude.json"))?.get("projects") as? JsonObject)?.get(cwd)) as? JsonObject

    private fun editClaudeProject(cwd: String, edit: (JsonObject) -> JsonObject): ToolChange {
        val file = File(home, ".claude.json")
        val settings = readJson(file) ?: JsonObject(emptyMap())
        val projects = settings["projects"] as? JsonObject ?: JsonObject(emptyMap())
        val project = projects[cwd] as? JsonObject ?: JsonObject(emptyMap())
        val updated = JsonObject(settings + ("projects" to JsonObject(projects + (cwd to edit(project)))))
        writeAtomically(file, pretty.encodeToString(JsonElement.serializer(), updated))
        return ToolChange(true)
    }

    /** Switches a Codex server on or off: `enabled` in its `[mcp_servers.<name>]` table. */
    private fun editCodexServer(name: String, on: Boolean): ToolChange {
        val file = File(home, ".codex/config.toml")
        if (!file.isFile) return ToolChange(false)
        val lines = file.readLines().toMutableList()
        val header = lines.indexOfFirst { it.trim() == "[mcp_servers.$name]" || it.trim() == "[mcp_servers.\"$name\"]" }
        if (header < 0) return ToolChange(false)
        var end = header + 1
        while (end < lines.size && !lines[end].trimStart().startsWith("[")) end++
        val existing = (header + 1 until end).firstOrNull { lines[it].trimStart().startsWith("enabled") }
        if (existing != null) lines.removeAt(existing)
        if (!on) lines.add(header + 1, "enabled = false")
        writeAtomically(file, lines.joinToString("\n") + "\n")
        return ToolChange(true)
    }

    private fun openCodeConfig(): Pair<File, JsonObject>? {
        val dir = File(home, ".config/opencode")
        return listOf("opencode.jsonc", "opencode.json").firstNotNullOfOrNull { name ->
            val file = File(dir, name).takeIf { it.isFile } ?: return@firstNotNullOfOrNull null
            readJson(file, comments = true)?.let { file to it }
        }
    }

    /** OpenCode's servers: `mcp.servers` since its second version, `mcp` itself before. */
    private fun openCodeServers(config: JsonObject?): Map<String, JsonElement> {
        val mcp = config?.get("mcp") as? JsonObject ?: return emptyMap()
        return (mcp["servers"] as? JsonObject) ?: mcp.filterValues { (it as? JsonObject)?.containsKey("type") == true }
    }

    private fun editOpenCodeServers(edit: (Map<String, JsonElement>) -> Map<String, JsonElement>): ToolChange {
        val (file, config) = openCodeConfig() ?: return ToolChange(false)
        val mcp = config["mcp"] as? JsonObject ?: return ToolChange(false)
        val nested = mcp["servers"] is JsonObject
        val servers = openCodeServers(config)
        val edited = JsonObject(edit(servers))
        val newMcp = if (nested) JsonObject(mcp + ("servers" to edited)) else JsonObject(mcp.filterKeys { it !in servers } + edited)
        // OpenCode writes the file as plain JSON too when it adds a server.
        writeAtomically(file, pretty.encodeToString(JsonElement.serializer(), JsonObject(config + ("mcp" to newMcp))))
        return ToolChange(true)
    }

    private fun writeAtomically(file: File, text: String) {
        val temporary = File(file.parentFile, ".${file.name}.reanyphone")
        temporary.writeText(text)
        if (!temporary.renameTo(file)) {
            file.writeText(text)
            temporary.delete()
        }
    }

    // Reading what the agents print

    private fun describe(value: JsonElement?): String {
        val server = value as? JsonObject ?: return ""
        server.text("url")?.let { return it }
        return when (val command = server["command"]) {
            is JsonArray -> command.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(" ")
            is JsonPrimitive -> (listOfNotNull(command.contentOrNull) +
                (server["args"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }).joinToString(" ")
            else -> server.text("type").orEmpty()
        }
    }

    private fun parse(output: String): JsonElement? {
        val start = output.indexOfFirst { it == '[' || it == '{' }
        if (start < 0) return null
        val end = maxOf(output.lastIndexOf(']'), output.lastIndexOf('}'))
        if (end < start) return null
        return runCatching { json.parseToJsonElement(output.substring(start, end + 1)) }.getOrNull()
    }

    private fun parseArray(output: String): JsonArray? = when (val root = parse(output)) {
        is JsonArray -> root
        is JsonObject -> (root["installed"] ?: root["plugins"]) as? JsonArray
        else -> null
    }

    private fun readJson(file: File, comments: Boolean = false): JsonObject? {
        if (!file.isFile) return null
        val text = file.readText().let { if (comments) AgentChats.stripComments(it) else it }
        return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    }

    private suspend fun sh(script: String): Pair<Int, String> {
        val output = StringBuilder()
        val code = linux.run("$script </dev/null 2>&1") { output.appendLine(it) }
        return code to output.toString()
    }

    private suspend fun command(script: String): ToolChange {
        val (code, output) = sh(script)
        return ToolChange(code == 0, output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList().takeLast(3).joinToString("\n"))
    }

    private suspend fun <T> safe(read: suspend () -> List<T>): List<T> = withContext(Dispatchers.IO) {
        try {
            read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the agent's tools", e)
            emptyList()
        }
    }

    private suspend fun change(block: suspend () -> ToolChange): ToolChange = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not change the agent's tools", e)
            ToolChange(false, e.message.orEmpty())
        }
    }

    private fun q(text: String) = "'" + text.replace("'", "'\\''") + "'"
    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.flag(name: String) = (this[name] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.strings(name: String) = (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    companion object {
        private const val TAG = "AgentTools"
        private const val CLAUDE_CONNECTOR = "claude.ai "
        private val CLAUDE_MCP_LINE = Regex("""^(.+?): (.*?) - (.*)$""")
        private val CODEX_LEVELS = listOf("low", "medium", "high", "xhigh")
        private fun tomlString(key: String) = Regex("""(?m)^$key\s*=\s*"([^"]*)"""")

        private val OFFERS_SCRIPT = """
            |import json, sys
            |try:
            |    data = json.load(sys.stdin)
            |except Exception:
            |    sys.exit(0)
            |installed = data.get("installed", []) if isinstance(data, dict) else []
            |offered = data.get("available", []) if isinstance(data, dict) else data
            |have = {p.get("id") or p.get("pluginId") for p in installed if isinstance(p, dict)}
            |offered = [p for p in offered if isinstance(p, dict) and not p.get("installed")]
            |offered.sort(key=lambda p: -(p.get("installCount") or 0))
            |seen = set()
            |for p in offered:
            |    i = p.get("pluginId") or p.get("id")
            |    if not i or i in have or i in seen:
            |        continue
            |    seen.add(i)
            |    print(json.dumps([i, p.get("displayName") or p.get("name") or i, (p.get("description") or "")[:200]]))
        """.trimMargin()

        /** Claude Code's levels for `/effort`. */
        val CLAUDE_LEVELS = listOf("low", "medium", "high", "xhigh", "max")
    }
}
