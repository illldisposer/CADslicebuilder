package ru.ytkab0bp.slicebeam.printer

import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/** What goes over the bridge and which commands are allowed. Free of Android so it can be tested. */
internal object Cc2BridgeRules {
    enum class Action { PICTURE, PAUSE, CANCEL }

    data class Command(val id: String, val action: Action?, val job: String, val file: String)

    /** Never contains the printer's address or access code. */
    fun status(status: Cc2Status?, connected: Boolean): JsonObject = JsonObject().apply {
        addProperty("connected", connected)
        if (status == null) return@apply
        addProperty("phase", status.phase.name)
        addProperty("file", status.fileName.take(200))
        addProperty("job", status.jobId.take(100))
        addProperty("progress", status.progress)
        addProperty("layer", status.layer)
        addProperty("layers", status.totalLayers)
        addProperty("remaining", status.remainingSeconds)
        status.nozzle?.let { addProperty("nozzle", it) }
        addProperty("nozzleTarget", status.nozzleTarget)
        status.bed?.let { addProperty("bed", it) }
        addProperty("bedTarget", status.bedTarget)
        status.chamber?.let { addProperty("chamber", it) }
        add("errors", JsonArray().apply { status.errors.take(20).forEach { add(it) } })
        status.camera?.let { addProperty("camera", it) }
    }

    fun command(answer: JsonObject): Command? {
        val json = answer.obj("command") ?: return null
        val id = json.string("id")?.takeIf { it.isNotEmpty() } ?: return null
        val action = when (json.string("action")) {
            "picture" -> Action.PICTURE
            "pause" -> Action.PAUSE
            "cancel" -> Action.CANCEL
            else -> null
        }
        return Command(id, action, json.string("job").orEmpty(), json.string("file").orEmpty())
    }

    /** Null when the command may go to the printer, otherwise the reason why not. */
    fun refuse(command: Command, status: Cc2Status?): String? = when {
        status == null -> "no_connection"
        status.jobId != command.job || status.fileName != command.file -> "other_print"
        command.action == Action.PAUSE &&
            status.phase !in setOf(Cc2Phase.PREPARING, Cc2Phase.HEATING, Cc2Phase.HOMING, Cc2Phase.LEVELING, Cc2Phase.PRINTING, Cc2Phase.RESUMING) -> "not_printing"
        command.action == Action.CANCEL && (!status.phase.active || status.phase == Cc2Phase.STOPPING) -> "not_printing"
        else -> null
    }
}

/**
 * Lets Claude see the printer: the app reports the state to a small server and picks up "pause", "cancel"
 * and "picture" there. Off until the user switches it on. Starting a print is not possible this way.
 */
internal object Cc2Bridge {
    private const val TAG = "Cc2Bridge"
    private const val BASE = "https://cadslicebuilder-bruecke.vercel.app"
    private const val PREF_ON = "cc2_bridge"
    private const val PREF_KEY = "cc2_bridge_key"
    private const val ASK_MS = 5_000L
    private const val REPORT_MS = 20_000L
    private const val MAX_PICTURE = 1_300_000

    enum class State { WAITING, OK, FAILED }

    var enabled by mutableStateOf(false)
        private set
    var address by mutableStateOf("")
        private set
    var state by mutableStateOf(State.WAITING)
        private set

    private class Outgoing(val id: String, val code: String, val image: String?)

    private val lock = Object()
    // Guarded by lock.
    private var active = false
    private var thread: Thread? = null
    private var key = ""
    private var latest: JsonObject? = null
    private var phase = ""
    private var urgent = false
    private var result: Outgoing? = null
    private var lastCommand = ""

    fun load() {
        val prefs = Prefs.getPrefs() ?: return
        useKey(prefs.getString(PREF_KEY, "").orEmpty())
        enabled = prefs.getBoolean(PREF_ON, false) && address.isNotEmpty()
    }

    fun change(on: Boolean) {
        if (on && address.isEmpty()) newKey()
        enabled = on
        state = State.WAITING
        Prefs.getPrefs()?.edit()?.putBoolean(PREF_ON, on)?.apply()
    }

    /** The old address stops working at once, because the app no longer reports there. */
    fun newKey() {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val next = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        Prefs.getPrefs()?.edit()?.putString(PREF_KEY, next)?.apply()
        state = State.WAITING
        useKey(next)
    }

    private fun useKey(next: String) {
        address = if (next.isEmpty()) "" else "$BASE/mcp/$next"
        synchronized(lock) { key = next; urgent = true; lock.notifyAll() }
    }

    /** Reports while [run] is true; a change that is still waiting is sent before it stops. */
    fun sync(run: Boolean) {
        synchronized(lock) {
            active = run && enabled && key.isNotEmpty()
            if (!enabled) urgent = false
            if (active && thread == null) thread = Thread(::loop, "Cc2Bridge").apply { isDaemon = true; start() }
            lock.notifyAll()
        }
    }

    fun report(status: Cc2Status?, connected: Boolean) {
        if (!enabled) return
        val next = Cc2BridgeRules.status(status, connected)
        val mark = "$connected ${status?.phase} ${status?.jobId} ${status?.errors}"
        synchronized(lock) {
            latest = next
            if (mark != phase) {
                phase = mark
                urgent = true
                lock.notifyAll()
            }
        }
    }

    private fun loop() {
        var reported = 0L
        var failures = 0
        while (true) {
            var body: JsonObject
            var sent: Outgoing?
            var withStatus: Boolean
            var to: String
            synchronized(lock) {
                if (!active && (!urgent || failures > 2)) { thread = null; return }
                to = key
                withStatus = latest != null && (urgent || now() - reported >= REPORT_MS)
                urgent = false
                sent = result
                body = JsonObject().apply {
                    if (withStatus) add("status", latest)
                    sent?.let { add("result", JsonObject().apply {
                        addProperty("id", it.id)
                        addProperty("code", it.code)
                        it.image?.let { image -> addProperty("image", image) }
                    }) }
                }
            }
            try {
                val answer = send(to, body)
                failures = 0
                if (withStatus) reported = now()
                synchronized(lock) { if (result === sent) result = null }
                show(State.OK)
                Cc2BridgeRules.command(answer)?.let(::receive)
            } catch (error: Exception) {
                Log.w(TAG, "Bridge not reachable: $error")
                failures++
                if (withStatus) synchronized(lock) { urgent = true }
                show(State.FAILED)
            }
            synchronized(lock) {
                val pause = ASK_MS * minOf(1 + failures, 6)
                try {
                    if (failures > 0 || (!urgent && result == null && active)) lock.wait(pause)
                } catch (_: InterruptedException) { }
            }
        }
    }

    private fun show(next: State) = ViewUtils.postOnMainThread { if (enabled && state != next) state = next }

    private fun receive(command: Cc2BridgeRules.Command) {
        synchronized(lock) {
            if (command.id == lastCommand || !active) return
            lastCommand = command.id
        }
        when (command.action) {
            null -> answer(command.id, "unknown")
            Cc2BridgeRules.Action.PICTURE -> Thread({
                val picture = Cc2Monitor.cameraHost.takeIf { it.isNotEmpty() }?.let(Cc2Camera::snapshot)
                    ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }?.takeIf { it.length <= MAX_PICTURE }
                answer(command.id, if (picture == null) "no_picture" else "ok", picture)
            }, "Cc2BridgePicture").apply { isDaemon = true }.start()
            else -> ViewUtils.postOnMainThread {
                if (enabled) Cc2Monitor.remote(command) { code -> answer(command.id, code) }
            }
        }
    }

    private fun answer(id: String, code: String, image: String? = null) {
        synchronized(lock) { result = Outgoing(id, code, image); lock.notifyAll() }
    }

    private fun send(key: String, body: JsonObject): JsonObject {
        val connection = URL("$BASE/app").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return JsonParser.parseString(connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).asJsonObject
        } finally {
            connection.disconnect()
        }
    }

    private fun now() = System.nanoTime() / 1_000_000
}
