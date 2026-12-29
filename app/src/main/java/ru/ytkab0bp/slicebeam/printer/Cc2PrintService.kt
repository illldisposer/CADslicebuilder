package ru.ytkab0bp.slicebeam.printer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.R

/** Keeps watching a running print while the app is in the background, for messages and the time-lapse. */
class Cc2PrintService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = running(this, Cc2Monitor.status)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(RUNNING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else startForeground(RUNNING_ID, notification)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Foreground service refused", error)
            stopSelf()
            return START_NOT_STICKY
        }
        if (wake == null) try {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CADslicebuilder:print").apply { setReferenceCounted(false); acquire(MAX_MS) }
            @Suppress("DEPRECATION")
            wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "CADslicebuilder:print").apply { setReferenceCounted(false); acquire() }
        } catch (error: RuntimeException) {
            Log.w(TAG, "No wake lock", error)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        super.onDestroy()
        Cc2Monitor.onServiceEnded()
    }

    companion object {
        private const val TAG = "Cc2PrintService"
        private const val RUNNING = "cc2_print_running"
        private const val RESULT = "cc2_print_result"
        private const val RUNNING_ID = 4721
        private const val RESULT_ID = 4722
        private const val VIDEO_ID = 4723
        private const val MAX_MS = 72L * 60 * 60 * 1000

        fun start(context: Context): Boolean = runCatching {
            ContextCompat.startForegroundService(context, Intent(context, Cc2PrintService::class.java))
        }.onFailure { Log.w(TAG, "Service not started", it) }.isSuccess

        fun stop(context: Context) { context.stopService(Intent(context, Cc2PrintService::class.java)) }

        internal fun update(context: Context, status: Cc2Status) = show(context, RUNNING_ID, running(context, status))

        fun event(context: Context, title: String, text: String) =
            show(context, RESULT_ID, build(context, RESULT, title, text, openApp(context), false).build())

        fun video(context: Context, title: String, text: String, video: Uri?) {
            val open = if (video == null) openApp(context) else PendingIntent.getActivity(
                context, 1,
                Intent(Intent.ACTION_VIEW).setDataAndType(video, "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            show(context, VIDEO_ID, build(context, RESULT, title, text, open, false).build())
        }

        private fun running(context: Context, status: Cc2Status?): Notification {
            val minutes = ((status?.remainingSeconds ?: 0) + 59) / 60
            val left = when {
                minutes <= 0 -> ""
                minutes < 60 -> " · " + context.getString(R.string.PrinterRemaining, context.getString(R.string.PrinterMinutes, minutes))
                else -> " · " + context.getString(R.string.PrinterRemaining, context.getString(R.string.PrinterHoursMinutes, minutes / 60, minutes % 60))
            }
            val title = context.getString(R.string.PrintChannelRunning) + (status?.let { ": ${it.progress} %$left" } ?: "")
            return build(context, RUNNING, title, status?.fileName.orEmpty(), openApp(context), true)
                .setProgress(100, status?.progress ?: 0, status == null).build()
        }

        private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun build(
            context: Context, channel: String, title: String, text: String, open: PendingIntent, ongoing: Boolean,
        ): NotificationCompat.Builder {
            if (Build.VERSION.SDK_INT >= 26) manager(context).createNotificationChannel(NotificationChannel(
                channel, context.getString(if (ongoing) R.string.PrintChannelRunning else R.string.PrintChannelResult),
                if (ongoing) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH,
            ))
            return NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.printer_outline_28)
                .setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOngoing(ongoing).setOnlyAlertOnce(ongoing).setAutoCancel(!ongoing)
                .setPriority(if (ongoing) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
        }

        private fun show(context: Context, id: Int, notification: Notification) {
            runCatching { manager(context).notify(id, notification) }.onFailure { Log.w(TAG, "No notification", it) }
        }

        private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }
}
