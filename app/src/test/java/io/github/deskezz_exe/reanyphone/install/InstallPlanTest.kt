package io.github.deskezz_exe.reanyphone.install

import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.Selection
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class InstallPlanTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val manifest = EnvironmentManifest.parse(
        """
        {
          "version": 3,
          "parts": {
            "base": {"url": "https://x/base", "size": 400, "sha256": "a", "unpackedSize": 1000, "entries": 10},
            "opencode": {"url": "https://x/oc", "size": 50, "sha256": "b", "unpackedSize": 200, "entries": 2},
            "deepseek": {"url": "https://x/ds", "size": 80, "sha256": "c", "unpackedSize": 300, "entries": 5},
            "whisper": {"url": "https://x/w", "size": 5, "sha256": "d", "unpackedSize": 20, "entries": 3}
          },
          "components": {"node": "24"},
          "somethingNew": true
        }
        """,
    )

    private fun paths() = LinuxPaths(File("/native"), folder.newFolder("linux"), folder.newFolder("home"))

    @Test
    fun `a new device downloads and unpacks every part it needs`() {
        val plan = InstallPlan(manifest, Selection(Agent.DeepSeek, setOf(SpeechModel.GigaAM)), paths(), installed = null)

        assertTrue(plan.replacesLinux)
        assertEquals(listOf("base", "deepseek", "whisper"), plan.parts)
        val downloads = plan.tasks.filterIsInstance<InstallTask.Download>()
        assertEquals(
            listOf("https://x/base", "https://x/ds", "https://x/w") + SpeechModel.GigaAM.files.map { it.url },
            downloads.flatMap { task -> task.files.map { it.first.url } },
        )
        assertEquals(4, downloads.size)
        assertEquals(400 + 80 + 5 + SpeechModel.GigaAM.size, plan.downloadSize)
        assertEquals(listOf("base", "deepseek", "whisper"), plan.tasks.filterIsInstance<InstallTask.Unpack>().map { it.part })
        assertTrue(plan.tasks.last() is InstallTask.Check)
        assertTrue((plan.tasks.last() as InstallTask.Check).script.contains("dsh --version"))
    }

    @Test
    fun `without whisper neither the program nor a model is downloaded`() {
        val plan = InstallPlan(manifest, Selection(Agent.OpenCode), paths(), installed = null)

        assertEquals(listOf("base", "opencode"), plan.parts)
        assertEquals(450L, plan.downloadSize)
        assertFalse((plan.tasks.last() as InstallTask.Check).script.contains("whisper"))
    }

    @Test
    fun `an installed system with the parts is kept and only a missing model is downloaded`() {
        val installed = InstalledParts(3, setOf("base", "opencode", "whisper"))
        val plan = InstallPlan(manifest, Selection(Agent.OpenCode, setOf(SpeechModel.Whisper)), paths(), installed)

        assertFalse(plan.replacesLinux)
        assertEquals(
            listOf(SpeechModel.Whisper.files.single().url),
            plan.tasks.filterIsInstance<InstallTask.Download>().flatMap { task -> task.files.map { it.first.url } },
        )
        assertTrue(plan.tasks.none { it is InstallTask.Unpack })
    }

    @Test
    fun `a model already on the device is not downloaded again`() {
        val paths = paths()
        val model = SpeechModel.Whisper
        model.dir(paths).mkdirs()
        java.io.RandomAccessFile(model.target(paths, model.files.single()), "rw").use { it.setLength(model.size) }
        val installed = InstalledParts(3, setOf("base", "opencode", "whisper"))
        val plan = InstallPlan(manifest, Selection(Agent.OpenCode, setOf(SpeechModel.Whisper)), paths, installed)

        assertEquals(0L, plan.downloadSize)
    }

    @Test
    fun `an older system is installed again with every part it had`() {
        val plan = InstallPlan(
            manifest,
            Selection(Agent.OpenCode),
            paths(),
            InstalledParts(2, setOf("base", "opencode", "deepseek")),
        )

        assertTrue(plan.replacesLinux)
        assertEquals(listOf("base", "opencode", "deepseek"), plan.parts)
        assertEquals(listOf("base", "opencode", "deepseek"), plan.tasks.filterIsInstance<InstallTask.Unpack>().map { it.part })
    }

    @Test
    fun `another agent is added to the installed system without unpacking it again`() {
        val installed = InstalledParts(3, setOf("base", "opencode"))
        val plan = InstallPlan(manifest, Selection(Agent.DeepSeek), paths(), installed)

        assertFalse(plan.replacesLinux)
        assertEquals(listOf("base", "deepseek", "opencode"), plan.parts)
        assertEquals(listOf("deepseek"), plan.added)
        assertEquals(
            listOf("https://x/ds"),
            plan.tasks.filterIsInstance<InstallTask.Download>().flatMap { task -> task.files.map { it.first.url } },
        )
        assertEquals(80L, plan.downloadSize)
        val script = (plan.tasks.last() as InstallTask.Check).script
        assertTrue(script.contains("dsh --version") && script.contains("opencode --version"))
    }

    @Test
    fun `the installed parts are written and read back`() {
        val rootfs = folder.newFolder("rootfs")
        GuestSetup.writeInstalled(rootfs, InstalledParts(3, setOf("opencode", "base")))

        assertEquals(InstalledParts(3, setOf("base", "opencode")), GuestSetup.read(File(rootfs, "etc/reanyphone/installed")))
        assertNull(GuestSetup.read(File(rootfs, "missing")))
    }

    @Test
    fun `progress weighs downloads most and knows the time left`() {
        val progress = InstallProgress(
            steps = emptyList(),
            downloaded = 500,
            toDownload = 1000,
            unpacked = 0,
            toUnpack = 10,
            checked = false,
            bytesPerSecond = 100,
        )

        assertEquals(0.375f, progress.fraction, 0.001f)
        assertEquals(5L, progress.secondsLeft)
    }
}
