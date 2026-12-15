package io.github.deskezz_exe.reanyphone.net

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress

class ResumableDownloadTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(300_000) { (it * 31).toByte() }
    private val ranges = mutableListOf<String?>()
    private var supportsRanges = true
    private var sendAtMost = Int.MAX_VALUE
    private lateinit var server: HttpServer
    private lateinit var target: File

    @Before
    fun setUp() {
        target = File(folder.root, "archive")
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            ranges += range
            val start = if (supportsRanges) range?.removeSurrounding("bytes=", "-")?.toInt() ?: 0 else 0
            val body = content.copyOfRange(start, content.size)
            exchange.sendResponseHeaders(if (start > 0) 206 else 200, body.size.toLong())
            try {
                exchange.responseBody.write(body, 0, minOf(body.size, sendAtMost))
                exchange.responseBody.flush()
                exchange.close()
            } catch (_: IOException) {
                // Expected when the connection is cut on purpose.
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.stop(0)

    private fun download() = runBlocking {
        val url = "http://${server.address.hostString}:${server.address.port}/archive"
        Http.downloadResumable(url, target, content.size.toLong()) {}
    }

    @Test
    fun `continues after the connection breaks`() {
        sendAtMost = 100_000
        assertTrue(runCatching { download() }.exceptionOrNull() is IOException)
        val kept = Http.partialOf(target).length()
        assertTrue("kept $kept bytes", kept in 1..100_000)

        sendAtMost = Int.MAX_VALUE
        download()

        assertEquals(listOf(null, "bytes=$kept-"), ranges)
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun `starts over if the server ignores the range`() {
        supportsRanges = false
        Http.partialOf(target).writeBytes(ByteArray(1_000))

        download()

        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun `does not download what is already complete`() {
        Http.partialOf(target).writeBytes(content)

        download()

        assertTrue(ranges.isEmpty())
        assertArrayEquals(content, target.readBytes())
    }
}
