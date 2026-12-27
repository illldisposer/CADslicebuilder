package ru.ytkab0bp.slicebeam.utils

import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.R
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Finds new CADslicebuilder releases on GitHub, loads the APK with Android's download service and hands
 * it to the system installer. Nothing is downloaded or installed without the user's tap.
 */
object GitHubUpdater {
    private const val LATEST_RELEASE = "https://api.github.com/repos/illldisposer/CADslicebuilder/releases/latest"
    private const val RELEASE_ASSET_PREFIX = "https://github.com/illldisposer/CADslicebuilder/releases/download/"
    private const val MAX_APK_BYTES = 800L * 1024 * 1024
    private const val APK_MIME = "application/vnd.android.package-archive"
    private const val PREFS = "github_updater"
    private const val KEY_DOWNLOAD_ID = "cad_download_id"
    private const val KEY_DOWNLOAD_VERSION = "cad_download_version"
    private const val POLL_MS = 700L
    private const val TAG = "GitHubUpdater"

    internal data class Release(val version: String, val url: String, val bytes: Long)

    internal sealed interface State {
        data object Hidden : State
        data class Available(val release: Release) : State
        data class Downloading(val version: String, val percent: Int) : State
        data class Ready(val version: String) : State
        data class Failed(val message: String) : State
    }

    /** What the update window shows; read in composition by the main window and the About page. */
    internal var state by mutableStateOf<State>(State.Hidden)
        private set

    private val main by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { Handler(Looper.getMainLooper()) }
    private val checkInProgress = AtomicBoolean(false)
    private val pollInProgress = AtomicBoolean(false)
    private var checkedThisStart = false

    /** Once per app start, silent unless there is something new. */
    fun checkAtAppStart(context: Context) {
        if (checkedThisStart) return
        checkedThisStart = true
        check(context.applicationContext, null)
    }

    /** Manual check from the About page. */
    fun check(activity: Activity, status: (String) -> Unit) {
        check(activity.applicationContext) { message ->
            if (!activity.isFinishing && !activity.isDestroyed) status(message)
        }
    }

    fun dismiss() {
        state = State.Hidden
    }

    private fun check(context: Context, status: ((String) -> Unit)?) {
        if (!checkInProgress.compareAndSet(false, true)) {
            post(status, context.getString(R.string.UpdateCheckRunning))
            return
        }
        Thread({
            try {
                val connection = open(LATEST_RELEASE)
                val json = try {
                    connection.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    connection.disconnect()
                }
                val release = parseRelease(json)
                if (release == null || compareVersions(release.version, BuildConfig.VERSION_NAME) <= 0) {
                    forgetDownload(context)
                    post(status, context.getString(R.string.UpdateNone, BuildConfig.VERSION_NAME))
                    return@Thread
                }
                post(status, context.getString(R.string.UpdateFound, release.version))
                val stored = storedDownload(context)
                val next = when {
                    stored == null || stored.first != release.version -> State.Available(release)
                    else -> when (downloadStatus(context, stored.second)?.first) {
                        DownloadManager.STATUS_SUCCESSFUL -> State.Ready(release.version)
                        DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                            poll(context, release.version, stored.second)
                            // Already loading in the background: at app start the window opens when it is done.
                            if (status == null) State.Hidden else State.Downloading(release.version, 0)
                        }
                        else -> State.Available(release)
                    }
                }
                main.post { state = next }
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed", e)
                post(status, context.getString(R.string.UpdateCheckFailed))
            } finally {
                checkInProgress.set(false)
            }
        }, "cad-update-check").start()
    }

    internal fun download(context: Context, release: Release) {
        val app = context.applicationContext
        try {
            forgetDownload(app)
            val file = apkFile(app, release.version) ?: error("no download folder")
            file.delete()
            val request = DownloadManager.Request(Uri.parse(release.url))
                .setTitle("CADslicebuilder ${release.version}")
                .setMimeType(APK_MIME)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverRoaming(false)
                .setDestinationUri(Uri.fromFile(file))
            val id = manager(app).enqueue(request)
            prefs(app).edit().putLong(KEY_DOWNLOAD_ID, id).putString(KEY_DOWNLOAD_VERSION, release.version).apply()
            state = State.Downloading(release.version, 0)
            poll(app, release.version, id)
        } catch (e: Exception) {
            Log.w(TAG, "Update download could not start", e)
            state = State.Failed(app.getString(R.string.UpdateDownloadFailed))
        }
    }

    /** Opens Android's installer; it asks once for permission and checks the app's signature. */
    internal fun install(activity: Context, version: String) {
        val app = activity.applicationContext
        val stored = storedDownload(app)
        val uri = stored?.let { runCatching { manager(app).getUriForDownloadedFile(it.second) }.getOrNull() }
        if (stored == null || uri == null || !isOurApk(app, version)) {
            forgetDownload(app)
            state = State.Failed(app.getString(R.string.UpdateFileBroken))
            return
        }
        try {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            state = State.Hidden
        } catch (e: ActivityNotFoundException) {
            state = State.Failed(app.getString(R.string.UpdateInstallFailed))
        } catch (e: SecurityException) {
            state = State.Failed(app.getString(R.string.UpdateInstallFailed))
        }
    }

    private fun poll(context: Context, version: String, id: Long) {
        if (!pollInProgress.compareAndSet(false, true)) return
        Thread({
            try {
                while (true) {
                    val (status, percent) = downloadStatus(context, id) ?: break
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        main.post { state = State.Ready(version) }
                        break
                    }
                    if (status == DownloadManager.STATUS_FAILED) {
                        forgetDownload(context)
                        main.post { state = State.Failed(context.getString(R.string.UpdateDownloadFailed)) }
                        break
                    }
                    // A window the user closed stays closed until the file is complete.
                    main.post { if (state is State.Downloading) state = State.Downloading(version, percent) }
                    Thread.sleep(POLL_MS)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Update progress failed", e)
            } finally {
                pollInProgress.set(false)
            }
        }, "cad-update-progress").start()
    }

    /** Status and percent, or null when Android no longer knows the download. */
    private fun downloadStatus(context: Context, id: Long): Pair<Int, Int>? =
        manager(context).query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            fun long(name: String) = cursor.getLong(cursor.getColumnIndexOrThrow(name))
            val total = long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val done = long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            long(DownloadManager.COLUMN_STATUS).toInt() to if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        }

    private fun isOurApk(context: Context, version: String): Boolean {
        val file = apkFile(context, version) ?: return false
        val info = runCatching { context.packageManager.getPackageArchiveInfo(file.path, 0) }.getOrNull()
        return info?.packageName == context.packageName
    }

    private fun forgetDownload(context: Context) {
        storedDownload(context)?.let { (_, id) -> runCatching { manager(context).remove(id) } }
        prefs(context).edit().remove(KEY_DOWNLOAD_ID).remove(KEY_DOWNLOAD_VERSION).apply()
    }

    private fun storedDownload(context: Context): Pair<String, Long>? {
        val id = prefs(context).getLong(KEY_DOWNLOAD_ID, -1L)
        val version = prefs(context).getString(KEY_DOWNLOAD_VERSION, null)
        return if (id < 0L || version == null) null else version to id
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun manager(context: Context) = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private fun apkFile(context: Context, version: String): File? =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "CADslicebuilder-$version.apk") }

    /** The release tag is always "latest", so the version comes from the title "CADslicebuilder 1.2.3-beta". */
    internal fun parseRelease(text: String): Release? {
        val json = JSONObject(text)
        if (json.optBoolean("draft")) return null
        val version = Regex("""\d+(?:\.\d+)+(?:-[A-Za-z0-9.]+)?""").find(json.optString("name"))?.value ?: return null
        val assets = json.optJSONArray("assets") ?: return null
        for (index in 0 until assets.length()) {
            val asset = assets.getJSONObject(index)
            val url = asset.optString("browser_download_url")
            val size = asset.optLong("size", -1L)
            if (asset.optString("name").endsWith(".apk", ignoreCase = true) &&
                url.startsWith(RELEASE_ASSET_PREFIX) && size in 1..MAX_APK_BYTES
            ) return Release(version, url, size)
        }
        return null
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "CADslicebuilder-Android")
            setRequestProperty("Accept", "application/vnd.github+json")
            instanceFollowRedirects = true
            connect()
            if (responseCode !in 200..299) error("HTTP $responseCode")
        }

    internal fun compareVersions(a: String, b: String): Int {
        val left = parseVersion(a) ?: return -1
        val right = parseVersion(b) ?: return 1
        for (index in 0 until maxOf(left.size, right.size)) {
            val diff = left.getOrElse(index) { 0 }.compareTo(right.getOrElse(index) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    private fun parseVersion(value: String): List<Int>? {
        val normalized = value.removePrefix("v").substringBefore('-').substringBefore('+')
        if (normalized.isBlank() || !normalized.matches(Regex("\\d+(\\.\\d+)*"))) return null
        return normalized.split('.').map { it.toIntOrNull() ?: return null }
    }

    private fun post(status: ((String) -> Unit)?, message: String) {
        if (status != null) main.post { status(message) }
    }
}
