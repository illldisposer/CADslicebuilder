package ru.ytkab0bp.slicebeam.printer

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ServerSocket
import kotlin.concurrent.thread

class Cc2FileTransferTest {
    private val server = ServerSocket(0)
    private val content = ByteArray(300_000) { (it % 251).toByte() }
    @Volatile private var status = "200 OK"
    @Volatile private var request = ""

    init {
        thread(isDaemon = true) {
            runCatching {
                while (true) server.accept().use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    request = reader.readLine()
                    while (reader.readLine().orEmpty().isNotEmpty()) Unit
                    s.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Length: ${content.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(content)
                        flush()
                    }
                }
            }
        }
    }

    @After fun close() = server.close()

    private fun load(size: Long, storage: Cc2Storage = Cc2Storage.LOCAL, go: (Long) -> Boolean = { true }): ByteArray {
        val out = ByteArrayOutputStream()
        Cc2FileTransfer.download("127.0.0.1", "ab c", storage, Cc2File("Teil 1ä.gcode", size, 0, 0, 0), out, server.localPort, go)
        return out.toByteArray()
    }

    @Test fun downloadIsComplete() {
        assertArrayEquals(content, load(content.size.toLong()))
        assertEquals("GET /download?file_name=Teil%201%C3%A4.gcode&X-Token=ab%20c HTTP/1.1", request)
        load(0, Cc2Storage.USB)
        assertTrue(request, request.startsWith("GET /download/udisk?file_name="))
    }

    @Test fun wrongLengthErrorPageAndStopFail() {
        assertThrows(IOException::class.java) { load(content.size + 1L) }
        assertThrows(Cc2FileTransfer.Stopped::class.java) { load(content.size.toLong()) { false } }
        status = "404 Not Found"
        assertThrows(IOException::class.java) { load(content.size.toLong()) }
    }

    @Test fun startFromUsbNamesTheStick() {
        val params = Cc2StartPlan.params("a.gcode", true, true, emptyList(), Cc2Storage.USB)
        assertEquals("u-disk", params["storage_media"].asString)
        assertEquals("local", Cc2StartPlan.params("a.gcode", true, true, emptyList())["storage_media"].asString)
    }
}
