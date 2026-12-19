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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File

/** A chat an agent keeps: the shell lists it and opens it again with the agent's own way to continue a chat. */
data class AgentChat(val agent: Agent, val id: String, val title: String, val cwd: String, val updated: Long)

/**
 * Reads the chats the agents keep in their own files. Nothing here is written: the agents continue
 * their chats themselves.
 */
class AgentChats(private val paths: LinuxPaths, private val linux: LinuxEnvironment) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val home get() = paths.userHome

    /** Every chat of [agents], newest first. [folders] are the user's working folders, where chats are too. */
    suspend fun list(agents: Set<Agent>, folders: List<String> = emptyList()): List<AgentChat> = withContext(Dispatchers.IO) {
        buildList {
            if (Agent.ClaudeCode in agents) addAll(safe { claudeChats() })
            if (Agent.Codex in agents) addAll(safe { codexChats() })
            if (Agent.OpenCode in agents) addAll(safe { openCodeChats(folders) })
        }.sortedByDescending { it.updated }
    }

    private inline fun <T> safe(read: () -> List<T>): List<T> = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not read chats", e)
        emptyList()
    }

    /** Claude Code keeps a chat as lines of JSON in `~/.claude/projects/<folder>/<id>.jsonl`. */
    private fun claudeChats(): List<AgentChat> {
        val files = File(home, ".claude/projects").listFiles().orEmpty()
            .flatMap { it.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().toList() }
            .sortedByDescending { it.lastModified() }
            .take(MAX_CHATS)
        return files.mapNotNull { file ->
            var cwd: String? = null
            var title: String? = null
            var summary: String? = null
            file.useLines { lines ->
                for (line in lines.take(HEAD_LINES)) {
                    val entry = parse(line) ?: continue
                    if (cwd == null) cwd = entry.text("cwd")
                    if (entry.text("type") == "summary") summary = entry.text("summary")
                    if (title == null && entry.text("type") == "user" && entry.flag("isMeta") != true) {
                        title = userText((entry["message"] as? JsonObject)?.get("content"))
                    }
                    if (cwd != null && title != null) break
                }
            }
            val shown = summary ?: title ?: return@mapNotNull null
            AgentChat(Agent.ClaudeCode, file.nameWithoutExtension, shorten(shown), cwd ?: LinuxPaths.GUEST_WORKSPACE, file.lastModified())
        }
    }

    /** Codex keeps a chat in `~/.codex/sessions/YYYY/MM/DD/rollout-…-<id>.jsonl`, its first line naming it. */
    private fun codexChats(): List<AgentChat> {
        val root = File(home, ".codex/sessions")
        if (!root.isDirectory) return emptyList()
        val files = root.walkTopDown().filter { it.isFile && it.name.startsWith("rollout-") && it.name.endsWith(".jsonl") }
            .sortedByDescending { it.lastModified() }
            .take(MAX_CHATS)
            .toList()
        return files.mapNotNull { file ->
            var id: String? = null
            var cwd: String? = null
            var title: String? = null
            file.useLines { lines ->
                for (line in lines.take(HEAD_LINES)) {
                    val entry = parse(line) ?: continue
                    val payload = entry["payload"] as? JsonObject ?: continue
                    when (entry.text("type")) {
                        "session_meta" -> {
                            id = payload.text("id")
                            cwd = payload.text("cwd")
                        }
                        "event_msg" -> if (title == null && payload.text("type") == "user_message") {
                            title = payload.text("message")?.takeIf(::isUserWords)
                        }
                        "response_item" -> if (title == null && payload.text("role") == "user") {
                            title = userText(payload["content"])
                        }
                    }
                    if (id != null && title != null) break
                }
            }
            AgentChat(Agent.Codex, id ?: return@mapNotNull null, shorten(title ?: return@mapNotNull null), cwd ?: LinuxPaths.GUEST_WORKSPACE, file.lastModified())
        }
    }

    /**
     * OpenCode keeps chats in a database; its own command lists them, but only those of the folder it is
     * asked in. So it is asked in the workspace and in each working folder.
     */
    private suspend fun openCodeChats(folders: List<String>): List<AgentChat> {
        val places = (listOf(LinuxPaths.GUEST_WORKSPACE) + folders).distinct()
        val script = places.joinToString("; ") { place ->
            "(cd ${quote(place)} 2>/dev/null && opencode session list --format json --max-count $MAX_CHATS 2>/dev/null); echo $OPENCODE_END"
        }
        val output = StringBuilder()
        linux.run(script) { output.appendLine(it) }
        return openCodeLists(output.toString())
    }

    private fun parse(line: String): JsonObject? =
        if (line.startsWith("{")) runCatching { json.parseToJsonElement(line) as? JsonObject }.getOrNull() else null

    /** The words of a user's message: a string, or the text parts of a list. Tags the agent adds are not. */
    private fun userText(content: JsonElement?): String? = when (content) {
        is JsonPrimitive -> content.contentOrNull?.takeIf(::isUserWords)
        is JsonArray -> content.firstNotNullOfOrNull { part ->
            (part as? JsonObject)?.let { it.text("text") }?.takeIf(::isUserWords)
        }
        else -> null
    }

    private fun isUserWords(text: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.isNotEmpty() && !trimmed.startsWith("<") && !trimmed.startsWith("# AGENTS.md") &&
            !trimmed.startsWith("Caveat:")
    }

    private fun JsonObject.flag(name: String) = (this[name] as? JsonPrimitive)?.booleanOrNull

    companion object {
        private const val TAG = "AgentChats"
        private const val OPENCODE_END = "--reanyphone-end--"
        private val listJson = Json { ignoreUnknownKeys = true; isLenient = true }

        private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
        private fun quote(text: String) = "'" + text.replace("'", "'\\''") + "'"

        /** OpenCode's chats from the lists its command printed, one after another; a chat in two lists counts once. */
        private fun shorten(text: String): String {
            val line = text.trim().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
            return if (line.length > TITLE_LENGTH) line.take(TITLE_LENGTH - 1).trimEnd() + "…" else line
        }

        fun openCodeLists(output: String): List<AgentChat> = output.split(OPENCODE_END).flatMap { part ->
            val start = part.indexOf('[')
            val end = part.lastIndexOf(']')
            if (start < 0 || end < start) return@flatMap emptyList()
            val list = runCatching { listJson.parseToJsonElement(part.substring(start, end + 1)) as? JsonArray }.getOrNull()
            list.orEmpty().mapNotNull { element ->
                val session = element as? JsonObject ?: return@mapNotNull null
                val id = session.text("id") ?: return@mapNotNull null
                val updated = (session["updated"] as? JsonPrimitive)?.longOrNull ?: 0L
                AgentChat(
                    Agent.OpenCode,
                    id,
                    shorten(session.text("title") ?: id),
                    session.text("directory") ?: LinuxPaths.GUEST_WORKSPACE,
                    updated,
                )
            }
        }.distinctBy { it.id }
        private const val MAX_CHATS = 100
        private const val HEAD_LINES = 60
        private const val TITLE_LENGTH = 80

        /** JSON with `//` and `/* */` comments and trailing commas, as OpenCode allows, made plain. */
        fun stripComments(text: String): String {
            val out = StringBuilder(text.length)
            var i = 0
            var inString = false
            while (i < text.length) {
                val c = text[i]
                when {
                    inString -> {
                        out.append(c)
                        if (c == '\\' && i + 1 < text.length) {
                            out.append(text[i + 1])
                            i++
                        } else if (c == '"') {
                            inString = false
                        }
                    }
                    c == '"' -> {
                        inString = true
                        out.append(c)
                    }
                    c == '/' && text.getOrNull(i + 1) == '/' -> {
                        while (i < text.length && text[i] != '\n') i++
                        continue
                    }
                    c == '/' && text.getOrNull(i + 1) == '*' -> {
                        val end = text.indexOf("*/", i + 2)
                        i = if (end < 0) text.length else end + 2
                        continue
                    }
                    else -> out.append(c)
                }
                i++
            }
            return TRAILING_COMMA.replace(out.toString()) { it.groupValues[1] }
        }

        private val TRAILING_COMMA = Regex(""",\s*([}\]])""")
    }
}
