package ru.ytkab0bp.slicebeam.ai

import android.app.Activity
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationDelegate
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationPolicy
import ru.ytkab0bp.slicebeam.utils.ViewUtils

/** Opens Cadi from the menu or by „Hey Cadi“ and runs the wake-word listener while the app is visible. */
object CadiLauncher {
    private var wakeListener: CadiWakeListener? = null
    private var activity: Activity? = null
    private var isOpen = false

    fun open(bed: BedFragment, initialRequest: String? = null, handsFree: Boolean = false) {
        if (!CadiSwitch.enabled || isOpen || !bed.canShowWorkspaceComposeDialog()) return
        bed.showWorkspaceComposeDialog { dismiss ->
            AiCommandDialog(bed = bed, initialRequest = initialRequest, startHandsFree = handsFree, onDismiss = dismiss)
        }
    }

    internal fun dialogOpen(value: Boolean) {
        isOpen = value
        wakeListener?.pause(value)
    }

    fun onResume(activity: Activity) {
        this.activity = activity
        CadiSwitch.init(activity)
        CadiBlenderService.clearDone(activity)
        refresh()
        ViewUtils.postOnMainThread({
            val bed = runCatching { (activity as? MainActivity)?.navigationDelegate?.getCurrentFragment() as? BedFragment }.getOrNull()
            bed?.let { ru.ytkab0bp.slicebeam.utils.ProjectHistory.offerLastOnStart(it) }
        }, 2500)
    }

    fun onPause() {
        wakeListener?.stop()
        wakeListener = null
        AiVoice.stopSpeaking()
    }

    /** Starts or stops „Hey Cadi“ according to the setting. */
    fun refresh() {
        val act = activity ?: return
        val enabled = CadiSwitch.enabled && AiVoice.pref(AiVoice.PREF_WAKE) && AiVoice.hasMic(act) && AiVoice.isAvailable(act)
        if (!enabled) { wakeListener?.stop(); wakeListener = null; return }
        if (wakeListener == null) {
            wakeListener = CadiWakeListener(act) { rest -> onWake(act, rest) }.also {
                if (!isOpen) it.start() else { it.start(); it.pause(true) }
            }
        }
    }

    private fun onWake(act: Activity, rest: String) {
        val main = act as? MainActivity ?: return
        val nav = main.navigationDelegate as? MobileNavigationDelegate
        var bed = runCatching { main.navigationDelegate.getCurrentFragment() as? BedFragment }.getOrNull()
        if (bed == null && nav != null) {
            nav.switchToSlot(MobileNavigationPolicy.PREVIEW_SLOT)
            ViewUtils.postOnMainThread({
                bed = runCatching { main.navigationDelegate.getCurrentFragment() as? BedFragment }.getOrNull()
                bed?.let { open(it, rest.ifBlank { null }, true) }
            }, 500)
            return
        }
        bed?.let { open(it, rest.ifBlank { null }, true) }
    }
}
