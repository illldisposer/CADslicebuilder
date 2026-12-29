package ru.ytkab0bp.slicebeam.printer

import android.graphics.BitmapFactory
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL

/**
 * One shared connection to the printer's camera (MJPEG on port 8080, no access code). The printer serves
 * only about four viewers and may keep a slot after a viewer left, so window, small button and time-lapse
 * all use this one.
 */
internal object Cc2Camera {
    private const val TAG = "Cc2Camera"
    private const val PORT = 8080
    private const val DEFAULT_PATH = "/?action=stream"
    private const val FRESH_MS = 3_000L
    private val RETRY_MS = longArrayOf(3_000, 5_000, 10_000, 30_000)

    enum class Problem(@StringRes val text: Int) {
        MISSING(R.string.PrinterCameraMissing),
        REFUSED(R.string.PrinterCameraRefused),
        NO_FRAMES(R.string.PrinterCameraNoFrames),
        FORMAT(R.string.PrinterCameraFormat),
    }

    var picture by mutableStateOf<ImageBitmap?>(null)
        private set
    /** Why there is no picture, once an attempt has failed. */
    var problem by mutableStateOf<Problem?>(null)
        private set

    private class FormatException : IOException("unreadable frames")

    private var viewers = 0
    private var stream: Stream? = null
    @Volatile private var lastFrame: ByteArray? = null
    @Volatile private var lastFrameAt = 0L

    /** Main thread. Every call needs one [release]. */
    fun acquire(host: String) {
        viewers++
        if (stream?.host != host) {
            stream?.end()
            picture = null
            problem = null
            stream = Stream(host).also { it.start() }
        }
    }

    fun release() {
        viewers = (viewers - 1).coerceAtLeast(0)
        // The next viewer often follows at once, for example when the window is minimized.
        ViewUtils.postOnMainThread({
            if (viewers == 0) {
                stream?.end()
                stream = null
                picture = null
            }
        }, 1_000)
    }

    /** One JPEG for the time-lapse; from the running stream if there is one. Blocking. */
    fun snapshot(host: String): ByteArray? {
        lastFrame?.takeIf { now() - lastFrameAt < FRESH_MS }?.let { return it }
        return try {
            open(host, DEFAULT_PATH).let { connection ->
                try {
                    MjpegReader(connection.inputStream.buffered(64 * 1024)).next()
                } finally {
                    connection.disconnect()
                }
            }
        } catch (error: IOException) {
            Log.w(TAG, "No camera picture: $error")
            null
        }
    }

    private fun open(host: String, path: String): HttpURLConnection {
        val connection = URL("http", host, PORT, path).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 10_000
        connection.useCaches = false
        connection.setRequestProperty("Connection", "close")
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
        } catch (error: IOException) {
            connection.disconnect()
            throw error
        }
        return connection
    }

    internal fun problemOf(error: IOException, cameraFound: Boolean?): Problem = when {
        cameraFound == false -> Problem.MISSING
        error is FormatException -> Problem.FORMAT
        error is ConnectException -> Problem.REFUSED
        else -> Problem.NO_FRAMES
    }

    /** Path from the printer's own answer, only if it points to the camera port of the same printer. */
    internal fun pathFrom(address: String?, host: String): String? = runCatching { URL(address) }.getOrNull()
        ?.takeIf { it.host == host && it.port == PORT }?.file?.takeIf { it.startsWith("/") }

    private fun now() = System.nanoTime() / 1_000_000

    private class Stream(val host: String) : Thread("Cc2Camera") {
        @Volatile private var ended = false
        @Volatile private var connection: HttpURLConnection? = null

        init { isDaemon = true }

        fun end() {
            ended = true
            interrupt()
            // Closing a socket is network work and not allowed on the main thread.
            val open = connection
            if (open != null) Thread { runCatching { open.disconnect() } }.start()
        }

        override fun run() {
            var path = DEFAULT_PATH
            var attempt = 0
            while (!ended) {
                val startedAt = now()
                try {
                    read(path)
                } catch (error: IOException) {
                    if (ended) return
                    Log.w(TAG, "Camera stream failed: $error")
                    val reason = problemOf(error, Cc2Monitor.status?.camera)
                    ViewUtils.postOnMainThread {
                        if (stream === this) {
                            picture = null
                            problem = reason
                        }
                    }
                    if (attempt == 0) path = ask() ?: path
                }
                if (ended) return
                if (lastFrameAt > startedAt) attempt = 0
                try { sleep(RETRY_MS[minOf(attempt++, RETRY_MS.lastIndex)]) } catch (_: InterruptedException) { return }
            }
        }

        /** The printer names its stream address; on some firmware the request also switches the stream on. */
        private fun ask(): String? = try {
            Cc2Monitor.access()?.connection?.request(1042, timeoutMs = 6_000)?.let { pathFrom(it.string("url"), host) }
        } catch (error: Cc2Exception) {
            Log.w(TAG, "Camera request failed", error)
            null
        } catch (_: InterruptedException) {
            null
        }

        private fun read(path: String) {
            val open = open(host, path)
            connection = open
            try {
                val reader = MjpegReader(open.inputStream.buffered(64 * 1024))
                var shownAt = 0L
                var unreadable = 0
                while (!ended) {
                    val frame = reader.next() ?: throw IOException("camera closed the stream")
                    val time = now()
                    if (time - shownAt < 100) continue
                    shownAt = time
                    val bitmap = BitmapFactory.decodeByteArray(frame, 0, frame.size)
                    if (bitmap == null) {
                        if (++unreadable > 20) throw FormatException()
                        continue
                    }
                    unreadable = 0
                    lastFrame = frame
                    lastFrameAt = time
                    val image = bitmap.asImageBitmap()
                    ViewUtils.postOnMainThread {
                        if (stream === this) {
                            picture = image
                            problem = null
                        }
                    }
                }
            } finally {
                connection = null
                open.disconnect()
            }
        }
    }
}
