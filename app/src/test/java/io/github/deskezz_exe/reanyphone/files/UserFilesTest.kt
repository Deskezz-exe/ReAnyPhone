package io.github.deskezz_exe.reanyphone.files

import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class UserFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `deleting a folder removes a link inside it but not what the link points to`() {
        val outside = folder.newFolder("outside")
        File(outside, "keep.txt").writeText("keep")
        val dir = folder.newFolder("work")
        File(dir, "a/b").mkdirs()
        File(dir, "a/b/file.txt").writeText("x")
        try {
            Files.createSymbolicLink(File(dir, "link").toPath(), outside.toPath())
        } catch (e: Exception) {
            // Windows lets only some users make links; Linux, where CI runs, always does.
            Assume.assumeNoException(e)
        }

        UserFiles.delete(dir)

        assertFalse(dir.exists())
        assertTrue(File(outside, "keep.txt").isFile)
    }

    @Test
    fun `a free name gets a number before the extension`() {
        val dir = folder.newFolder("names")
        File(dir, "clip.mp4").writeText("1")
        File(dir, "clip (1).mp4").writeText("2")

        assertEquals("clip (2).mp4", UserFiles.freeName(dir, "clip.mp4").name)
        assertEquals("other.mp4", UserFiles.freeName(dir, "other.mp4").name)
    }

    @Test
    fun `cleanup offers caches and big files but not the agents' settings`() {
        val base = folder.newFolder("app")
        val paths = LinuxPaths(File(base, "lib"), File(base, "linux"), File(base, "home"))
        File(paths.userHome, ".cache/pip").mkdirs()
        File(paths.userHome, ".cache/pip/wheel").writeBytes(ByteArray(1000))
        File(paths.userHome, ".config/opencode").mkdirs()
        File(paths.userHome, ".config/opencode/opencode.jsonc").writeBytes(ByteArray(1000))
        File(paths.userHome, "workspace").mkdirs()
        java.io.RandomAccessFile(File(paths.userHome, "workspace/video.mp4"), "rw").use { it.setLength(30L * 1024 * 1024) }
        File(paths.userHome, ".local/share/whisper").mkdirs()
        File(paths.userHome, ".local/share/whisper/ggml-small.bin").writeBytes(ByteArray(10))

        val items = Cleanup(paths).scan(downloadsBusy = false)

        assertEquals(setOf("caches", "models", "file:" + File(paths.userHome, "workspace/video.mp4").path), items.map { it.id }.toSet())
        assertTrue(items.single { it.id == "caches" }.selected)
        assertFalse(items.single { it.id.startsWith("file:") }.selected)
        assertTrue(items.none { item -> item.files.any { it.path.contains(".config") } })
    }
}
