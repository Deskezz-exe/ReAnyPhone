package io.github.deskezz_exe.reanyphone.system

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class ProcessRole {
    /** The app itself: its screens and services. */
    App,

    /** The agent's server, which the app keeps running. */
    Agent,

    /** Anything else running in Linux: the agent's commands, background jobs, programs left behind. */
    Command,
}

/** One row of the list of what the app runs. */
data class AppProcess(
    val pid: Int,
    /** How deep in the tree the process sits, for indenting. */
    val depth: Int,
    val role: ProcessRole,
    val title: String,
    val command: String,
    val memoryBytes: Long,
    /** Share of the whole processor since the previous look, or null on the first look. */
    val cpuPercent: Int?,
    /** The process and everything it started; stopping it stops them all. */
    val family: List<Int>,
)

data class MemorySnapshot(
    val totalBytes: Long,
    val availableBytes: Long,
    /** What the app's own processes take, without the agent's page, which Android runs apart. */
    val appBytes: Long,
    /** True when Android is short of memory and starts closing apps. */
    val low: Boolean,
    val processes: List<AppProcess>,
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0)
}

/** Looks at the phone's memory and at the processes of the app and of its Linux. */
class MemoryMonitor(context: Context, private val paths: LinuxPaths) {
    private val activities = context.getSystemService(ActivityManager::class.java)
    private val table = ProcessTable()
    private val uid = Process.myUid()
    private val appPid = Process.myPid()
    private val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    private val ticksPerSecond = Os.sysconf(OsConstants._SC_CLK_TCK).coerceAtLeast(1)

    private var lastTime = 0L
    private var lastTicks = emptyMap<Int, Long>()

    /** Reads everything anew; meant to be called every few seconds, from one place at a time. */
    @Synchronized
    fun read(): MemorySnapshot {
        val info = ActivityManager.MemoryInfo().also(activities::getMemoryInfo)
        val entries = table.read(uid, always = appPid).map {
            if (it.pid == appPid) it.copy(memoryBytes = appMemory(it.memoryBytes)) else it
        }
        val now = SystemClock.elapsedRealtime()
        val seconds = (now - lastTime) / 1000.0
        val previous = lastTicks.takeIf { lastTime > 0 && seconds > 0 }
        val rows = ProcessTree.rows(entries, appPid, ::isProot) { entry ->
            val before = previous?.get(entry.pid) ?: return@rows null
            val used = (entry.cpuTicks - before).coerceAtLeast(0) / ticksPerSecond.toDouble()
            (used / seconds / cores * 100).toInt().coerceIn(0, 100)
        }
        lastTime = now
        lastTicks = entries.associate { it.pid to it.cpuTicks }
        return MemorySnapshot(
            totalBytes = info.totalMem,
            availableBytes = info.availMem,
            appBytes = entries.sumOf { it.memoryBytes },
            low = info.lowMemory || info.availMem < info.totalMem / LOW_SHARE,
            processes = rows,
        )
    }

    /** Asks [family] to end, then ends what is still running after a grace period. Never the app itself. */
    suspend fun stop(family: List<Int>) = withContext(Dispatchers.IO) {
        val targets = family.filter { it != appPid }
        // Children first, so a parent does not start new work in their place.
        targets.asReversed().filter { table.runsAs(it, uid) }.forEach { Process.sendSignal(it, OsConstants.SIGTERM) }
        repeat(STOP_CHECKS) {
            if (targets.none { table.runsAs(it, uid) }) return@withContext
            delay(STOP_CHECK_MS)
        }
        targets.filter { table.runsAs(it, uid) }.forEach(Process::killProcess)
    }

    private var appMemoryAt = 0L
    private var appMemoryBytes = 0L

    /**
     * The app's own memory as Android counts it, with the graphics of its screen, which /proc leaves out.
     * Counting it walks all of the app's memory, so it is done every quarter of a minute, not on every look.
     */
    private fun appMemory(fromProc: Long): Long {
        val now = SystemClock.elapsedRealtime()
        if (appMemoryAt == 0L || now - appMemoryAt >= APP_MEMORY_EVERY_MS) {
            val info = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            appMemoryBytes = info.totalPss * 1024L
            appMemoryAt = now
        }
        return maxOf(appMemoryBytes, fromProc)
    }

    private fun isProot(entry: ProcEntry) = entry.argv.firstOrNull() == paths.proot.path

    private companion object {
        /** Below a tenth of memory free, the bar warns. */
        const val LOW_SHARE = 10
        const val APP_MEMORY_EVERY_MS = 15_000L
        const val STOP_CHECKS = 15
        const val STOP_CHECK_MS = 200L
    }
}

/** Turns a flat list of processes into the rows the user sees. */
internal object ProcessTree {

    fun rows(
        entries: List<ProcEntry>,
        appPid: Int,
        isProot: (ProcEntry) -> Boolean,
        cpuPercent: (ProcEntry) -> Int?,
    ): List<AppProcess> {
        val known = entries.associateBy { it.pid }
        val children = entries.groupBy { it.parent }.mapValues { (_, list) -> list.sortedBy { it.pid } }
        // The app comes first; processes whose parent is gone, such as programs left behind, follow.
        val roots = entries.filter { it.parent !in known }.sortedBy { if (it.pid == appPid) -1 else it.pid }
        val rows = mutableListOf<AppProcess>()

        fun family(entry: ProcEntry): List<Int> =
            listOf(entry.pid) + children[entry.pid].orEmpty().flatMap(::family)

        fun visit(entry: ProcEntry, depth: Int, startedByAppLinux: Boolean) {
            // proot only carries the programs inside Linux: its children stand in its place.
            if (isProot(entry)) {
                val ownedByApp = entry.parent == appPid
                children[entry.pid].orEmpty().forEach { visit(it, depth, ownedByApp) }
                return
            }
            // A process that is ending has no command line; what it started still counts.
            if (entry.argv.isEmpty() && entry.pid != appPid) {
                children[entry.pid].orEmpty().forEach { visit(it, depth, false) }
                return
            }
            val role = when {
                entry.pid == appPid -> ProcessRole.App
                startedByAppLinux && isAgentServer(entry.argv) -> ProcessRole.Agent
                else -> ProcessRole.Command
            }
            rows += AppProcess(
                pid = entry.pid,
                depth = depth,
                role = role,
                title = if (role == ProcessRole.App) APP_TITLE else title(entry.argv),
                command = command(entry.argv),
                memoryBytes = entry.memoryBytes,
                cpuPercent = cpuPercent(entry),
                family = family(entry),
            )
            children[entry.pid].orEmpty().forEach { visit(it, depth + 1, false) }
        }

        roots.forEach { visit(it, 0, false) }
        return rows
    }

    /** The program's name; for a script, the interpreter and the script, such as `node dsh`. */
    fun title(argv: List<String>): String {
        val program = argv.firstOrNull()?.substringAfterLast('/').orEmpty().ifEmpty { "?" }
        if (program !in INTERPRETERS) return program
        val script = argv.drop(1).firstOrNull { !it.startsWith("-") } ?: return program
        return "$program ${script.substringAfterLast('/')}"
    }

    fun command(argv: List<String>): String =
        argv.joinToString(" ").replace(Regex("\\s+"), " ").trim().take(MAX_COMMAND)

    fun isAgentServer(argv: List<String>): Boolean {
        val names = argv.map { it.substringAfterLast('/') }
        return "dsh" in names || ("opencode" in names && "serve" in names)
    }

    private const val APP_TITLE = "ReAnyPhone"
    private const val MAX_COMMAND = 300
    private val INTERPRETERS = setOf("node", "bun", "python", "python3", "deno", "ruby", "perl")
}
