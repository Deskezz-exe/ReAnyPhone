package io.github.deskezz_exe.reanyphone.speech

import android.util.Log
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import java.io.File
import java.io.IOException

/**
 * The speech commands in Linux (gigaam and the app's speech server). The environment brings them; the app
 * writes its own copy over them, so that an update of the app brings their changes without a new environment.
 */
object SpeechScripts {
    const val DIR = "/opt/speech"
    private val FILES = listOf("lib.mjs", "gigaam.mjs", "server.mjs")

    /**
     * Does nothing where speech recognition is not installed. If writing fails, the environment's copy stays.
     * Call off the main thread.
     */
    fun install(paths: LinuxPaths, asset: (String) -> ByteArray) {
        val folder = File(paths.rootfs, DIR.removePrefix("/"))
        if (!folder.isDirectory) return
        try {
            FILES.forEach { name ->
                val bytes = asset("speech/$name")
                val file = File(folder, name)
                if (!file.isFile || !file.readBytes().contentEquals(bytes)) file.writeBytes(bytes)
            }
        } catch (e: IOException) {
            Log.w("SpeechScripts", "Could not update the speech commands", e)
        }
    }
}
