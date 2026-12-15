package io.github.deskezz_exe.reanyphone.linux

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** One member of a tar archive. [mode] holds the permission bits, [modifiedAt] is in seconds since 1970. */
data class TarEntry(
    val name: String,
    val type: Type,
    val mode: Int,
    val size: Long,
    val modifiedAt: Long,
    val linkName: String,
) {
    enum class Type { File, Directory, SymbolicLink, HardLink, Other }
}

/**
 * Reads a tar stream member by member. Supports what Linux root file systems use in practice:
 * ustar, GNU long names and the pax `path`, `linkpath`, `size` and `mtime` records.
 *
 * Call [next], then read the content of a file through [read]; whatever is left unread is skipped.
 */
class TarReader(private val input: InputStream) {
    private val header = ByteArray(BLOCK)
    private var contentLeft = 0L
    private var padding = 0L

    /** Moves to the next member; null at the end of the archive. */
    fun next(): TarEntry? {
        var longName: String? = null
        var longLink: String? = null
        var pax = emptyMap<String, String>()
        while (true) {
            skip(contentLeft + padding)
            contentLeft = 0
            padding = 0
            if (!readHeader()) return null

            val size = pax["size"]?.toLongOrNull() ?: number(124, 12)
            if (size < 0) throw IOException("Corrupt tar header: negative size")
            contentLeft = size
            padding = (BLOCK - size % BLOCK) % BLOCK

            when (val flag = header[156].toInt().toChar()) {
                'L' -> longName = readMetadata().trimEnd('\u0000')
                'K' -> longLink = readMetadata().trimEnd('\u0000')
                'x' -> pax = parsePax(readMetadataBytes())
                'g' -> Unit
                else -> {
                    val prefix = if (isUstar()) text(345, 155) else ""
                    val shortName = text(0, 100)
                    val name = pax["path"] ?: longName
                        ?: if (prefix.isEmpty()) shortName else "$prefix/$shortName"
                    return TarEntry(
                        name = name,
                        type = typeOf(flag, name),
                        mode = number(100, 8).toInt() and 0xFFF,
                        size = size,
                        modifiedAt = pax["mtime"]?.substringBefore('.')?.toLongOrNull() ?: number(136, 12),
                        linkName = pax["linkpath"] ?: longLink ?: text(157, 100),
                    )
                }
            }
        }
    }

    /** Reads content of the current member; -1 once it is exhausted. */
    fun read(buffer: ByteArray): Int {
        if (contentLeft == 0L) return -1
        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), contentLeft).toInt())
        if (read < 0) throw EOFException("The archive ends in the middle of a file")
        contentLeft -= read
        return read
    }

    /** Fills [header]; false at the end marker (a zero block) or at the end of the stream. */
    private fun readHeader(): Boolean {
        var filled = 0
        while (filled < BLOCK) {
            val read = input.read(header, filled, BLOCK - filled)
            if (read < 0) {
                if (filled == 0) return false
                throw EOFException("The archive ends in the middle of a header")
            }
            filled += read
        }
        if (header.all { it.toInt() == 0 }) return false
        val sum = header.indices.sumOf { i -> if (i in 148 until 156) 32 else header[i].toInt() and 0xFF }
        if (sum.toLong() != number(148, 8)) throw IOException("Corrupt tar header: wrong checksum")
        return true
    }

    private fun typeOf(flag: Char, name: String) = when (flag) {
        '0', '\u0000', '7' -> if (name.endsWith("/")) TarEntry.Type.Directory else TarEntry.Type.File
        '1' -> TarEntry.Type.HardLink
        '2' -> TarEntry.Type.SymbolicLink
        '5' -> TarEntry.Type.Directory
        else -> TarEntry.Type.Other
    }

    private fun isUstar() = text(257, 6) == "ustar"

    private fun text(offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && header[end].toInt() != 0) end++
        return String(header, offset, end - offset, Charsets.UTF_8)
    }

    /** Octal digits, or a big-endian binary number if the top bit is set (GNU, for large values). */
    private fun number(offset: Int, length: Int): Long {
        if (header[offset].toInt() and 0x80 != 0) {
            var value = (header[offset].toInt() and 0x7F).toLong()
            for (i in offset + 1 until offset + length) value = (value shl 8) or (header[i].toLong() and 0xFF)
            return value
        }
        val digits = text(offset, length).trim()
        if (digits.isEmpty()) return 0
        return digits.toLongOrNull(8) ?: throw IOException("Corrupt tar header: bad number")
    }

    private fun readMetadata() = String(readMetadataBytes(), Charsets.UTF_8)

    private fun readMetadataBytes(): ByteArray {
        if (contentLeft > MAX_METADATA) throw IOException("Corrupt tar header: oversized metadata")
        val bytes = ByteArray(contentLeft.toInt())
        var filled = 0
        while (filled < bytes.size) {
            val read = input.read(bytes, filled, bytes.size - filled)
            if (read < 0) throw EOFException("The archive ends in the middle of metadata")
            filled += read
        }
        contentLeft = 0
        return bytes
    }

    /** Records look like `<length of the whole record> <key>=<value>\n`; the length counts bytes. */
    private fun parsePax(bytes: ByteArray): Map<String, String> {
        val records = mutableMapOf<String, String>()
        var start = 0
        while (start < bytes.size && bytes[start].toInt() != 0) {
            var space = start
            while (space < bytes.size && bytes[space] != ' '.code.toByte()) space++
            val length = String(bytes, start, space - start, Charsets.US_ASCII).toIntOrNull()
            if (length == null || length <= space - start + 1 || start + length > bytes.size) {
                throw IOException("Corrupt pax record")
            }
            val record = String(bytes, space + 1, start + length - space - 2, Charsets.UTF_8)
            records[record.substringBefore('=')] = record.substringAfter('=', "")
            start += length
        }
        return records
    }

    private fun skip(count: Long) {
        var left = count
        while (left > 0) {
            val read = input.read(skipBuffer, 0, minOf(skipBuffer.size.toLong(), left).toInt())
            if (read < 0) throw EOFException("The archive ends in the middle of a file")
            left -= read
        }
    }

    private val skipBuffer = ByteArray(16 * 1024)

    private companion object {
        const val BLOCK = 512
        const val MAX_METADATA = 1L shl 20
    }
}
