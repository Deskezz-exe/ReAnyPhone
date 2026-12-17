package io.github.deskezz_exe.reanyphone.update

import android.content.Context
import android.util.Log
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxEnvironment
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.net.Http
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.system.BackgroundJobs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException

/** An agent's versions: what runs, what an update would replace it with, and what a rollback brings back. */
data class AgentVersions(val installed: String?, val previous: String?, val latest: String?)

sealed interface AgentUpdateState {
    data object Idle : AgentUpdateState

    /** [line] is the last thing the installation printed. */
    data class Working(val line: String) : AgentUpdateState
    data class Failed(val message: String) : AgentUpdateState

    /** The new version is in place; a running agent needs a restart to use it. */
    data class Done(val version: String) : AgentUpdateState
}

/**
 * Updates an agent inside Linux to the newest version on npm, and goes back to the one before if the new one
 * does not suit. The new version is installed next to the old one and checked before it takes its place,
 * so a failed update leaves the agent as it was.
 */
class AgentUpdates(
    private val context: Context,
    private val paths: LinuxPaths,
    private val linux: LinuxEnvironment,
    private val jobs: BackgroundJobs,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _states = MutableStateFlow(Agent.entries.associateWith { AgentUpdateState.Idle as AgentUpdateState })
    val states: StateFlow<Map<Agent, AgentUpdateState>> = _states.asStateFlow()

    suspend fun versions(agent: Agent, lookOnline: Boolean): AgentVersions = withContext(Dispatchers.IO) {
        AgentVersions(
            installed = versionIn(agent.optDir, agent),
            previous = versionIn(agent.optDir + PREVIOUS, agent),
            latest = if (lookOnline) latest(agent) else null,
        )
    }

    fun update(agent: Agent, version: String) = run(agent, R.string.updates_updating_agent, version) {
        val dir = agent.optDir
        """
        set -e
        rm -rf $dir$NEW
        npm install -g --prefix $dir$NEW --no-audit --no-fund --loglevel=error '${agent.npmPackage}@$version'
        $dir$NEW/${agent.program} --version
        rm -rf $dir$PREVIOUS
        mv $dir $dir$PREVIOUS
        mv $dir$NEW $dir
        npm cache clean --force > /dev/null 2>&1 || true
        """.trimIndent()
    }

    /** Swaps the agent with the version before; doing it again swaps them back. */
    fun rollBack(agent: Agent) = run(agent, R.string.updates_rolling_back, agent.title) {
        val dir = agent.optDir
        """
        set -e
        test -d $dir$PREVIOUS
        $dir$PREVIOUS/${agent.program} --version
        rm -rf $dir$SWAP
        mv $dir $dir$SWAP
        mv $dir$PREVIOUS $dir
        mv $dir$SWAP $dir$PREVIOUS
        """.trimIndent()
    }

    private fun run(agent: Agent, title: Int, argument: String, script: () -> String) {
        jobs.launch("agent-update:${agent.id}", context.getString(title, argument)) {
            set(agent, AgentUpdateState.Working(""))
            try {
                val log = ArrayDeque<String>()
                val code = linux.run(script()) { line ->
                    if (log.size == LOG_LINES) log.removeFirst()
                    log.addLast(line)
                    if (line.isNotBlank()) set(agent, AgentUpdateState.Working(line.take(MAX_LINE)))
                }
                if (code != 0) throw IOException("exit code $code\n" + log.joinToString("\n"))
                set(agent, AgentUpdateState.Done(versionIn(agent.optDir, agent).orEmpty()))
            } catch (e: CancellationException) {
                set(agent, AgentUpdateState.Idle)
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not update ${agent.id}", e)
                set(agent, AgentUpdateState.Failed(e.message ?: e.toString()))
            }
        }
    }

    fun isRunning(agent: Agent) = jobs.isRunning("agent-update:${agent.id}")

    fun forget(agent: Agent) = set(agent, AgentUpdateState.Idle)

    private fun set(agent: Agent, state: AgentUpdateState) = _states.update { it + (agent to state) }

    /** The version in the package.json of [agent] installed in [optDir], if it is there. */
    private fun versionIn(optDir: String, agent: Agent): String? {
        val file = File(paths.rootfs, optDir.removePrefix("/") + "/lib/node_modules/${agent.npmPackage}/package.json")
        if (!file.isFile) return null
        return try {
            json.parseToJsonElement(file.readText()).jsonObject["version"]?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }

    /** The version npm calls latest. */
    private suspend fun latest(agent: Agent): String? = try {
        val text = Http.fetchText(
            "https://registry.npmjs.org/${agent.npmPackage}",
            mapOf("Accept" to "application/vnd.npm.install-v1+json"),
        )
        json.parseToJsonElement(text).jsonObject["dist-tags"]?.jsonObject?.get("latest")?.jsonPrimitive?.content
    } catch (e: IOException) {
        Log.i(TAG, "Could not ask npm about ${agent.npmPackage}: $e")
        null
    }

    private companion object {
        const val TAG = "AgentUpdates"
        const val NEW = ".new"
        const val PREVIOUS = ".prev"
        const val SWAP = ".swap"
        const val LOG_LINES = 30
        const val MAX_LINE = 160
    }
}
