package ru.ytkab0bp.slicebeam.components.bed_menu

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.launchAppActivityResult
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.utils.Prefs

/** What can be done with a finished slice; printer workflows stay in [SliceMenu]. */
object SliceMenuItems {
    fun interface SendAction {
        fun send(type: String, host: String, apiKey: String?, printer: ConfigObject, print: Boolean)
    }

    fun export(fragment: BedFragment) {
        val activity = fragment.getContext() as? Activity ?: return
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "application/x-gcode"
            putExtra(
                Intent.EXTRA_TITLE,
                fragment.glView!!.renderer.gcodeResult!!.getRecommendedName(),
            )
        }
        activity.launchAppActivityResult(intent, MainActivity.REQUEST_CODE_EXPORT_GCODE)
    }

    fun share(fragment: BedFragment) {
        val activity = fragment.getContext() as? Activity ?: return
        val file = BedFragment.tempGCodePath
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/x-gcode"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                // Preserve Samsung's display-name handling for the shared temporary file.
                val uri = FileProvider.getUriForFile(
                    activity,
                    BuildConfig.APPLICATION_ID + ".slicermore.files",
                    file,
                    BedFragment.tempFileName ?: file.name,
                )
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                putExtra(Intent.EXTRA_STREAM, Uri.fromFile(file))
            }
        }
        activity.startActivity(Intent.createChooser(intent, null))
    }

    fun toggleLightPreview(fragment: BedFragment) {
        val enabled = !Prefs.isPerformanceModeEnabled()
        Prefs.setPerformanceModeEnabled(enabled)
        val viewport = fragment.glView ?: return
        viewport.queueEvent {
            viewport.renderer.viewer?.applyPerformanceMode(enabled || Prefs.isLowRamDevice())
            // Rebuild the active model as well; otherwise the quality switch only
            // affects G-code until a model is loaded again.
            viewport.renderer.resetGlModels()
            viewport.requestRender()
        }
    }

    /** The selected printer when files can be sent to it, else null. */
    fun sendTarget(): ConfigObject? = SliceBeam.CONFIG?.let { it.findPrinter(it.presets?.get("printer")) }
        ?.takeIf { SlicePreparationTools.isSendTarget(it.get("host_type"), it.get("print_host")) }
}
