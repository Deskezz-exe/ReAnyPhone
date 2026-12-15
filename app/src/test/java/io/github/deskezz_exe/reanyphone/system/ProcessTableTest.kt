package io.github.deskezz_exe.reanyphone.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProcessTableTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun process(proc: File, pid: Int, uid: Int, parent: Int, argv: List<String>, rssKb: Long, pssKb: Long?) {
        val dir = File(proc, "$pid").apply { mkdirs() }
        File(dir, "status").writeText(
            "Name:\t${argv.firstOrNull()}\nState:\tS (sleeping)\nPPid:\t$parent\n" +
                "Uid:\t$uid\t$uid\t$uid\t$uid\nVmRSS:\t  $rssKb kB\n",
        )
        File(dir, "cmdline").writeBytes(argv.joinToString("") { "$it\u0000" }.toByteArray())
        File(dir, "stat").writeText("$pid (my (odd) name) S $parent 1 1 0 -1 0 0 0 0 0 30 12 0 0 20 0 1 0 1 0 0\n")
        if (pssKb != null) File(dir, "smaps_rollup").writeText("5a0-7ff ---p 0 00:00 0 [rollup]\nRss: $rssKb kB\nPss: $pssKb kB\n")
    }

    @Test
    fun `reads only the given user's processes, with their share of memory`() {
        val proc = folder.newFolder("proc")
        process(proc, 100, uid = 10298, parent = 1, argv = listOf("app"), rssKb = 300_000, pssKb = 200_000)
        process(proc, 101, uid = 10298, parent = 100, argv = listOf("node", "/usr/local/bin/dsh"), rssKb = 50, pssKb = null)
        process(proc, 200, uid = 1000, parent = 1, argv = listOf("system_server"), rssKb = 9, pssKb = 9)
        File(proc, "self").mkdirs()

        val entries = ProcessTable(proc) { null }.read(10298).sortedBy { it.pid }

        assertEquals(listOf(100, 101), entries.map { it.pid })
        assertEquals(200_000L * 1024, entries[0].memoryBytes)
        assertEquals("the resident size where the share is hidden", 50L * 1024, entries[1].memoryBytes)
        assertEquals(listOf("node", "/usr/local/bin/dsh"), entries[1].argv)
        assertEquals(100, entries[1].parent)
        assertEquals(42L, entries[0].cpuTicks)
    }

    @Test
    fun `skips folders of other owners without reading them, except the one asked for`() {
        val proc = folder.newFolder("proc")
        process(proc, 100, uid = 10298, parent = 1, argv = listOf("app"), rssKb = 1, pssKb = null)
        process(proc, 101, uid = 10298, parent = 100, argv = listOf("sleep"), rssKb = 1, pssKb = null)
        val owners = mapOf("100" to 0, "101" to 10298)
        val entries = ProcessTable(proc) { owners[it.name] }.read(10298, always = 100)
        assertEquals(listOf(100, 101), entries.map { it.pid }.sorted())
        assertEquals(listOf(101), ProcessTable(proc) { owners[it.name] }.read(10298).map { it.pid })
    }

    @Test
    fun `knows whether a number still belongs to the user`() {
        val proc = folder.newFolder("proc")
        process(proc, 100, uid = 10298, parent = 1, argv = listOf("app"), rssKb = 1, pssKb = null)
        val table = ProcessTable(proc) { null }
        assertTrue(table.runsAs(100, 10298))
        assertFalse(table.runsAs(100, 10299))
        assertFalse(table.runsAs(555, 10298))
    }

    @Test
    fun `the processor time counts from the end of the name`() {
        assertEquals(42L, ProcParsing.cpuTicks("7 (a) b) R 1 1 1 0 -1 0 0 0 0 0 30 12 0 0"))
        assertNull(ProcParsing.cpuTicks("7 (short) R 1"))
    }
}
