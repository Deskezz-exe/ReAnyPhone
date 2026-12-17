package io.github.deskezz_exe.reanyphone.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class RootfsExtractorTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun extract(fixture: TarFixture): File =
        File(temp.root, "rootfs").also { RootfsExtractor.extract(fixture.bytes().inputStream(), it) }

    /** Creating symbolic links needs extra rights on some systems. */
    private fun assumeSymlinks() {
        val works = runCatching {
            Files.createSymbolicLink(File(temp.root, "probe").toPath(), temp.root.toPath())
        }.isSuccess
        assumeTrue(works)
    }

    @Test
    fun `unpacks files and turns hard links into copies`() {
        val root = extract(
            TarFixture()
                .add("./", flag = '5')
                .add("./etc/", flag = '5')
                .add("./etc/name", content = "debian".toByteArray())
                .add("./etc/copy", flag = '1', link = "./etc/name")
                .add("./etc/null", flag = '3'),
        )
        assertEquals("debian", File(root, "etc/name").readText())
        assertEquals("debian", File(root, "etc/copy").readText())
        assertFalse(File(root, "etc/null").exists())
    }

    @Test
    fun `refuses paths that leave the root`() {
        listOf("../evil", "a/../../evil", "/evil").forEach { name ->
            assertThrows(name, IOException::class.java) { extract(TarFixture().add(name)) }
        }
        assertFalse(File(temp.root, "evil").exists())
    }

    @Test
    fun `refuses to write through a link that leaves the root`() {
        assumeSymlinks()
        val outside = temp.newFolder("outside")
        assertThrows(IOException::class.java) {
            extract(TarFixture().add("out", flag = '2', link = outside.path).add("out/evil"))
        }
        assertEquals(0, outside.list()!!.size)
    }

    @Test
    fun `creates folders that the archive does not list`() {
        val root = extract(TarFixture().add("package/bin/tool", content = "x".toByteArray()))
        assertEquals("x", File(root, "package/bin/tool").readText())
    }

    @Test
    fun `does not create folders behind a link that leaves the root`() {
        assumeSymlinks()
        val outside = temp.newFolder("outside")
        assertThrows(IOException::class.java) {
            extract(TarFixture().add("out", flag = '2', link = outside.path).add("out/new/evil"))
        }
        assertEquals(0, outside.list()!!.size)
    }

    @Test
    fun `deletes links without touching what they point to`() {
        assumeSymlinks()
        val outside = temp.newFolder("outside")
        File(outside, "keep").writeText("")
        val root = extract(TarFixture().add("dir/", flag = '5').add("dir/out", flag = '2', link = outside.path))
        RootfsExtractor.delete(root)
        assertFalse(root.exists())
        assertTrue(File(outside, "keep").exists())
    }

    @Test
    fun `deletes folders that shut out their owner`() {
        val root = temp.newFolder("locked-root")
        assumeTrue("posix" in root.toPath().fileSystem.supportedFileAttributeViews())
        val locked = File(root, "sdcard").apply { mkdir() }
        val readOnly = File(root, "go/pkg").apply { mkdirs() }
        File(readOnly, "file").writeText("x")
        Files.setPosixFilePermissions(readOnly.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"))
        Files.setPosixFilePermissions(locked.toPath(), PosixFilePermissions.fromString("---------"))

        RootfsExtractor.delete(root)

        assertFalse(root.exists())
    }

    @Test
    fun `converts mode bits`() {
        fun text(mode: Int) = PosixFilePermissions.toString(RootfsExtractor.permissionsOf(mode))
        assertEquals("rwxr-xr-x", text(0b111_101_101))
        assertEquals("rw-r-----", text(0b100_110_100_000))
    }
}
