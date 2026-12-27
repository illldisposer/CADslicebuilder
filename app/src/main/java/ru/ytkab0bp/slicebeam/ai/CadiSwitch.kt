package ru.ytkab0bp.slicebeam.ai

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import ru.ytkab0bp.slicebeam.utils.Prefs

/**
 * Main switch for Cadi, off until the user turns it on. Android restores the app's settings after a
 * reinstall, so the switch remembers which installation it was turned on in and is off again in a new one.
 */
object CadiSwitch {
    internal const val PREF_INSTALL = "cadi_enabled_install"
    private var installTime = 0L

    /** Read in composition, so the navigation follows the switch without a restart. */
    private var revision by mutableIntStateOf(0)

    val enabled: Boolean
        get() = revision >= 0 && isOn(Prefs.getPrefs()?.getLong(PREF_INSTALL, 0L) ?: 0L, installTime)

    fun init(context: Context) {
        installTime = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        }.getOrDefault(0L)
        revision++
    }

    fun set(value: Boolean) {
        val prefs = Prefs.getPrefs() ?: return
        prefs.edit().putLong(PREF_INSTALL, if (value) installTime else 0L).apply()
        // Listening and hands-free start off as well, even if a backup brought them back.
        if (value) {
            AiVoice.setPref(AiVoice.PREF_WAKE, false)
            AiVoice.setPref(AiVoice.PREF_HANDS_FREE, false)
        } else {
            AiVoice.stopSpeaking()
        }
        revision++
        CadiLauncher.refresh()
    }

    internal fun isOn(storedInstall: Long, currentInstall: Long): Boolean =
        storedInstall != 0L && storedInstall == currentInstall
}
