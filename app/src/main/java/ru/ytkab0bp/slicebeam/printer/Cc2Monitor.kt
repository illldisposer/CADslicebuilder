package ru.ytkab0bp.slicebeam.printer

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.JsonObject
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.utils.ElegooCc2Uploader
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.PrinterUploadUrl
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.File
import java.net.URI

/** Decides when the print window opens by itself. Free of Android classes so it can be tested. */
internal class Cc2WindowPolicy(private var minimizedJob: String, private val save: (String) -> Unit) {
    enum class Window { HIDDEN, MINI, OPEN }

    var window = Window.HIDDEN
        private set
    private var job = ""
    private var active = false

    fun onStatus(status: Cc2Status) {
        val id = status.jobId.ifEmpty { status.fileName }
        val wasActive = active
        active = status.phase.active
        if (!active) return
        if (!wasActive) {
            job = id
            window = if (id.isNotEmpty() && id == minimizedJob) Window.MINI else Window.OPEN
        } else if (id.isNotEmpty() && id != job) {
            // The id often arrives a moment after the start; that is still the same print.
            val sameStart = job.isEmpty() || job == status.fileName
            job = id
            if (!sameStart) window = Window.OPEN else if (window == Window.MINI) remember()
        }
    }

    fun open() { window = Window.OPEN }

    fun minimize() {
        window = if (active) Window.MINI else Window.HIDDEN
        if (active) remember()
    }

    fun hide() { window = Window.HIDDEN }

    fun reset() {
        window = Window.HIDDEN
        job = ""
        active = false
    }

    private fun remember() {
        if (job.isEmpty()) return
        minimizedJob = job
        save(job)
    }
}

/** Keeps the connection to the Centauri Carbon 2 while the app is open and holds the UI state. Main thread only. */
internal object Cc2Monitor {
    private const val TAG = "Cc2Monitor"
    private const val PREF_MINIMIZED = "cc2_minimized_job"
    private const val PREF_NOTIFY = "cc2_notify"
    private const val PREF_TIMELAPSE = "cc2_timelapse"
    private const val LOST_MS = 20L * 60 * 1000
    /** Pause, resume and start are answered only after the printer has moved and heated. */
    private const val CONTROL_TIMEOUT_MS = 90_000L
    private val RETRY_MS = longArrayOf(5_000, 15_000, 30_000, 60_000)

    sealed interface Link {
        data object Connecting : Link
        data object Online : Link
        data class Offline(@StringRes val message: Int) : Link
    }

    data class Notice(@StringRes val message: Int, val detail: String = "")

    data class StartRequest(
        val fileName: String,
        val tools: List<Int>,
        val info: Cc2FileInfo,
        val step: Step,
        val slots: List<Cc2StartPlan.Slot> = emptyList(),
        val storage: Cc2Storage = Cc2Storage.LOCAL,
        val notice: Notice? = null,
    ) {
        enum class Step { CHECKING, READY, STARTING, FAILED }
    }

    /** True while the selected printer is a Centauri Carbon 2 with an address. */
    var configured by mutableStateOf(false)
        private set
    var link by mutableStateOf<Link>(Link.Connecting)
        private set
    var status by mutableStateOf<Cc2Status?>(null)
        private set
    var window by mutableStateOf(Cc2WindowPolicy.Window.HIDDEN)
        private set
    var start by mutableStateOf<StartRequest?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<Notice?>(null)
        private set
    /** False in the background, so the camera stream stops with the app. */
    var foreground by mutableStateOf(false)
        private set
    var cameraHost by mutableStateOf("")
        private set

    /** Message to the phone when a print ends or stops. */
    var notify by mutableStateOf(true)
        private set
    var timelapse by mutableStateOf(false)
        private set

    private var watch = Cc2PrintWatch()
    /** The background service is running (or on its way). */
    private var watching = false
    private var lastStatusAt = 0L

    private data class Target(val host: String, val code: String?)

    private var target: Target? = null
    private var worker: Worker? = null
    private val policy by lazy {
        Cc2WindowPolicy(Prefs.getPrefs()?.getString(PREF_MINIMIZED, "").orEmpty()) {
            Prefs.getPrefs()?.edit()?.putString(PREF_MINIMIZED, it)?.apply()
        }
    }

    fun onResume() {
        foreground = true
        notify = Prefs.getPrefs()?.getBoolean(PREF_NOTIFY, true) ?: true
        timelapse = Prefs.getPrefs()?.getBoolean(PREF_TIMELAPSE, false) ?: false
        Cc2Bridge.load()
        refresh()
        syncBridge()
    }

    fun onPause() {
        foreground = false
        if (!watching) stopWorker()
        syncBridge()
    }

    fun changeBridge(on: Boolean) {
        Cc2Bridge.change(on)
        if (on) Cc2Bridge.report(status, link == Link.Online)
        syncBridge()
        updateService()
    }

    fun changeBridgeServer(text: String): Boolean {
        if (!Cc2Bridge.changeServer(text)) return false
        Cc2Bridge.report(status, link == Link.Online)
        syncBridge()
        updateService()
        return true
    }

    private fun syncBridge() = Cc2Bridge.sync(configured && (foreground || watching))

    fun changeNotify(on: Boolean) {
        notify = on
        Prefs.getPrefs()?.edit()?.putBoolean(PREF_NOTIFY, on)?.apply()
        updateService()
    }

    fun changeTimelapse(on: Boolean) {
        timelapse = on
        Prefs.getPrefs()?.edit()?.putBoolean(PREF_TIMELAPSE, on)?.apply()
        updateService()
    }

    private fun updateService() {
        val context = SliceBeam.INSTANCE ?: return
        val wanted = (notify || timelapse || Cc2Bridge.enabled && Cc2Bridge.server.isNotEmpty()) && status?.phase?.active == true && configured
        if (wanted && !watching && foreground) {
            lastStatusAt = now()
            watching = Cc2PrintService.start(context)
            if (watching) checkLost()
            syncBridge()
        } else if (!wanted && watching) stopService()
    }

    private fun stopService() {
        SliceBeam.INSTANCE?.let(Cc2PrintService::stop)
        onServiceEnded()
    }

    /** Also when Android ends the service by itself. */
    fun onServiceEnded() {
        watching = false
        if (!foreground) stopWorker()
        syncBridge()
    }

    /** Ends the watch when the printer stays away, for example because it was switched off. */
    private fun checkLost() {
        ViewUtils.postOnMainThread({
            if (watching) {
                if (now() - lastStatusAt < LOST_MS) checkLost()
                else {
                    val context = SliceBeam.INSTANCE
                    if (notify && context != null) Cc2PrintService.event(context, context.getString(R.string.PrintNotifyLost), status?.fileName.orEmpty())
                    if (timelapse) finishTimelapse() else stopService()
                }
            }
        }, 60_000)
    }

    private fun now() = System.nanoTime() / 1_000_000

    /** Messages, time-lapse and the end of the background watch. */
    private fun follow(next: Cc2Status) {
        val context = SliceBeam.INSTANCE ?: return
        lastStatusAt = now()
        Cc2Bridge.report(next, true)
        val event = watch.onStatus(next)
        if (timelapse) target?.let { Cc2Timelapse.onStatus(context, it.host, next) }
        if (event != null && notify) {
            // With the app open the window already says it; an error or a pause is worth a sound anyway.
            val title = when (event) {
                Cc2PrintWatch.Event.FINISHED -> context.getString(R.string.PrintNotifyFinished)
                Cc2PrintWatch.Event.STOPPED -> context.getString(R.string.PrintNotifyStopped)
                Cc2PrintWatch.Event.PAUSED -> context.getString(R.string.PrintNotifyPaused)
                Cc2PrintWatch.Event.ERROR -> context.getString(R.string.PrintNotifyError, next.errors.joinToString())
            }
            Cc2PrintService.event(context, title, next.fileName)
        }
        val wasWatching = watching
        if (next.phase.active) {
            updateService()
            if (wasWatching) Cc2PrintService.update(context, next)
        } else if ((watching || timelapse && Cc2Timelapse.frames > 0) && next.phase != Cc2Phase.BUSY) {
            if (timelapse) finishTimelapse() else stopService()
        }
    }

    private var finishing = false

    private fun finishTimelapse() {
        val context = SliceBeam.INSTANCE ?: return
        if (finishing) return
        finishing = true
        val name = status?.fileName.orEmpty()
        Cc2Timelapse.finish(context, name) { video ->
            finishing = false
            Cc2PrintService.video(
                context,
                context.getString(if (video != null) R.string.PrintNotifyVideo else R.string.PrintNotifyVideoFailed),
                if (video != null) context.getString(R.string.PrintNotifyVideoWhere) else name, video,
            )
            if (status?.phase?.active != true) stopService()
        }
    }

    /** Follows the selected printer profile. */
    fun refresh() {
        val next = currentTarget()
        if (next != target) {
            stopWorker()
            target = next
            status = null
            start = null
            notice = null
            policy.reset()
            watch = Cc2PrintWatch()
            if (watching) stopService()
            window = policy.window
            link = Link.Connecting
        }
        configured = next != null
        cameraHost = next?.host.orEmpty()
        if ((foreground || watching) && next != null && worker == null) worker = Worker(next).also { it.start() }
        syncBridge()
    }

    private fun currentTarget(): Target? {
        val config = SliceBeam.CONFIG ?: return null
        val printer = config.findPrinter(config.presets?.get("printer")) ?: return null
        if (!ElegooCc2Uploader.isCentauriCarbon2(printer.get("printer_model"))) return null
        val base = PrinterUploadUrl.baseUrl(printer.get("print_host")) ?: return null
        val host = runCatching { URI(base).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return Target(host, printer.get("printhost_apikey"))
    }

    /** What the file explorer needs to talk to the printer; null without a connection. */
    class Access(val connection: Cc2Connection, val host: String, val code: String?)

    fun access(): Access? {
        val to = target ?: return null
        val open = worker?.connection?.takeIf { !it.closed } ?: return null
        return Access(open, to.host, to.code)
    }

    fun openWindow() {
        policy.open()
        window = policy.window
        if (link is Link.Offline) reconnect()
    }

    fun minimize() {
        policy.minimize()
        window = policy.window
        notice = null
    }

    fun hide() {
        policy.hide()
        window = policy.window
    }

    fun reconnect() {
        stopWorker()
        link = Link.Connecting
        refresh()
    }

    private fun stopWorker() {
        worker?.end()
        worker = null
    }

    fun pause() { watch.expected = true; command(1021, control = true) }
    fun resume() = command(1023, control = true)
    fun cancelPrint() { watch.expected = true; command(1022, control = true) }
    fun setLight(on: Boolean) = command(1029, JsonObject().apply { addProperty("power", if (on) 1 else 0) })
    fun setSpeed(mode: Int) = command(1031, JsonObject().apply { addProperty("mode", mode.coerceIn(0, 3)) })

    fun setTemperature(nozzle: Boolean, value: Int) {
        if (value !in Cc2TemperaturePolicy.allowed(nozzle, status?.phase?.active == true)) return
        command(1028, JsonObject().apply { addProperty(if (nozzle) "extruder" else "heater_bed", value) })
    }

    private fun command(method: Int, params: JsonObject = JsonObject(), control: Boolean = false) {
        if (busy) return
        val active = worker
        val connection = active?.connection
        if (connection == null || connection.closed) {
            notice = Notice(R.string.PrinterNotConnected)
            return
        }
        busy = true
        notice = null
        background {
            val error = try {
                connection.request(method, params, if (control) CONTROL_TIMEOUT_MS else 15_000)
                null
            } catch (failure: Cc2Exception) {
                Log.w(TAG, "Printer command $method failed", failure)
                failure
            }
            active.pollNow()
            ViewUtils.postOnMainThread {
                busy = false
                if (error != null) watch.expected = false
                if (error != null && worker === active) notice = describe(error)
            }
        }
    }

    /** Pause or cancel asked for through Claude. Main thread; [done] gets "ok" or a reason, from any thread. */
    fun remote(command: Cc2BridgeRules.Command, done: (String) -> Unit) {
        val method = when (command.action) {
            Cc2BridgeRules.Action.PAUSE -> 1021
            Cc2BridgeRules.Action.CANCEL -> 1022
            else -> return done("unknown")
        }
        Cc2BridgeRules.refuse(command, status)?.let { return done(it) }
        if (busy) return done("busy")
        val active = worker
        val connection = active?.connection
        if (connection == null || connection.closed || link != Link.Online) return done("no_connection")
        busy = true
        notice = null
        background {
            // No "expected" here: the phone should say so when the print stops from afar.
            val code = try {
                connection.request(method, JsonObject(), CONTROL_TIMEOUT_MS)
                "ok"
            } catch (failure: Cc2Exception) {
                Log.w(TAG, "Remote command $method failed", failure)
                if (failure.reason == Cc2Exception.Reason.REJECTED) "rejected:${failure.code}" else "no_answer"
            }
            active.pollNow()
            ViewUtils.postOnMainThread { busy = false }
            done(code)
        }
    }

    /** Called after an upload with "send and print". Nothing starts before the user confirms. */
    fun offerStart(fileName: String, tools: IntArray, file: File, storage: Cc2Storage = Cc2Storage.LOCAL) {
        val info = runCatching { Cc2FileInfo.read(file) }.getOrDefault(Cc2FileInfo(emptyList(), true))
        ViewUtils.postOnMainThread {
            refresh()
            val request = StartRequest(fileName, tools.distinct().sorted(), info, StartRequest.Step.CHECKING, storage = storage)
            start = request
            check(request)
        }
    }

    private fun awaitConnection(): Cc2Connection? {
        val deadline = System.nanoTime() + 25_000_000_000L
        var connection = worker?.connection
        while ((connection == null || connection.closed) && System.nanoTime() < deadline) {
            Thread.sleep(300)
            connection = worker?.connection
        }
        return connection
    }

    /** What is loaded in the Canvas unit. [done] runs on the main thread, with an error text on failure. */
    fun readTrays(done: (List<Cc2Tray>, String?) -> Unit) {
        refresh()
        background {
            var trays = emptyList<Cc2Tray>()
            val connection = awaitConnection()
            val failure = if (connection == null || connection.closed) {
                (link as? Link.Offline)?.let { Notice(it.message) } ?: Notice(R.string.PrinterNotConnected)
            } else try {
                trays = Cc2Tray.from(connection.request(2005))
                if (trays.isEmpty()) Notice(R.string.PrinterStartNoTrays) else null
            } catch (error: Cc2Exception) {
                describe(error)
            }
            ViewUtils.postOnMainThread { done(trays, failure?.let { ru.ytkab0bp.slicebeam.SliceBeam.requireInstance().getString(it.message, it.detail) }) }
        }
    }

    private fun check(request: StartRequest) {
        background {
            val connection = awaitConnection()
            var slots = emptyList<Cc2StartPlan.Slot>()
            var failure: Notice? = null
            if (connection == null || connection.closed) {
                failure = (link as? Link.Offline)?.let { Notice(it.message) } ?: Notice(R.string.PrinterNotConnected)
            } else try {
                val trays = Cc2Tray.from(connection.request(2005))
                if (trays.isNotEmpty()) slots = Cc2StartPlan.slots(request.tools, request.info.materials, trays)
                else if (request.tools.any { it != 0 }) failure = Notice(R.string.PrinterStartNoTrays)
            } catch (error: Cc2Exception) {
                failure = describe(error)
            }
            ViewUtils.postOnMainThread {
                if (start === request) start = request.copy(
                    step = if (failure == null) StartRequest.Step.READY else StartRequest.Step.FAILED,
                    slots = slots,
                    notice = failure,
                )
            }
        }
    }

    fun dismissStart() { start = null }

    fun confirmStart(leveling: Boolean) {
        val request = start?.takeIf { it.step == StartRequest.Step.READY } ?: return
        val current = status
        if (current == null || (current.phase != Cc2Phase.IDLE && current.phase != Cc2Phase.STOPPED &&
                current.phase != Cc2Phase.FINISHED)
        ) {
            start = request.copy(step = StartRequest.Step.FAILED, notice = Notice(R.string.PrinterBusy))
            return
        }
        val active = worker
        val connection = active?.connection
        if (connection == null) {
            start = request.copy(step = StartRequest.Step.FAILED, notice = Notice(R.string.PrinterNotConnected))
            return
        }
        val running = request.copy(step = StartRequest.Step.STARTING)
        start = running
        val params = Cc2StartPlan.params(request.fileName, request.info.texturedPlate, leveling, request.slots, request.storage)
        background {
            val failure = try {
                connection.request(1020, params, CONTROL_TIMEOUT_MS)
                null
            } catch (error: Cc2Exception) {
                Log.w(TAG, "Print start failed", error)
                // Without an answer the print may have started anyway, so it is never sent again.
                if (error.reason == Cc2Exception.Reason.REJECTED) describe(error) else Notice(R.string.PrinterStartUnclear)
            }
            active.pollNow()
            ViewUtils.postOnMainThread {
                if (start !== running) return@postOnMainThread
                if (failure == null) {
                    start = null
                    openWindow()
                } else start = running.copy(step = StartRequest.Step.FAILED, notice = failure)
            }
        }
    }

    private fun onStatus(from: Worker, next: Cc2Status) {
        if (worker !== from) return
        status = next
        link = Link.Online
        policy.onStatus(next)
        window = policy.window
        follow(next)
        val request = start
        if (request?.step == StartRequest.Step.STARTING && next.phase.active && next.fileName == request.fileName) start = null
    }

    internal fun describe(error: Cc2Exception): Notice = when (error.reason) {
        Cc2Exception.Reason.UNREACHABLE -> Notice(R.string.PrinterUnreachable)
        Cc2Exception.Reason.ACCESS_CODE -> Notice(R.string.PrinterWrongCode)
        Cc2Exception.Reason.REGISTRATION -> Notice(R.string.PrinterRefusesClient)
        Cc2Exception.Reason.NO_ANSWER, Cc2Exception.Reason.CLOSED -> Notice(R.string.PrinterNoAnswer)
        Cc2Exception.Reason.REJECTED -> when (error.code) {
            109 -> Notice(R.string.PrinterFilamentEmpty)
            1000 -> Notice(R.string.PrinterWrongCode)
            1009 -> Notice(R.string.PrinterBusy)
            1010 -> Notice(R.string.PrinterNotPossibleNow)
            1021 -> Notice(R.string.PrinterFileMissing)
            1026 -> Notice(R.string.PrinterNeedsLeveling)
            else -> Notice(R.string.PrinterRejected, error.code.toString())
        }
    }

    private fun background(block: () -> Unit) {
        Thread({
            try {
                block()
            } catch (error: Exception) {
                Log.e(TAG, "Printer task failed", error)
                ViewUtils.postOnMainThread { busy = false }
            }
        }, "Cc2Command").apply { isDaemon = true }.start()
    }

    /** One connection attempt after the other until [end]. */
    private class Worker(private val target: Target) : Thread("Cc2Worker") {
        @Volatile var connection: Cc2Connection? = null
            private set
        @Volatile private var ended = false
        @Volatile private var lastUpdate = 0L
        private val lock = Any()
        private var full: JsonObject? = null

        init { isDaemon = true }

        fun end() {
            ended = true
            interrupt()
            // Closing a socket is network work and not allowed on the main thread.
            val old = connection
            if (old != null) Thread { old.close() }.start()
        }

        fun pollNow() { lastUpdate = 0L }

        override fun run() {
            var attempt = 0
            while (!ended) {
                val next = Cc2Connection(target.host, target.code)
                try {
                    next.connect(::onPush)
                    connection = next
                    if (ended) return
                    poll(next)
                    attempt = 0
                    while (!ended && !next.closed) {
                        sleep(1_000)
                        if (now() - lastUpdate > POLL_AFTER_MS) poll(next)
                    }
                    if (!ended) offline(R.string.PrinterNoAnswer)
                } catch (_: InterruptedException) {
                    return
                } catch (error: Cc2Exception) {
                    if (!ended) offline(describe(error).message)
                } catch (error: Exception) {
                    Log.w(TAG, "Printer connection failed", error)
                    if (!ended) offline(R.string.PrinterUnreachable)
                } finally {
                    connection = null
                    next.close()
                }
                if (ended) return
                try { sleep(RETRY_MS[minOf(attempt++, RETRY_MS.lastIndex)]) } catch (_: InterruptedException) { return }
            }
        }

        private fun poll(connection: Cc2Connection) {
            val result = connection.request(1002)
            synchronized(lock) { full = result }
            publish()
        }

        private fun onPush(patch: JsonObject) {
            synchronized(lock) { mergeStatus(full ?: return, patch) }
            publish()
        }

        private fun publish() {
            val next = synchronized(lock) { Cc2Status.from(full ?: return) }
            lastUpdate = now()
            ViewUtils.postOnMainThread { onStatus(this, next) }
        }

        private fun offline(@StringRes message: Int) {
            ViewUtils.postOnMainThread { if (worker === this) {
                link = Link.Offline(message)
                Cc2Bridge.report(status, false)
            } }
        }

        private fun now() = System.nanoTime() / 1_000_000

        private companion object { const val POLL_AFTER_MS = 10_000L }
    }
}
