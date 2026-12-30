package ru.ytkab0bp.slicebeam.utils

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.R

/**
 * Tells the user about a new version while the app is closed. Android wakes the app about twice a day to ask
 * GitHub; no push service and no server of our own is involved. Each version is announced once.
 */
internal object UpdateNotice {
    const val EXTRA_OPEN = "open_update"
    private const val TAG = "UpdateNotice"
    private const val PREFS = "update_notice"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ASKED = "asked"
    private const val KEY_SYSTEM_ASKED = "system_asked"
    private const val KEY_ANNOUNCED = "announced"
    private const val CHANNEL = "app_updates"
    private const val NOTIFICATION_ID = 4720
    private const val JOB_ID = 4720
    private const val REQUEST_CODE = 4720
    private const val PERIOD_MS = 12L * 60 * 60 * 1000

    /** Read in composition; the permission can change outside the app. */
    private var revision by mutableIntStateOf(0)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    /** Switched on and also allowed by Android. */
    fun isActive(context: Context): Boolean = revision >= 0 && isEnabled(context) && isAllowed(context)

    /** From Android 13 on the app has to ask; once is enough, afterwards there is the switch in the settings. */
    fun shouldAsk(context: Context): Boolean =
        revision >= 0 && Build.VERSION.SDK_INT >= 33 && isEnabled(context) && !isAllowed(context) &&
            !prefs(context).getBoolean(KEY_ASKED, false)

    fun answer(activity: Activity, yes: Boolean) {
        prefs(activity).edit().putBoolean(KEY_ASKED, true).apply()
        change(activity, yes)
    }

    fun change(activity: Activity, on: Boolean) {
        prefs(activity).edit().putBoolean(KEY_ENABLED, on).putBoolean(KEY_ASKED, true).apply()
        schedule(activity)
        if (on && !isAllowed(activity)) requestPermission(activity)
        revision++
    }

    /** Called whenever the app comes to the front. */
    fun onResume(context: Context) {
        schedule(context)
        revision++
    }

    /** The update window has this version, so no message is needed any more. */
    fun seen(context: Context, version: String) {
        prefs(context).edit().putString(KEY_ANNOUNCED, version).apply()
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /** Android shows its question only a limited number of times; after that only its settings page helps. */
    private fun requestPermission(activity: Activity) {
        val prefs = prefs(activity)
        if (Build.VERSION.SDK_INT >= 33 && (!prefs.getBoolean(KEY_SYSTEM_ASKED, false) ||
                activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        ) {
            prefs.edit().putBoolean(KEY_SYSTEM_ASKED, true).apply()
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_CODE)
            return
        }
        val page = if (Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
        }
        runCatching { activity.startActivity(page) }.onFailure { Log.w(TAG, "No notification settings", it) }
    }

    private fun schedule(context: Context) {
        try {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (!isEnabled(context)) {
                scheduler.cancel(JOB_ID)
                return
            }
            // Scheduling again would restart the 12 hours every time the app is opened.
            if (scheduler.getPendingJob(JOB_ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
                    .setPeriodic(PERIOD_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build(),
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "No background check", e)
        }
    }

    /** Runs on a worker thread. */
    fun checkInBackground(app: Context) {
        if (!isEnabled(app) || !isAllowed(app) || isInFront()) return
        val release = GitHubUpdater.fetchLatest() ?: return
        if (!isNews(release.version, BuildConfig.VERSION_NAME, prefs(app).getString(KEY_ANNOUNCED, null))) return
        val headline = runCatching { GitHubUpdater.fetchNews(release)?.title(AppLanguage.current.code) }.getOrNull()
        if (isInFront()) return
        show(app, release.version, headline?.takeIf { it.isNotBlank() } ?: app.getString(R.string.UpdateNoticeTap))
        prefs(app).edit().putString(KEY_ANNOUNCED, release.version).apply()
    }

    internal fun isNews(found: String, installed: String, announced: String?): Boolean =
        found != announced && GitHubUpdater.compareVersions(found, installed) > 0

    private fun show(app: Context, version: String, text: String) {
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.UpdateNoticeChannel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            app, NOTIFICATION_ID,
            Intent(app, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_OPEN, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.arrow_down_to_square_outline_28)
                .setContentTitle(app.getString(R.string.UpdateNoticeTitle, version))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }

    /** With the app on screen the update window takes over. */
    private fun isInFront(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun isAllowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Started by Android about every 12 hours when there is a network connection. */
class UpdateCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Thread({
            val failed = try {
                UpdateNotice.checkInBackground(app)
                false
            } catch (e: Exception) {
                Log.w("UpdateNotice", "Background check failed", e)
                true
            }
            jobFinished(params, failed)
        }, "cad-update-notice").start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
