package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.DataInputStream
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Talks to a small stand-in for the printer: HTTP for the serial number, MQTT for everything else. */
class Cc2ConnectionTest {
    private val http = ServerSocket(0)
    private val mqtt = ServerSocket(0)
    private val requests = CopyOnWriteArrayList<JsonObject>()
    private var connack = 0
    private var registerAnswer = "ok"
    private var httpStatus = "200 OK"
    private var answer: (JsonObject) -> String? = { "{\"error_code\":0}" }

    init {
        thread(isDaemon = true) {
            runCatching {
                while (true) http.accept().use { s ->
                    val r = s.getInputStream().bufferedReader()
                    val first = r.readLine()
                    while (r.readLine().orEmpty().isNotEmpty()) Unit
                    assertTrue(first, first.startsWith("GET /system/info?X-Token=Ab3dEf "))
                    val body = "{\"error_code\":0,\"system_info\":{\"sn\":\"SN123\"}}"
                    s.getOutputStream().write("HTTP/1.1 $httpStatus\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                }
            }
        }
        thread(isDaemon = true) {
            runCatching {
                val s = mqtt.accept()
                val input = DataInputStream(s.getInputStream())
                val out = s.getOutputStream()
                fun packet(): Pair<Int, ByteArray> {
                    val t = input.readUnsignedByte(); var n = 0; var shift = 0
                    while (true) { val b = input.readUnsignedByte(); n = n or ((b and 127) shl shift); shift += 7; if (b < 128) break }
                    return t to ByteArray(n).also { input.readFully(it) }
                }
                fun publish(topic: String, text: String, qos: Int = 0) {
                    val t = topic.toByteArray(); val p = text.toByteArray()
                    val n = 2 + t.size + p.size + (if (qos > 0) 2 else 0)
                    synchronized(out) {
                        out.write(0x30 or (qos shl 1))
                        var left = n
                        do { val b = left and 127; left = left shr 7; out.write(if (left > 0) b or 128 else b) } while (left > 0)
                        out.write(t.size shr 8); out.write(t.size and 255); out.write(t)
                        if (qos > 0) { out.write(0); out.write(7) }
                        out.write(p); out.flush()
                    }
                }
                val connect = String(packet().second, Charsets.ISO_8859_1)
                assertTrue(connect.startsWith("\u0000\u0004MQTT\u0004") && connect.contains("elegoo") && connect.endsWith("Ab3dEf"))
                out.write(byteArrayOf(0x20, 2, 0, connack.toByte())); out.flush()
                while (true) {
                    val (type, body) = packet()
                    when (type shr 4) {
                        8 -> out.write(byteArrayOf(0x90.toByte(), 5, 0, 1, 0, 0, 0))
                        3 -> {
                            val n = body[0].toInt() * 256 + body[1].toInt()
                            val topic = String(body, 2, n)
                            val json = JsonParser.parseString(String(body, 2 + n, body.size - 2 - n)).asJsonObject
                            if (topic == "elegoo/SN123/api_register") {
                                publish("elegoo/SN123/${json["request_id"].asString}/register_response", "{\"error\":\"$registerAnswer\"}")
                            } else if (json.has("method")) {
                                requests += json
                                assertTrue(topic, Regex("elegoo/SN123/1_PC_\\d+/api_request").matches(topic))
                                val reply = answer(json) ?: continue
                                // A push with the same id must not be mistaken for the answer.
                                publish(topic.replace("api_request", "api_response"), "{\"id\":${json["id"]},\"method\":6000,\"result\":{\"heater_bed\":{\"temperature\":99.6}}}", qos = 1)
                                publish(topic.replace("api_request", "api_response"), "{\"id\":${json["id"]},\"method\":${json["method"]},\"result\":$reply}")
                            }
                        }
                    }
                }
            }
        }
    }

    @After fun close() { http.close(); mqtt.close() }

    private fun connection(gap: Long = 0) = Cc2Connection("127.0.0.1", " Ab3dEf ", http.localPort, mqtt.localPort, gap)

    private fun reason(block: () -> Unit): Cc2Exception {
        try { block() } catch (e: Cc2Exception) { return e }
        fail("expected Cc2Exception"); throw IllegalStateException()
    }

    @Test fun requestAndPushArriveSeparately() {
        val long = "x".repeat(40_000)
        answer = { "{\"error_code\":0,\"text\":\"$long\"}" }
        val pushes = LinkedBlockingQueue<JsonObject>()
        connection().use { c ->
            c.connect(pushes::add)
            assertEquals(long, c.request(1002).string("text"))
            assertEquals(99, pushes.poll(3, TimeUnit.SECONDS)!!.obj("heater_bed")!!.int("temperature"))
            c.request(1028, JsonObject().apply { addProperty("heater_bed", 100) })
        }
        assertEquals("{\"id\":2,\"method\":1028,\"params\":{\"heater_bed\":100}}", requests[1].toString())
    }

    @Test fun rejectedCommandKeepsPrinterCode() {
        answer = { "{\"error_code\":1009}" }
        connection().use { c ->
            c.connect {}
            val error = reason { c.request(1020) }
            assertEquals(Cc2Exception.Reason.REJECTED, error.reason)
            assertEquals(1009, error.code)
        }
    }

    @Test fun missingAnswerIsNotSentAgain() {
        answer = { null }
        connection().use { c ->
            c.connect {}
            assertEquals(Cc2Exception.Reason.NO_ANSWER, reason { c.request(1020, timeoutMs = 400) }.reason)
            Thread.sleep(300)
        }
        assertEquals(1, requests.size)
    }

    @Test fun requestsKeepTheGap() {
        connection(gap = 500).use { c ->
            c.connect {}
            val t = System.nanoTime()
            c.request(1002); c.request(2005)
            assertTrue((System.nanoTime() - t) / 1_000_000 >= 480)
        }
    }

    @Test fun wrongCodeIsReported() {
        connack = 5
        connection().use { c -> assertEquals(Cc2Exception.Reason.ACCESS_CODE, reason { c.connect {} }.reason) }
    }

    @Test fun wrongCodeOverHttpIsReported() {
        httpStatus = "401 Unauthorized"
        connection().use { c -> assertEquals(Cc2Exception.Reason.ACCESS_CODE, reason { c.connect {} }.reason) }
    }

    @Test fun refusedRegistrationIsReported() {
        registerAnswer = "too many clients"
        connection().use { c -> assertEquals(Cc2Exception.Reason.REGISTRATION, reason { c.connect {} }.reason) }
    }

    @Test fun fileListIsReadInPages() {
        answer = { request ->
            val params = request.getAsJsonObject("params")
            val offset = params["offset"].asInt
            val files = (offset until minOf(offset + 50, 120)).joinToString(",") {
                "{\"filename\":\"teil_$it.gcode\",\"size\":${1000 + it},\"create_time\":${1700000000L + it},\"layer\":12,\"print_time\":3600}"
            }
            "{\"error_code\":0,\"offset\":$offset,\"total\":120,\"file_list\":[$files]}"
        }
        connection().use { c ->
            c.connect {}
            val files = Cc2FileTransfer.list(c, Cc2Storage.LOCAL)
            assertEquals(120, files.size)
            assertEquals(Cc2File("teil_119.gcode", 1119, 1700000119, 12, 3600), files.first())
        }
        assertEquals("{\"storage_media\":\"local\",\"offset\":0,\"limit\":50}", requests[0]["params"].toString())
        assertEquals(3, requests.size)
    }

    @Test fun usbListNamesTheFolderAndSkipsOtherFiles() {
        answer = { "{\"error_code\":0,\"total\":3,\"file_list\":[{\"filename\":\"a.gcode\"},{\"filename\":\"System Volume Information\"},{\"filename\":\"b.txt\"}]}" }
        connection().use { c ->
            c.connect {}
            assertEquals(listOf("a.gcode"), Cc2FileTransfer.list(c, Cc2Storage.USB).map { it.name })
        }
        assertEquals("{\"storage_media\":\"u-disk\",\"offset\":0,\"limit\":50,\"dir\":\"/\"}", requests[0]["params"].toString())
    }

    @Test fun deleteSendsAllNamesAtOnce() {
        connection().use { c ->
            c.connect {}
            Cc2FileTransfer.delete(c, Cc2Storage.LOCAL, listOf("a.gcode", "b.gcode"))
        }
        assertEquals("{\"storage_media\":\"local\",\"file_path\":[\"a.gcode\",\"b.gcode\"]}", requests[0]["params"].toString())
        assertEquals(1047, requests[0]["method"].asInt)
    }
}
