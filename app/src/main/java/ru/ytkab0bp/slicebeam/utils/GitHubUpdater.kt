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
import androidx.core.content.FileProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.R
import java.io.File
import java.io.IOException
import java.io.InputStream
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
    /** Version whose APK this app put together itself instead of Android's download service. */
    private const val KEY_BUILT_VERSION = "cad_built_version"
    private const val MAP_SUFFIX = ".map"
    private const val MAX_MAP_BYTES = 40 * 1024 * 1024
    private const val POLL_MS = 700L
    private const val INFO_NAME = "update-info.json"
    private const val PICTURE_NAME = "update-bild.jpg"
    private const val MAX_INFO_BYTES = 64 * 1024
    private const val MAX_PICTURE_BYTES = 4 * 1024 * 1024
    private const val TAG = "GitHubUpdater"

    /** [mapUrl] leads to the list of blocks for a partial download; [plan] is what this phone still lacks. */
    internal data class Release(
        val version: String,
        val url: String,
        val bytes: Long,
        val mapUrl: String? = null,
        val plan: ApkDelta.Plan? = null,
        val infoUrl: String? = null,
        val pictureUrl: String? = null,
    ) {
        val downloadBytes: Long get() = plan?.downloadBytes ?: bytes
    }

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

    /** Text and picture of the release that is offered; null when it brings none. */
    internal var news by mutableStateOf<UpdateNews?>(null)
        private set

    private val main by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { Handler(Looper.getMainLooper()) }
    private val checkInProgress = AtomicBoolean(false)
    private val pollInProgress = AtomicBoolean(false)
    private val buildInProgress = AtomicBoolean(false)
    private const val AGAIN_MS = 10L * 60 * 1000
    private const val RETRY_MS = 60_000L
    // Main thread only.
    private var lastAutoCheck: Long? = null
    @Volatile private var lastCheckFailed = false
    /** "Later" stays valid until the app is opened anew. */
    private var laterFor: String? = null
    /** A partial update that did not fit is not offered again; the whole file is. */
    @Volatile private var partialFailedFor: String? = null

    /**
     * Silent unless there is something new. [opened] is true when the user opened the app; the process may be
     * much older than that, because a running print keeps it alive. Otherwise it only came back to the front.
     */
    fun checkQuietly(context: Context, opened: Boolean) {
        if (opened) laterFor = null
        if (state != State.Hidden) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!opened && !isDue(lastAutoCheck, now, lastCheckFailed)) return
        lastAutoCheck = now
        check(context.applicationContext, null)
    }

    internal fun isDue(last: Long?, now: Long, failed: Boolean): Boolean =
        last == null || now - last >= if (failed) RETRY_MS else AGAIN_MS

    /** Manual check from the About page. */
    fun check(activity: Activity, status: (String) -> Unit) {
        check(activity.applicationContext) { message ->
            if (!activity.isFinishing && !activity.isDestroyed) status(message)
        }
    }

    fun dismiss() {
        when (val shown = state) {
            is State.Available -> laterFor = shown.release.version
            is State.Ready -> laterFor = shown.version
            else -> Unit
        }
        state = State.Hidden
    }

    private fun check(context: Context, status: ((String) -> Unit)?) {
        if (!checkInProgress.compareAndSet(false, true)) {
            post(status, context.getString(R.string.UpdateCheckRunning))
            return
        }
        Thread({
            try {
                val found = fetchLatest()
                lastCheckFailed = false
                if (found == null || compareVersions(found.version, BuildConfig.VERSION_NAME) <= 0) {
                    forgetDownload(context)
                    post(status, context.getString(R.string.UpdateNone, BuildConfig.VERSION_NAME))
                    return@Thread
                }
                post(status, context.getString(R.string.UpdateFound, found.version))
                UpdateNotice.seen(context, found.version)
                if (buildInProgress.get()) return@Thread
                loadNews(found)
                if (builtVersion(context) == found.version && isOurApk(context, found.version)) {
                    main.post { show(State.Ready(found.version), found.version, status == null) }
                    return@Thread
                }
                val stored = storedDownload(context)
                val release = if (stored?.first == found.version) found else withPlan(context, found)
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
                main.post { show(next, found.version, status == null) }
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed", e)
                lastCheckFailed = true
                post(status, context.getString(R.string.UpdateCheckFailed))
            } finally {
                checkInProgress.set(false)
            }
        }, "cad-update-check").start()
    }

    /** Blocking; also used by the background check. */
    internal fun fetchLatest(): Release? {
        val connection = open(LATEST_RELEASE)
        return parseRelease(try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        })
    }

    internal fun fetchNews(release: Release): UpdateNews? =
        release.infoUrl?.let { UpdateNews.parse(String(small(it, MAX_INFO_BYTES), Charsets.UTF_8), release.version) }

    /** A quiet check never replaces a window that is already open. */
    private fun show(next: State, version: String, quiet: Boolean) {
        if (quiet && (state != State.Hidden || laterFor == version)) return
        state = next
    }

    internal fun download(context: Context, release: Release) {
        val app = context.applicationContext
        if (release.plan != null) {
            buildUpdate(app, release, release.plan)
            return
        }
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

    /** The window must never fail or wait long because of the text or the picture. */
    private fun loadNews(release: Release) {
        if (news?.version == release.version) return
        val loaded = try {
            fetchNews(release)
        } catch (e: Exception) {
            Log.w(TAG, "No release text", e)
            null
        }
        val picture = if (loaded == null) null else try {
            release.pictureUrl?.let { UpdateNews.decode(small(it, MAX_PICTURE_BYTES)) }
        } catch (e: Exception) {
            Log.w(TAG, "No release picture", e)
            null
        }
        main.post { news = loaded?.copy(picture = picture) }
    }

    private fun small(url: String, limit: Int): ByteArray {
        val connection = open(url)
        try {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            connection.inputStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > limit) throw IOException("file too large")
                }
            }
            return out.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    /** Adds the partial download when the release offers one and it is clearly smaller. */
    private fun withPlan(context: Context, release: Release): Release {
        val mapUrl = release.mapUrl ?: return release
        if (partialFailedFor == release.version) return release
        return try {
            val connection = open(mapUrl)
            val map = try {
                if (connection.contentLength > MAX_MAP_BYTES) error("map too large")
                ApkDelta.readMap(connection.inputStream)
            } finally {
                connection.disconnect()
            }
            if (map.size != release.bytes) return release
            val plan = ApkDelta.plan(map, File(context.applicationInfo.sourceDir))
            if (plan.downloadBytes < release.bytes * 3 / 4) release.copy(plan = plan) else release
        } catch (e: Exception) {
            Log.w(TAG, "No partial update", e)
            release
        }
    }

    /** Loads the changed blocks and puts the new APK together next to the installed one. */
    private fun buildUpdate(app: Context, release: Release, plan: ApkDelta.Plan) {
        if (!buildInProgress.compareAndSet(false, true)) return
        state = State.Downloading(release.version, 0)
        Thread({
            try {
                forgetDownload(app)
                val target = apkFile(app, release.version) ?: error("no download folder")
                target.delete()
                if (target.parentFile!!.usableSpace < plan.map.size + 50_000_000L) throw IOException("no space")
                var shown = -1
                ApkDelta.build(plan, File(app.applicationInfo.sourceDir), target, { openRange(release.url, it) }) { done ->
                    val percent = if (plan.downloadBytes > 0) (done * 100 / plan.downloadBytes).toInt() else 100
                    if (percent != shown) {
                        shown = percent
                        main.post { if (state is State.Downloading) state = State.Downloading(release.version, percent) }
                    }
                }
                prefs(app).edit().putString(KEY_BUILT_VERSION, release.version).commit()
                main.post { state = State.Ready(release.version) }
            } catch (e: ApkDelta.MismatchException) {
                Log.w(TAG, "Partial update does not match", e)
                partialFailedFor = release.version
                main.post { state = State.Available(release.copy(plan = null)) }
            } catch (e: Exception) {
                Log.w(TAG, "Partial update failed", e)
                main.post { state = State.Failed(app.getString(R.string.UpdateDownloadFailed)) }
            } finally {
                buildInProgress.set(false)
            }
        }, "cad-update-build").start()
    }

    private fun openRange(url: String, range: ApkDelta.Range): InputStream {
        var last: IOException? = null
        repeat(3) { attempt ->
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("User-Agent", "CADslicebuilder-Android")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Range", "bytes=${range.start}-${range.end - 1}")
                if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL) return connection.inputStream
                last = IOException("HTTP ${connection.responseCode} for a range")
            } catch (e: IOException) {
                last = e
            }
            connection.disconnect()
            Thread.sleep(1_000L * (attempt + 1))
        }
        throw last ?: IOException("no range")
    }

    /** Opens Android's installer; it asks once for permission and checks the app's signature. */
    internal fun install(activity: Context, version: String) {
        val app = activity.applicationContext
        val stored = storedDownload(app)
        val uri = if (builtVersion(app) == version) runCatching {
            FileProvider.getUriForFile(app, BuildConfig.APPLICATION_ID + ".slicermore.files", apkFile(app, version)!!)
        }.getOrNull() else stored?.let { runCatching { manager(app).getUriForDownloadedFile(it.second) }.getOrNull() }
        if (uri == null || !isOurApk(app, version)) {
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

    private fun builtVersion(context: Context): String? = prefs(context).getString(KEY_BUILT_VERSION, null)

    private fun forgetDownload(context: Context) {
        builtVersion(context)?.let { apkFile(context, it)?.delete() }
        storedDownload(context)?.let { (_, id) -> runCatching { manager(context).remove(id) } }
        prefs(context).edit().remove(KEY_DOWNLOAD_ID).remove(KEY_DOWNLOAD_VERSION).remove(KEY_BUILT_VERSION).apply()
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
        fun find(suffix: String): JSONObject? = (0 until assets.length()).map(assets::getJSONObject).firstOrNull {
            it.optString("name").endsWith(suffix, ignoreCase = true) &&
                it.optString("browser_download_url").startsWith(RELEASE_ASSET_PREFIX) &&
                it.optLong("size", -1L) in 1..MAX_APK_BYTES
        }
        val apk = find(".apk") ?: return null
        return Release(
            version, apk.getString("browser_download_url"), apk.getLong("size"),
            find(".apk$MAP_SUFFIX")?.getString("browser_download_url"),
            infoUrl = find(INFO_NAME)?.getString("browser_download_url"),
            pictureUrl = find(PICTURE_NAME)?.getString("browser_download_url"),
        )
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
