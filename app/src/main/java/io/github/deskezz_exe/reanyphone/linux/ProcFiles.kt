package io.github.deskezz_exe.reanyphone.linux

import java.io.File
import java.io.IOException

/**
 * Stand-ins for files in /proc that Android hides from apps. Programs read them to count processors or
 * to learn the load of the system, and some fail when they are missing.
 */
class ProcFiles(private val directory: File, private val processors: Int) {

    /** proot bindings for those files the app cannot read on this device. */
    fun bindings(): List<String> = contents().mapNotNull { (name, content) ->
        if (isReadable(File("/proc", name))) return@mapNotNull null
        val file = File(directory, name)
        if (!file.isFile) {
            directory.mkdirs()
            file.writeText(content)
        }
        "${file.path}:/proc/$name"
    }

    internal fun contents(): Map<String, String> = mapOf(
        "stat" to buildString {
            append("cpu  ${1_000L * processors} 0 ${1_000L * processors} ${100_000L * processors} 0 0 0 0 0 0\n")
            repeat(processors) { append("cpu$it 1000 0 1000 100000 0 0 0 0 0 0\n") }
            append("intr 0\nctxt 0\nbtime 1700000000\nprocesses 1\nprocs_running 1\nprocs_blocked 0\n")
        },
        "loadavg" to "0.10 0.10 0.10 1/100 1000\n",
        "uptime" to "1000.00 ${1_000L * processors}.00\n",
        "version" to "Linux version 6.1.0 (android) #1 SMP PREEMPT\n",
        "vmstat" to "nr_free_pages 100000\npgpgin 0\npgpgout 0\npswpin 0\npswpout 0\n",
    )

    private fun isReadable(file: File) = try {
        file.inputStream().use { it.read() >= 0 }
    } catch (_: IOException) {
        false
    }
}
