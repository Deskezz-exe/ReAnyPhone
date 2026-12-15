package io.github.deskezz_exe.reanyphone.linux

import java.io.ByteArrayOutputStream

/** Builds small tar archives for tests. */
class TarFixture {
    private val out = ByteArrayOutputStream()

    fun add(
        name: String,
        flag: Char = '0',
        content: ByteArray = ByteArray(0),
        mode: Int = 0b110_100_100,
        link: String = "",
        prefix: String = "",
        sizeField: Long = content.size.toLong(),
    ) = apply {
        val header = ByteArray(512)
        fun put(offset: Int, text: String) = text.toByteArray().copyInto(header, offset)
        put(0, name)
        put(100, "%07o".format(mode))
        put(108, "0000000")
        put(116, "0000000")
        put(124, "%011o".format(sizeField))
        put(136, "%011o".format(1_700_000_000L))
        header[156] = flag.code.toByte()
        put(157, link)
        put(257, "ustar")
        put(263, "00")
        put(345, prefix)
        (148 until 156).forEach { header[it] = ' '.code.toByte() }
        put(148, "%06o".format(header.sumOf { it.toInt() and 0xFF }))
        header[154] = 0
        out.write(header)
        out.write(content)
        out.write(ByteArray((512 - content.size % 512) % 512))
    }

    fun bytes(): ByteArray = out.toByteArray() + ByteArray(1024)
}
