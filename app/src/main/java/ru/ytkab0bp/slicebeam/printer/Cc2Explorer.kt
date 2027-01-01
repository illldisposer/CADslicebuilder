package ru.ytkab0bp.slicebeam.printer

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.components.bed_menu.SlicePreparationTools
import ru.ytkab0bp.slicebeam.utils.ElegooCc2Uploader
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.File
import java.io.IOException

/** State and jobs of the file explorer. Fields change on the main thread only; one job runs at a time. */
internal object Cc2Explorer {
    private const val TAG = "Cc2Explorer"

    enum class Side { PRINTER, PHONE }

    data class Transfer(val index: Int, val count: Int, val name: String, val percent: Int, val forPrint: Boolean = false)
    data class Message(@StringRes val text: Int, val args: List<Any> = emptyList(), val error: Boolean = false)

    var open by mutableStateOf(false)
        private set
    var side by mutableStateOf(Side.PRINTER)
        private set
    var storage by mutableStateOf(Cc2Storage.LOCAL)
        private set
    var files by mutableStateOf<List<Cc2File>>(emptyList())
        private set
    var disk by mutableStateOf<Cc2Disk?>(null)
        private set
    var folder by mutableStateOf<PhoneFolder?>(null)
        private set
    /** Path below the chosen folder as (id, name). */
    var path by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var items by mutableStateOf<List<PhoneFolder.Item>>(emptyList())
        private set
    /** File names on the printer side, document ids on the phone side. */
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var loading by mutableStateOf(false)
        private set
    var transfer by mutableStateOf<Transfer?>(null)
        private set
    var message by mutableStateOf<Message?>(null)
        private set
    var deleteAfter by mutableStateOf(false)

    @Volatile private var stopped = false
    private var loadRun = 0

    val busy: Boolean get() = transfer != null

    fun show(context: Context) {
        open = true
        message = null
        selected = emptySet()
        if (folder == null) folder = PhoneFolder.saved(context)
        reload(context)
    }

    fun close() {
        if (busy) return
        open = false
        loadRun++
        loading = false
    }

    fun switchTo(context: Context, next: Side) {
        if (busy || side == next) return
        side = next
        selected = emptySet()
        message = null
        reload(context)
    }

    fun switchTo(context: Context, next: Cc2Storage) {
        if (busy || storage == next) return
        storage = next
        files = emptyList()
        selected = emptySet()
        message = null
        reload(context)
    }

    fun toggle(key: String) {
        if (busy) return
        selected = if (key in selected) selected - key else selected + key
    }

    fun stop() { stopped = true }

    /** The file that is on the plate right now must not be removed. */
    fun printing(name: String): Boolean {
        val status = Cc2Monitor.status ?: return false
        return status.phase.active && status.fileName.substringAfterLast('/') == name
    }

    fun reload(context: Context) {
        val run = ++loadRun
        val app = context.applicationContext
        loading = true
        if (side == Side.PHONE) {
            val from = folder
            if (from == null) {
                items = emptyList()
                loading = false
                return
            }
            val parent = path.lastOrNull()?.first ?: from.rootId
            background {
                val result = runCatching { from.list(app, parent) }
                main {
                    if (run != loadRun) return@main
                    loading = false
                    items = result.getOrDefault(emptyList())
                    selected = selected.intersect(items.map { it.id }.toSet())
                    if (result.isFailure) {
                        folder = null
                        path = emptyList()
                        message = Message(R.string.FilesFolderLost, error = true)
                    }
                }
            }
            return
        }
        val from = storage
        background {
            var found = emptyList<Cc2File>()
            var space: Cc2Disk? = null
            var problem: Message? = null
            try {
                val access = waitForAccess()
                if (access == null) problem = Message(R.string.PrinterNotConnected, error = true)
                else {
                    found = Cc2FileTransfer.list(access.connection, from)
                    if (from == Cc2Storage.LOCAL) space = Cc2FileTransfer.disk(access.connection)
                }
            } catch (error: Cc2Exception) {
                Log.w(TAG, "File list failed", error)
                problem = when {
                    from == Cc2Storage.USB -> Message(R.string.FilesNoUsb, error = true)
                    error.reason == Cc2Exception.Reason.NO_ANSWER -> Message(R.string.FilesFirmware, error = true)
                    else -> describe(error)
                }
            }
            main {
                if (run != loadRun) return@main
                loading = false
                files = found
                disk = space
                selected = selected.intersect(found.map { it.name }.toSet())
                if (problem != null) message = problem
            }
        }
    }

    fun enter(context: Context, item: PhoneFolder.Item) {
        if (busy) return
        path = path + (item.id to item.name)
        selected = emptySet()
        reload(context)
    }

    fun up(context: Context) {
        if (busy || path.isEmpty()) return
        path = path.dropLast(1)
        selected = emptySet()
        reload(context)
    }

    fun folderChosen(context: Context, uri: Uri) {
        folder = PhoneFolder.choose(context.applicationContext, uri)
        path = emptyList()
        selected = emptySet()
        message = if (folder == null) Message(R.string.FilesFolderLost, error = true) else null
        if (side == Side.PHONE) reload(context)
    }

    /** Printer to phone. Needs a chosen folder. */
    fun copyToPhone(context: Context) {
        val to = folder ?: return
        val app = context.applicationContext
        val from = storage
        val parent = path.lastOrNull()?.first ?: to.rootId
        val chosen = files.filter { it.name in selected }
        val move = deleteAfter
        transfer(context, chosen, { it.name }) { file, progress ->
            val access = waitForAccess() ?: throw IOException()
            val target = to.create(app, parent, file.name)
            try {
                val output = app.contentResolver.openOutputStream(target) ?: throw IOException()
                output.use { out ->
                    Cc2FileTransfer.download(access.host, access.code, from, file, out) { progress(it, file.size) }
                }
            } catch (error: Exception) {
                to.delete(app, target)
                throw error
            }
            !move || printing(file.name) || runCatching {
                Cc2FileTransfer.delete((waitForAccess() ?: throw IOException()).connection, from, listOf(file.name))
            }.isSuccess
        }
    }

    /** Chosen STL and 3MF files, empty as soon as something else is chosen too. */
    fun chosenModels(): List<Uri> {
        val from = folder ?: return emptyList()
        val chosen = items.filter { it.id in selected }
        return if (side != Side.PHONE || chosen.any { !PhoneFolder.isModel(it.name) }) emptyList() else chosen.map { from.uri(it.id) }
    }

    /** Phone to the printer's internal storage; the printer takes no uploads to the USB stick. */
    fun copyToPrinter(context: Context) {
        val from = folder ?: return
        val app = context.applicationContext
        val chosen = items.filter { !it.folder && it.id in selected && PhoneFolder.isGCode(it.name) }
        val move = deleteAfter
        transfer(context, chosen, { it.name }) { item, progress ->
            val access = waitForAccess() ?: throw IOException()
            val copy = File(app.cacheDir, "cc2_explorer_upload.gcode")
            try {
                val input = app.contentResolver.openInputStream(from.uri(item.id)) ?: throw IOException()
                input.use { source -> copy.outputStream().use { source.copyTo(it) } }
                ElegooCc2Uploader.upload("http://${access.host}/upload", access.code, copy, item.name) { done, total ->
                    if (!progress(done, total)) throw Cc2FileTransfer.Stopped()
                }
            } finally {
                copy.delete()
            }
            !move || from.delete(app, from.uri(item.id))
        }
    }

    /** Runs [job] for every file. It returns false when only the clean-up afterwards failed. */
    private fun <T> transfer(
        context: Context, chosen: List<T>, name: (T) -> String,
        job: (T, progress: (Long, Long) -> Boolean) -> Boolean,
    ) {
        if (busy || chosen.isEmpty()) return
        stopped = false
        message = null
        transfer = Transfer(1, chosen.size, name(chosen[0]), 0)
        background {
            var done = 0
            var kept = false
            var result: Message? = null
            for ((index, file) in chosen.withIndex()) {
                var shown = -1
                val label = name(file)
                try {
                    if (stopped) throw Cc2FileTransfer.Stopped()
                    main { transfer = Transfer(index + 1, chosen.size, label, 0) }
                    val cleaned = job(file) { bytes, total ->
                        val percent = if (total > 0) (bytes * 100 / total).toInt().coerceIn(0, 100) else 0
                        if (percent != shown) {
                            shown = percent
                            main { if (transfer != null) transfer = Transfer(index + 1, chosen.size, label, percent) }
                        }
                        !stopped
                    }
                    if (!cleaned) kept = true
                    done++
                } catch (_: Cc2FileTransfer.Stopped) {
                    result = Message(R.string.FilesStopped, error = true)
                    break
                } catch (error: Exception) {
                    Log.w(TAG, "Transfer failed", error)
                    // The uploader explains itself; the other errors are technical.
                    val reason = error.message?.takeIf { error is IOException && it.length > 40 }
                    result = Message(R.string.FilesFailed, listOf(label, reason ?: R.string.FilesFailedReason), true)
                    break
                }
            }
            main {
                transfer = null
                selected = emptySet()
                message = result ?: if (kept) Message(R.string.FilesNotDeleted, error = true) else Message(R.string.FilesDone, listOf(done))
                reload(context)
            }
        }
    }

    fun deleteSelected(context: Context) {
        if (busy) return
        val app = context.applicationContext
        val onPrinter = side == Side.PRINTER
        val from = storage
        val phone = folder
        val names = files.map { it.name }.filter { it in selected && !printing(it) }
        val ids = items.filter { !it.folder && it.id in selected }.map { it.id }
        val count = if (onPrinter) names.size else ids.size
        if (count == 0) return
        loading = true
        background {
            val result = try {
                if (onPrinter) {
                    val access = waitForAccess()
                    if (access == null) Message(R.string.PrinterNotConnected, error = true)
                    else {
                        Cc2FileTransfer.delete(access.connection, from, names)
                        Message(R.string.FilesDeleted, listOf(count))
                    }
                } else {
                    val gone = ids.count { phone?.delete(app, phone.uri(it)) == true }
                    if (gone == count) Message(R.string.FilesDeleted, listOf(count)) else Message(R.string.FilesNotDeleted, error = true)
                }
            } catch (error: Cc2Exception) {
                describe(error)
            }
            main {
                selected = emptySet()
                message = result
                reload(context)
            }
        }
    }

    /** Reads the file first, because only its content tells which filament slots it uses. */
    fun print(context: Context) {
        val file = files.firstOrNull { it.name in selected } ?: return
        if (busy) return
        val app = context.applicationContext
        val from = storage
        stopped = false
        message = null
        transfer = Transfer(1, 1, file.name, 0, forPrint = true)
        background {
            val copy = File(app.cacheDir, "cc2_explorer_print.gcode")
            var result: Message? = null
            try {
                val access = waitForAccess() ?: throw IOException()
                var shown = -1
                copy.outputStream().use { out ->
                    Cc2FileTransfer.download(access.host, access.code, from, file, out) { bytes ->
                        val percent = if (file.size > 0) (bytes * 100 / file.size).toInt().coerceIn(0, 100) else 0
                        if (percent != shown) {
                            shown = percent
                            main { if (transfer != null) transfer = Transfer(1, 1, file.name, percent, forPrint = true) }
                        }
                        !stopped
                    }
                }
                val tools = SlicePreparationTools.readUsedTools(copy).takeIf { it.isNotEmpty() } ?: intArrayOf(0)
                Cc2Monitor.offerStart(file.name, tools, copy, from)
            } catch (_: Cc2FileTransfer.Stopped) {
                result = Message(R.string.FilesStopped, error = true)
            } catch (error: Exception) {
                Log.w(TAG, "Print file could not be read", error)
                result = Message(R.string.FilesFailed, listOf(file.name, R.string.FilesFailedReason), true)
            } finally {
                copy.delete()
            }
            main {
                transfer = null
                message = result
                if (result == null) close()
            }
        }
    }

    private fun waitForAccess(): Cc2Monitor.Access? {
        repeat(40) {
            Cc2Monitor.access()?.let { return it }
            if (Cc2Monitor.link is Cc2Monitor.Link.Offline || stopped && busy) return null
            Thread.sleep(300)
        }
        return Cc2Monitor.access()
    }

    private fun describe(error: Cc2Exception): Message = Cc2Monitor.describe(error).let {
        Message(it.message, if (it.detail.isEmpty()) emptyList() else listOf(it.detail), true)
    }

    private fun main(block: () -> Unit) = ViewUtils.postOnMainThread(block)

    private fun background(block: () -> Unit) {
        Thread({
            try {
                block()
            } catch (error: Exception) {
                Log.e(TAG, "File job failed", error)
                main { transfer = null; loading = false }
            }
        }, "Cc2Explorer").apply { isDaemon = true }.start()
    }
}
