package ru.ytkab0bp.slicebeam.ai

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Base64
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.utils.Prefs
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lets Cadi use the Blender app on the same phone through the add-on blender/cadi_blender.py.
 * Blender only works while it is visible, so it is brought to the front when it does not answer.
 */
object CadiBlender {
    /** Something only the user can fix; shown as is and not handed to the language model. */
    class UserError(message: String) : Exception(message)

    const val PACKAGE = "org.blender.blender"
    private const val BASE = "http://127.0.0.1:8765"
    private const val LIMIT_MS = 170_000L

    var code: String
        get() = Prefs.getPrefs()?.getString("cadi_blender_code", "") ?: ""
        set(v) { Prefs.getPrefs()?.edit()?.putString("cadi_blender_code", v.filter { it.isDigit() }.take(8))?.apply() }

    fun configured() = code.length == 8

    fun installed(context: Context) = context.packageManager.getLaunchIntentForPackage(PACKAGE) != null

    private class Answer(val status: Int, val body: ByteArray) {
        fun problem(): String = runCatching { JsonParser.parseString(String(body)).asJsonObject["fehler"].asString }.getOrDefault("Blender antwortet mit Fehler $status")
    }

    private fun call(path: String, body: ByteArray? = null, timeout: Int = 4000): Answer {
        val c = URL(BASE + path).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        try {
            c.connectTimeout = 2000
            c.readTimeout = timeout
            c.useCaches = false
            c.setRequestProperty("X-Cadi-Code", code)
            c.setRequestProperty("Connection", "close")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setFixedLengthStreamingMode(body.size)
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body) }
            }
            val status = c.responseCode
            val data = (if (status < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            return Answer(status, data)
        } finally { c.disconnect() }
    }

    private fun denied(a: Answer): Nothing = throw UserError(when (a.status) {
        401 -> "Der Blender-Zugangscode stimmt nicht. Du findest ihn in Blender unter Bearbeiten, Einstellungen, Add-ons, Cadi. Trag ihn hier unter „Einstellungen“ ein."
        404 -> "In Blender läuft noch das alte Test-Add-on. Installiere dort bitte die neue cadi_blender.py."
        else -> a.problem()
    })

    /** Checks the connection; null when everything is fine. Blocking. */
    fun test(context: Context): String? = try {
        if (!configured()) "Der Zugangscode hat 8 Ziffern."
        else call("/hallo").let { if (it.status == 200) null else denied(it) }
    } catch (e: UserError) { e.message } catch (e: IOException) {
        if (!installed(context)) "Blender ist auf diesem Handy nicht installiert."
        else "Blender antwortet nicht. Öffne es im geteilten Bildschirm neben dieser App und versuch es nochmal."
    }

    /** Whether Blender had to be brought to the front since [begin]. */
    @Volatile private var opened = false
    @Volatile private var cancelled = false

    fun cancel() { cancelled = true }

    private fun openBlender(context: Context, onStatus: (String) -> Unit) {
        if (opened) return
        opened = true
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE)
            ?: throw UserError("Blender ist auf diesem Handy nicht installiert.")
        onStatus("Ich öffne Blender. Lass es offen, ich melde mich, wenn das Teil fertig ist …")
        CadiBlenderService.start(context)
        // From the visible activity, otherwise Android refuses to switch apps.
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Call before a request that may use Blender. */
    fun begin() { opened = false; cancelled = false }

    /** Call when Cadi has her answer; tells the user if Blender is covering the app. */
    fun finish(context: Context, success: Boolean) {
        if (!opened) return
        opened = false
        CadiBlenderService.stop(context)
        CadiBlenderService.notifyDone(context, success)
    }

    /**
     * Runs [script] in Blender, with [part] as object "teil" if given, and returns the finished STL.
     * Throws [CadError] for mistakes in the script and [UserError] for everything the user must fix. Blocking.
     */
    fun run(context: Context, script: String, part: File?, onStatus: (String) -> Unit): ByteArray {
        if (!configured()) throw UserError("Blender ist noch nicht verbunden. Trag den Zugangscode aus dem Blender-Add-on unter „Einstellungen“ ein.")
        val request = JsonObject().apply {
            addProperty("skript", script)
            part?.let { addProperty("teil", Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
        }.toString().toByteArray()
        val end = System.currentTimeMillis() + LIMIT_MS
        onStatus("Ich baue das in Blender …")
        var id: String? = null
        var silentSince = System.currentTimeMillis()
        while (System.currentTimeMillis() < end) {
            if (cancelled) throw UserError("Okay, ich höre auf.")
            try {
                val job = id
                if (job == null) {
                    val hello = call("/hallo", timeout = 2500)
                    if (hello.status != 200) denied(hello)
                    val a = call("/auftrag", request, 30_000)
                    if (a.status != 202) denied(a)
                    id = JsonParser.parseString(String(a.body)).asJsonObject["id"].asString
                } else {
                    val a = call("/ergebnis/$job", timeout = 20_000)
                    when (a.status) {
                        200 -> return a.body
                        202 -> Unit
                        422 -> throw CadError(a.problem())
                        409 -> throw UserError(a.problem())
                        404 -> id = null // Blender was restarted: hand the job in again.
                        else -> denied(a)
                    }
                    // The server answers but Blender's own loop may be paused behind another app.
                    if (a.status == 202) {
                        val beat = runCatching { JsonParser.parseString(String(call("/ping").body)).asJsonObject["sekunden_seit_letztem_takt"].asDouble }.getOrDefault(0.0)
                        val waiting = String(a.body).contains("wartet")
                        if (waiting && beat > 12) openBlender(context, onStatus)
                    }
                }
                silentSince = System.currentTimeMillis()
            } catch (e: IOException) {
                if (System.currentTimeMillis() - silentSince > (if (id == null) 0 else 6000)) openBlender(context, onStatus)
            }
            Thread.sleep(700)
        }
        throw UserError("Blender hat nicht rechtzeitig geantwortet. Öffne Blender neben dieser App im geteilten Bildschirm, prüf den Haken beim Cadi-Add-on und versuch es nochmal.")
    }

    fun askForNotifications(activity: Activity?) {
        if (activity == null || Build.VERSION.SDK_INT < 33) return
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4711)
    }
}

/** Keeps Cadi awake for the short time in which Blender is in front. */
class CadiBlenderService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = notification(this, WORK, "Cadi baut in Blender", "Lass Blender offen, bis dein Teil fertig ist.", true)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(WORK_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            else startForeground(WORK_ID, n)
        } catch (e: RuntimeException) {
            android.util.Log.w("Cadi", "Foreground service refused", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Android allows about three minutes. */
    override fun onTimeout(startId: Int) { stopSelf() }

    companion object {
        private const val WORK = "cadi_blender_work"
        private const val DONE = "cadi_blender_done"
        private const val WORK_ID = 4711
        private const val DONE_ID = 4712

        fun start(context: Context) {
            runCatching { androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, CadiBlenderService::class.java)) }
                .onFailure { android.util.Log.w("Cadi", "Service not started", it) }
        }

        fun stop(context: Context) { context.stopService(Intent(context, CadiBlenderService::class.java)) }

        fun notifyDone(context: Context, success: Boolean) {
            val n = notification(context, DONE, if (success) "Cadi ist fertig" else "Cadi braucht dich kurz",
                if (success) "Tippe hier, um dir das Ergebnis anzusehen." else "Tippe hier, um zu lesen, was los ist.", false)
            runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(DONE_ID, n) }
        }

        fun clearDone(context: Context) { runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(DONE_ID) } }

        private fun notification(context: Context, channel: String, title: String, text: String, ongoing: Boolean): Notification {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel(channel, if (ongoing) "Cadi arbeitet in Blender" else "Cadi ist fertig",
                    if (ongoing) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH))
            val back = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return androidx.core.app.NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.square_stack_up_outline_28)
                .setContentTitle(title).setContentText(text)
                .setOngoing(ongoing).setAutoCancel(!ongoing)
                .setPriority(if (ongoing) androidx.core.app.NotificationCompat.PRIORITY_LOW else androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(PendingIntent.getActivity(context, 0, back, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .build()
        }
    }
}
