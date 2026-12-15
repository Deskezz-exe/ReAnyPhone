package io.github.deskezz_exe.reanyphone.system

import java.io.File
import java.io.IOException

/** A process as /proc describes it. */
data class ProcEntry(
    val pid: Int,
    val parent: Int,
    /** The program and its arguments; empty for a process that is ending. */
    val argv: List<String>,
    /** Memory the process alone accounts for (its share of shared pages), in bytes. */
    val memoryBytes: Long,
    /** Processor time used so far, in clock ticks. */
    val cpuTicks: Long,
)

/** Reads the processes of one user from /proc. Android shows an app only its own processes anyway. */
class ProcessTable(private val proc: File = File("/proc")) {

    fun read(uid: Int): List<ProcEntry> =
        proc.listFiles().orEmpty().mapNotNull { dir -> dir.name.toIntOrNull()?.let { read(it, dir, uid) } }

    /** Whether [pid] still runs as [uid]: numbers are reused, so a stop checks before every signal. */
    fun runsAs(pid: Int, uid: Int): Boolean =
        text(File(proc, "$pid/status"))?.let(ProcParsing::status)?.uid == uid

    private fun read(pid: Int, dir: File, uid: Int): ProcEntry? {
        val status = text(File(dir, "status"))?.let(ProcParsing::status) ?: return null
        if (status.uid != uid) return null
        // The share of shared pages is more honest than the resident size, which counts libraries
        // once for every process that maps them.
        val pss = text(File(dir, "smaps_rollup"))?.let(ProcParsing::pssKb)
        return ProcEntry(
            pid = pid,
            parent = status.parent,
            argv = bytes(File(dir, "cmdline"))?.let(ProcParsing::argv).orEmpty(),
            memoryBytes = (pss ?: status.rssKb) * 1024,
            cpuTicks = text(File(dir, "stat"))?.let(ProcParsing::cpuTicks) ?: 0,
        )
    }

    // A process can end between listing and reading; it then simply drops out.
    private fun text(file: File): String? = try {
        file.readText()
    } catch (_: IOException) {
        null
    }

    private fun bytes(file: File): ByteArray? = try {
        file.readBytes()
    } catch (_: IOException) {
        null
    }
}

/** The parts of /proc files the app needs. */
internal object ProcParsing {
    data class Status(val uid: Int, val parent: Int, val rssKb: Long)

    fun status(text: String): Status? {
        var uid: Int? = null
        var parent: Int? = null
        var rss = 0L
        for (line in text.lineSequence()) {
            when {
                line.startsWith("Uid:") -> uid = line.fields().getOrNull(1)?.toIntOrNull()
                line.startsWith("PPid:") -> parent = line.fields().getOrNull(1)?.toIntOrNull()
                line.startsWith("VmRSS:") -> rss = line.fields().getOrNull(1)?.toLongOrNull() ?: 0
            }
        }
        return Status(uid ?: return null, parent ?: return null, rss)
    }

    fun pssKb(smapsRollup: String): Long? = smapsRollup.lineSequence()
        .firstOrNull { it.startsWith("Pss:") }
        ?.fields()?.getOrNull(1)?.toLongOrNull()

    /** User and system time; the name before them may hold spaces and brackets, so fields count from its end. */
    fun cpuTicks(stat: String): Long? {
        val fields = stat.substringAfterLast(')').trim().split(' ')
        // After the name: state is field 3 of the whole line, utime 14 and stime 15.
        val user = fields.getOrNull(11)?.toLongOrNull() ?: return null
        val system = fields.getOrNull(12)?.toLongOrNull() ?: return null
        return user + system
    }

    fun argv(cmdline: ByteArray): List<String> =
        String(cmdline).split('\u0000').dropLastWhile { it.isEmpty() }

    private fun String.fields() = trim().split(Regex("\\s+"))
}
