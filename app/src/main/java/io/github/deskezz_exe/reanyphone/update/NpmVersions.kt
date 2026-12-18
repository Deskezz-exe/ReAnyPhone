package io.github.deskezz_exe.reanyphone.update

import android.util.Log
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.net.Http
import io.github.deskezz_exe.reanyphone.setup.Agent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException

/** The versions of an agent's npm package: the one installed inside Linux and the one npm calls latest. */
object NpmVersions {
    private val json = Json { ignoreUnknownKeys = true }

    /** The version in the package.json of [agent] installed in [optDir], if it is there. */
    fun installed(paths: LinuxPaths, agent: Agent, optDir: String = agent.optDir): String? {
        val file = File(paths.rootfs, optDir.removePrefix("/") + "/lib/node_modules/${agent.npmPackage}/package.json")
        if (!file.isFile) return null
        return try {
            json.parseToJsonElement(file.readText()).jsonObject["version"]?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }

    /** The version npm calls latest, or null when npm cannot be reached. */
    suspend fun latest(agent: Agent): String? = try {
        val text = Http.fetchText(
            "https://registry.npmjs.org/${agent.npmPackage}",
            mapOf("Accept" to "application/vnd.npm.install-v1+json"),
        )
        json.parseToJsonElement(text).jsonObject["dist-tags"]?.jsonObject?.get("latest")?.jsonPrimitive?.content
    } catch (e: IOException) {
        Log.i(TAG, "Could not ask npm about ${agent.npmPackage}: $e")
        null
    }

    private const val TAG = "NpmVersions"
}
