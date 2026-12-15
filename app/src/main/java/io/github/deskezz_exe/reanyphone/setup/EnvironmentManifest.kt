package io.github.deskezz_exe.reanyphone.setup

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One archive of the Linux environment, as described in `environment.json` of its release. */
@Serializable
data class EnvironmentPart(
    val url: String,
    val size: Long,
    val sha256: String,
    val unpackedSize: Long,
    val entries: Int,
)

/**
 * The parts of the Linux environment this version of the app works with. The file in the app's assets is
 * the `environment.json` of an `env-vN` release, copied as it is.
 */
@Serializable
data class EnvironmentManifest(
    val version: Int,
    val parts: Map<String, EnvironmentPart>,
    val components: Map<String, String> = emptyMap(),
) {
    fun part(name: String): EnvironmentPart = parts[name] ?: error("The environment has no part $name")

    companion object {
        const val BASE = "base"
        const val WHISPER = "whisper"

        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): EnvironmentManifest = json.decodeFromString(serializer(), text)

        fun load(context: Context): EnvironmentManifest =
            parse(context.assets.open("environment.json").bufferedReader().use { it.readText() })
    }
}
