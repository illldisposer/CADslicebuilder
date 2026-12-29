package ru.ytkab0bp.slicebeam.printer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Takes one camera picture per layer and turns them into a short video when the print ends. */
internal object Cc2Timelapse {
    private const val TAG = "Cc2Timelapse"
    const val MIN_FRAMES = 12
    private const val MIN_GAP_MS = 3_000L

    /** Pictures of the current print. */
    var frames by mutableStateOf(0)
        private set

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Cc2Timelapse").apply { isDaemon = true } }
    private var job = ""
    private var layer = -1
    private var lastAt = 0L

    /** Main thread, for every status of a running print. */
    fun onStatus(context: Context, host: String, status: Cc2Status) {
        if (status.phase != Cc2Phase.PRINTING || status.layer <= 0) return
        val id = key(status)
        val time = System.nanoTime() / 1_000_000
        if (id == job && (status.layer == layer || time - lastAt < MIN_GAP_MS)) return
        job = id
        layer = status.layer
        lastAt = time
        val root = root(context)
        worker.execute {
            // Pictures of older prints are of no use any more.
            root.listFiles()?.filter { it.name != id }?.forEach { it.deleteRecursively() }
            val directory = File(root, id).apply { mkdirs() }
            val jpeg = Cc2Camera.snapshot(host)
            if (jpeg != null) runCatching { File(directory, "%05d.jpg".format(java.util.Locale.ROOT, status.layer)).writeBytes(jpeg) }
            val count = directory.list()?.size ?: 0
            ViewUtils.postOnMainThread { if (job == id) frames = count }
        }
    }

    /** Builds the video from what was collected; [done] gets the address or null, on the main thread. */
    fun finish(context: Context, name: String, done: (Uri?) -> Unit) {
        val id = job
        job = ""
        layer = -1
        val root = root(context)
        worker.execute {
            val directory = File(root, id)
            val result = try {
                val pictures = if (id.isEmpty()) emptyList() else directory.listFiles()?.sortedBy { it.name }.orEmpty()
                if (pictures.size < MIN_FRAMES) null else {
                    val video = File(root, "video.mp4")
                    TimelapseEncoder.encode(pictures, video)
                    try { publish(context, video, fileName(name)) } finally { video.delete() }
                }
            } catch (error: Exception) {
                Log.e(TAG, "Time-lapse failed", error)
                null
            }
            if (id.isNotEmpty()) directory.deleteRecursively()
            ViewUtils.postOnMainThread {
                frames = 0
                done(result)
            }
        }
    }

    internal fun key(status: Cc2Status): String =
        status.jobId.ifEmpty { status.fileName }.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(80).ifEmpty { "print" }

    internal fun fileName(print: String): String {
        val stem = print.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}._-]+"), "_").take(80).ifEmpty { "Druck" }
        val time = java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.ROOT).format(java.util.Date())
        return "Zeitraffer_${stem}_$time.mp4"
    }

    private fun root(context: Context) = File(context.applicationContext.filesDir, "timelapse").apply { mkdirs() }

    private fun publish(context: Context, video: File, name: String): Uri {
        if (Build.VERSION.SDK_INT < 29) {
            val folder = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: throw IOException("no storage")
            val target = File(folder, name)
            video.copyTo(target, overwrite = true)
            return FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".slicermore.files", target)
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CADslicebuilder")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("no gallery entry")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("gallery entry not writable")).use { out ->
                video.inputStream().use { it.copyTo(out) }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
        return uri
    }
}
