package io.github.deskezz_exe.reanyphone.linux

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException

class TarReaderTest {
    private fun reader(fixture: TarFixture) = TarReader(fixture.bytes().inputStream())

    private fun TarReader.content(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(100)
        while (true) {
            val read = read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
        }
    }

    @Test
    fun `reads files, directories and links`() {
        val big = ByteArray(1500) { it.toByte() }
        val tar = reader(
            TarFixture()
                .add("usr/", flag = '5', mode = 0b111_101_101)
                .add("usr/big", content = big, mode = 0b100_111_101_101)
                .add("bin", flag = '2', link = "usr/bin")
                .add("usr/big2", flag = '1', link = "usr/big")
                .add("dev/null", flag = '3'),
        )

        assertEquals(TarEntry("usr/", TarEntry.Type.Directory, 0b111_101_101, 0, 1_700_000_000, ""), tar.next())
        val file = tar.next()!!
        assertEquals(TarEntry.Type.File, file.type)
        assertEquals(1500, file.size)
        assertEquals(0b100_111_101_101, file.mode)
        assertArrayEquals(big, tar.content())
        tar.next()!!.let {
            assertEquals(TarEntry.Type.SymbolicLink, it.type)
            assertEquals("usr/bin", it.linkName)
        }
        assertEquals(TarEntry.Type.HardLink, tar.next()!!.type)
        assertEquals(TarEntry.Type.Other, tar.next()!!.type)
        assertNull(tar.next())
    }

    @Test
    fun `skips content that was not read`() {
        val tar = reader(TarFixture().add("a", content = ByteArray(700)).add("b", content = byteArrayOf(7)))
        tar.next()
        assertEquals("b", tar.next()!!.name)
        assertArrayEquals(byteArrayOf(7), tar.content())
    }

    @Test
    fun `joins the ustar prefix`() {
        assertEquals("some/dir/file", reader(TarFixture().add("file", prefix = "some/dir")).next()!!.name)
    }

    @Test
    fun `supports GNU long names`() {
        val name = "dir/" + "n".repeat(200)
        val link = "l".repeat(150)
        val tar = reader(
            TarFixture()
                .add("././@LongLink", flag = 'L', content = (name + "\u0000").toByteArray())
                .add("././@LongLink", flag = 'K', content = (link + "\u0000").toByteArray())
                .add("short", flag = '2', link = "short")
                .add("next"),
        )
        val entry = tar.next()!!
        assertEquals(name, entry.name)
        assertEquals(link, entry.linkName)
        assertEquals("next", tar.next()!!.name)
    }

    @Test
    fun `supports pax records with non-ASCII names`() {
        val body = "path=имя/файл\n"
        // The length counts itself: 2 digits, a space and the body in bytes.
        val record = "${body.toByteArray().size + 3} $body"
        val tar = reader(
            TarFixture()
                .add("pax", flag = 'x', content = (record + "20 mtime=1234567.89\n").toByteArray())
                .add("x"),
        )
        val entry = tar.next()!!
        assertEquals("имя/файл", entry.name)
        assertEquals(1234567, entry.modifiedAt)
    }

    @Test
    fun `rejects damaged archives`() {
        val bytes = TarFixture().add("a", content = ByteArray(600)).bytes()
        val wrongHeader = bytes.copyOf().also { it[0] = 'b'.code.toByte() }
        assertThrows(IOException::class.java) { TarReader(wrongHeader.inputStream()).next() }

        val truncated = TarReader(bytes.copyOf(800).inputStream())
        truncated.next()
        assertThrows(EOFException::class.java) { truncated.content() }
    }
}
