package io.github.deskezz_exe.reanyphone.system

import org.junit.Assert.assertEquals
import org.junit.Test

class ProcessTreeTest {
    private val proot = "/data/app/x/lib/arm64/libproot.so"

    private fun entry(pid: Int, parent: Int, vararg argv: String) =
        ProcEntry(pid, parent, argv.toList(), memoryBytes = pid * 1000L, cpuTicks = 0)

    private fun rows(vararg entries: ProcEntry) =
        ProcessTree.rows(entries.toList(), appPid = 10, isProot = { it.argv.firstOrNull() == proot }) { null }

    @Test
    fun `hides proot and shows the agent with its commands under the app`() {
        val rows = rows(
            entry(10, 1, "io.github.deskezz_exe.reanyphone"),
            entry(20, 10, proot, "-r", "/rootfs", "sh", "-c", "exec dsh"),
            entry(21, 20, "node", "/usr/local/bin/dsh", "--profile", "web"),
            entry(30, 21, "/bin/bash", "-c", "ffmpeg -i a.mp4 b.mp4"),
            entry(31, 30, "ffmpeg", "-i", "a.mp4", "b.mp4"),
        )

        assertEquals(listOf(10, 21, 30, 31), rows.map { it.pid })
        assertEquals(listOf(0, 1, 2, 3), rows.map { it.depth })
        assertEquals(
            listOf(ProcessRole.App, ProcessRole.Agent, ProcessRole.Command, ProcessRole.Command),
            rows.map { it.role },
        )
        assertEquals(listOf("ReAnyPhone", "node dsh", "bash", "ffmpeg"), rows.map { it.title })
        assertEquals("stopping bash stops what it started", listOf(30, 31), rows[2].family)
        assertEquals("ffmpeg -i a.mp4 b.mp4", rows[3].command)
    }

    @Test
    fun `knows the OpenCode server`() {
        val rows = rows(
            entry(10, 1, "app"),
            entry(20, 10, proot),
            entry(21, 20, "/usr/local/bin/opencode", "serve", "--port", "1"),
            entry(22, 21, "/usr/local/bin/opencode", "run", "x"),
        )
        assertEquals(listOf(ProcessRole.App, ProcessRole.Agent, ProcessRole.Command), rows.map { it.role })
    }

    @Test
    fun `programs left behind by an earlier run are shown and can be stopped`() {
        val rows = rows(
            entry(10, 1, "app"),
            entry(40, 1, proot),
            entry(41, 40, "node", "/usr/local/bin/dsh"),
        )
        assertEquals(listOf(10, 41), rows.map { it.pid })
        assertEquals("not the agent the app runs now", ProcessRole.Command, rows[1].role)
        assertEquals(0, rows[1].depth)
    }

    @Test
    fun `a process that is ending is skipped, its children are not`() {
        val rows = rows(entry(10, 1, "app"), entry(50, 10), entry(51, 50, "sleep", "9"))
        assertEquals(listOf(10, 51), rows.map { it.pid })
    }

    @Test
    fun `titles name scripts by their interpreter and file`() {
        assertEquals("python3 transcribe.py", ProcessTree.title(listOf("python3", "-u", "/root/transcribe.py")))
        assertEquals("whisper-cli", ProcessTree.title(listOf("/opt/whisper/bin/whisper-cli", "-m", "x")))
        assertEquals("node", ProcessTree.title(listOf("node")))
    }
}
