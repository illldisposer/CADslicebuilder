package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Why talking to the printer failed; the UI turns this into a sentence. */
internal class Cc2Exception(val reason: Reason, val code: Int = 0, cause: Throwable? = null) :
    IOException("$reason ($code)", cause) {
    enum class Reason { UNREACHABLE, ACCESS_CODE, REGISTRATION, REJECTED, NO_ANSWER, CLOSED }
}

/**
 * Local connection to an Elegoo Centauri Carbon 2 in "LAN Only" mode.
 *
 * The printer runs an MQTT 3.1.1 broker on port 1883 (user "elegoo", password = access code) and
 * takes JSON requests with numeric methods. Based on Elegoo's elegoo-link SDK (Apache-2.0) and the
 * field notes of the pycentauri project. A command is sent once and never repeated here.
 */
internal class Cc2Connection(
    private val host: String,
    accessCode: String?,
    private val httpPort: Int = 80,
    private val mqttPort: Int = 1883,
    /** The printer silently drops answers when requests come faster than about one in two seconds. */
    private val requestGapMs: Long = 2_000,
) : Closeable {
    private val token = accessCode?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_ACCESS_CODE
    private val clientId = "1_PC_" + Random.nextInt(100_000, 999_999)
    private val requestId = clientId + "_req"
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JsonObject>>()
    private val registered = CompletableFuture<String>()
    private val subscribed = CountDownLatch(1)
    private val requestLock = Any()
    private var lastRequestAt = 0L
    private var serial = ""
    private val socket = Socket()
    private lateinit var output: OutputStream
    @Volatile var closed = false
        private set

    /** Blocking. [onPush] receives partial status updates on the reader thread. */
    fun connect(onPush: (JsonObject) -> Unit) {
        try {
            serial = readSerial()
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, mqttPort), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            output = socket.getOutputStream()
            val input = DataInputStream(socket.getInputStream().buffered())
            write(connectPacket())
            val (type, body) = readPacket(input)
            if (type != CONNACK || body.size < 2) throw Cc2Exception(Cc2Exception.Reason.UNREACHABLE)
            when (val code = body[1].toInt()) {
                0 -> Unit
                4, 5 -> throw Cc2Exception(Cc2Exception.Reason.ACCESS_CODE, code)
                else -> throw Cc2Exception(Cc2Exception.Reason.REGISTRATION, code)
            }
            startThread("Cc2Reader") { readLoop(input, onPush) }
            write(subscribePacket(listOf(
                "elegoo/$serial/$clientId/api_response",
                "elegoo/$serial/api_status",
                "elegoo/$serial/$requestId/register_response",
            )))
            subscribed.await(SETUP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val register = JsonObject().apply {
                addProperty("client_id", clientId)
                addProperty("request_id", requestId)
            }
            write(publishPacket("elegoo/$serial/api_register", register.toString()))
            val answer = try {
                registered.get(SETUP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (error: Exception) {
                throw Cc2Exception(Cc2Exception.Reason.REGISTRATION, cause = error)
            }
            if (answer != "ok") throw Cc2Exception(Cc2Exception.Reason.REGISTRATION)
            startThread("Cc2Ping") { pingLoop() }
        } catch (error: Cc2Exception) {
            close()
            throw error
        } catch (error: IOException) {
            close()
            throw Cc2Exception(Cc2Exception.Reason.UNREACHABLE, cause = error)
        }
    }

    /** Sends one request and waits for its answer. Throws REJECTED with the printer's error code. */
    fun request(method: Int, params: JsonObject = JsonObject(), timeoutMs: Long = 15_000): JsonObject {
        val id = nextId.getAndIncrement()
        val future = CompletableFuture<JsonObject>()
        pending[id] = future
        try {
            synchronized(requestLock) {
                val wait = lastRequestAt + requestGapMs - System.nanoTime() / 1_000_000
                if (lastRequestAt != 0L && wait > 0) Thread.sleep(wait)
                if (closed) throw Cc2Exception(Cc2Exception.Reason.CLOSED)
                val body = JsonObject().apply {
                    addProperty("id", id)
                    addProperty("method", method)
                    add("params", params)
                }
                write(publishPacket("elegoo/$serial/$clientId/api_request", body.toString()))
                lastRequestAt = System.nanoTime() / 1_000_000
            }
            val result = try {
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (error: TimeoutException) {
                throw Cc2Exception(Cc2Exception.Reason.NO_ANSWER, cause = error)
            } catch (error: java.util.concurrent.ExecutionException) {
                throw Cc2Exception(Cc2Exception.Reason.CLOSED, cause = error)
            }
            val code = result.int("error_code") ?: 0
            if (code != 0) throw Cc2Exception(Cc2Exception.Reason.REJECTED, code)
            return result
        } finally {
            pending.remove(id)
        }
    }

    override fun close() {
        closed = true
        runCatching { socket.close() }
        val error = Cc2Exception(Cc2Exception.Reason.CLOSED)
        registered.completeExceptionally(error)
        pending.values.forEach { it.completeExceptionally(error) }
    }

    private fun readSerial(): String {
        val url = URL("http", host, httpPort, "/system/info?X-Token=" + URLEncoder.encode(token, "UTF-8"))
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = CONNECT_TIMEOUT_MS
            connection.setRequestProperty("X-Token", token)
            val status = connection.responseCode
            if (status == 401 || status == 403) throw Cc2Exception(Cc2Exception.Reason.ACCESS_CODE, status)
            if (status != 200) throw Cc2Exception(Cc2Exception.Reason.UNREACHABLE, status)
            val json = parse(connection.inputStream.use { String(it.readBytes(), Charsets.UTF_8) })
            val code = json?.int("error_code") ?: 0
            if (code == 1000) throw Cc2Exception(Cc2Exception.Reason.ACCESS_CODE, code)
            val sn = json?.obj("system_info")?.string("sn").orEmpty()
            // The serial becomes part of a topic, so wildcards and separators must not get in.
            if (sn.isEmpty() || !sn.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
                throw Cc2Exception(Cc2Exception.Reason.UNREACHABLE, code)
            }
            return sn
        } finally {
            connection.disconnect()
        }
    }

    private fun readLoop(input: DataInputStream, onPush: (JsonObject) -> Unit) {
        try {
            while (!closed) {
                val (type, body) = readPacket(input)
                when (type) {
                    SUBACK -> subscribed.countDown()
                    PUBLISH -> handlePublish(body, onPush)
                }
            }
        } catch (_: IOException) {
            // Normal end: the socket was closed or the printer went away.
        } finally {
            close()
        }
    }

    private var publishFlags = 0

    private fun handlePublish(body: ByteArray, onPush: (JsonObject) -> Unit) {
        if (body.size < 2) return
        val topicLength = ((body[0].toInt() and 0xff) shl 8) or (body[1].toInt() and 0xff)
        var start = 2 + topicLength
        if (start > body.size) return
        val topic = String(body, 2, topicLength, Charsets.UTF_8)
        if ((publishFlags shr 1) and 3 != 0) {
            if (start + 2 > body.size) return
            write(byteArrayOf(0x40, 2, body[start], body[start + 1]))
            start += 2
        }
        val json = parse(String(body, start, body.size - start, Charsets.UTF_8)) ?: return
        if (topic.endsWith("/register_response")) {
            registered.complete(json.string("error") ?: "ok")
            return
        }
        val method = json.int("method")
        val result = json.obj("result") ?: return
        if (method == 6000 || method == 6008) {
            if (method == 6000) onPush(result)
        } else if (topic.endsWith("/$clientId/api_response")) {
            json.int("id")?.let { pending[it]?.complete(result) }
        }
    }

    private fun pingLoop() {
        try {
            while (!closed) {
                Thread.sleep(PING_MS)
                if (closed) return
                write(byteArrayOf(0xC0.toByte(), 0))
                // Without this second ping the printer forgets the client after a few minutes.
                write(publishPacket("elegoo/$serial/$clientId/api_request", "{\"type\":\"PING\"}"))
            }
        } catch (_: IOException) {
            close()
        }
    }

    private fun write(packet: ByteArray) {
        synchronized(output) {
            output.write(packet)
            output.flush()
        }
    }

    private fun readPacket(input: DataInputStream): Pair<Int, ByteArray> {
        val first = input.readUnsignedByte()
        var length = 0
        var shift = 0
        while (true) {
            val byte = input.readUnsignedByte()
            length = length or ((byte and 0x7f) shl shift)
            if (byte and 0x80 == 0) break
            shift += 7
            if (shift > 21) throw IOException("Bad MQTT length")
        }
        if (length > MAX_PACKET) throw IOException("MQTT packet too large")
        val body = ByteArray(length)
        input.readFully(body)
        if (first shr 4 == PUBLISH) publishFlags = first and 0x0f
        return (first shr 4) to body
    }

    private fun connectPacket(): ByteArray = packet(0x10) {
        text("MQTT")
        write(4)
        write(0xC2) // user name, password, clean session
        short(60)
        text(clientId)
        text("elegoo")
        text(token)
    }

    private fun subscribePacket(topics: List<String>): ByteArray = packet(0x82) {
        short(1)
        topics.forEach { text(it); write(0) }
    }

    private fun publishPacket(topic: String, payload: String): ByteArray = packet(0x30) {
        text(topic)
        write(payload.toByteArray(Charsets.UTF_8))
    }

    private fun packet(header: Int, build: ByteArrayOutputStream.() -> Unit): ByteArray {
        val body = ByteArrayOutputStream().apply(build).toByteArray()
        val out = ByteArrayOutputStream(body.size + 5)
        out.write(header)
        var left = body.size
        do {
            val byte = left and 0x7f
            left = left shr 7
            out.write(if (left > 0) byte or 0x80 else byte)
        } while (left > 0)
        out.write(body)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.short(value: Int) {
        write(value shr 8)
        write(value and 0xff)
    }

    private fun ByteArrayOutputStream.text(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        short(bytes.size)
        write(bytes)
    }

    private fun startThread(name: String, block: () -> Unit) {
        Thread(block, name).apply { isDaemon = true }.start()
    }

    private fun parse(text: String): JsonObject? =
        runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()

    private companion object {
        const val DEFAULT_ACCESS_CODE = "123456"
        const val CONNECT_TIMEOUT_MS = 6_000
        const val SETUP_TIMEOUT_MS = 10_000L
        const val READ_TIMEOUT_MS = 75_000
        const val PING_MS = 30_000L
        const val MAX_PACKET = 8 * 1024 * 1024
        const val CONNACK = 2
        const val PUBLISH = 3
        const val SUBACK = 9
    }
}
