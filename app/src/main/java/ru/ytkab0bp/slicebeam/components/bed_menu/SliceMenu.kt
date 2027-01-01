package ru.ytkab0bp.slicebeam.components.bed_menu

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.components.SmartSliceDialog
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationDelegate
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationPolicy
import ru.ytkab0bp.slicebeam.slic3r.GCodeViewer
import ru.ytkab0bp.slicebeam.ui.navigation.WorkspaceDestination
import ru.ytkab0bp.slicebeam.ui.workspace.StepMainButton
import ru.ytkab0bp.slicebeam.ui.workspace.StepPanel
import ru.ytkab0bp.slicebeam.ui.workspace.StepRow
import ru.ytkab0bp.slicebeam.ui.workspace.StepSideButton
import ru.ytkab0bp.slicebeam.ui.workspace.StepStat
import ru.ytkab0bp.slicebeam.ui.workspace.StepTitle
import ru.ytkab0bp.slicebeam.ui.workspace.StepTool
import ru.ytkab0bp.slicebeam.ui.workspace.StepToolGrid
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.tr
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.components.PrinterUploadProgressDialog
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.utils.AnycubicGCodeProcessor
import ru.ytkab0bp.slicebeam.utils.IOUtils
import ru.ytkab0bp.slicebeam.utils.MmuFilamentSync
import ru.ytkab0bp.slicebeam.utils.QidiGCode3mfPackager
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.File
import java.io.IOException

/** Step 4: slices and shows the result. It also prepares the file for the printer, which step 5 starts. */
class SliceMenu : ListBedMenu() {
    private var revision by mutableIntStateOf(0)
    private var summary by mutableStateOf<SliceSummary?>(null)
    @Volatile private var preflightAnycubicScan: AnycubicGCodeProcessor.ScanResult? = null

    @Composable
    override fun WorkspaceContent(portrait: Boolean) {
        val bed = fragment ?: return
        val sliced = remember(revision, bed) { bed.hasSliceResult() }
        LaunchedEffect(revision, sliced) {
            summary = null
            // The renderer reads the file first; the numbers come from its viewer.
            while (sliced && summary == null) {
                summary = SliceSummary.read(bed)
                if (summary == null) delay(250)
            }
        }
        StepPanel {
            if (sliced) Result(bed) else Before(bed)
        }
    }

    @Composable
    private fun Before(bed: BedFragment) {
        StepTitle(tr("Bereit zum Slicen?"))
        StepRow(tr("Druckeinstellungen"), tr("Füllung, Wände, Stützen und mehr"), R.drawable.step_adjust) {
            navigation(bed)?.switchToSlot(MobileNavigationPolicy.PRINT_SLOT)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepSideButton(tr("Smart-Experte"), Modifier.weight(1f), enabled = bed.hasModel, icon = R.drawable.step_smart) { SmartSliceDialog.show(bed) }
            StepSideButton(tr("Kalibrieren"), Modifier.weight(1f), icon = R.drawable.step_calibrate) { showCalibrationWorkspace(bed) }
        }
        StepMainButton(tr("Slicen"), enabled = bed.hasModel, tag = "step-slice") { QuickSliceDialog.show(bed, it) }
        if (!bed.hasModel) Text(tr("Lade zuerst ein Modell."), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }

    @Composable
    private fun Result(bed: BedFragment) {
        StepTitle(tr("Slicen abgeschlossen"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepStat(tr("Druckzeit"), summary?.time ?: "…", Modifier.weight(1f))
            StepStat(tr("Filament"), summary?.weight ?: "…", Modifier.weight(1f))
            StepStat(tr("Schichten"), summary?.layers ?: "…", Modifier.weight(1f))
        }
        StepToolGrid(listOf(
            StepTool(tr("Druckinfo"), R.drawable.step_info) { showSliceInfoWorkspace(bed, this) },
            StepTool(tr("Schichten"), R.drawable.step_layers) { showSliceLayersWorkspace(bed) },
            StepTool(tr("Einfache Ansicht"), R.drawable.step_light_view, selected = revision >= 0 && Prefs.isPerformanceModeEnabled()) {
                SliceMenuItems.toggleLightPreview(bed)
                refreshInfoItems()
            },
        ), fixedColumns = 3)
        StepMainButton(tr("Weiter zum Drucken"), tag = "step-to-print") { bed.openStep(WorkspaceDestination.PRINTER) }
    }

    fun refreshItems(portrait: Boolean) = refreshInfoItems()

    fun refreshInfoItems() {
        revision++
    }

    /** Checks the file for the selected printer and opens the send window. */
    fun send(print: Boolean) {
        val printer = SliceMenuItems.sendTarget() ?: return
        refreshMmuAndPrepare(printer.get("host_type") ?: "octoprint", printer.get("print_host").orEmpty(),
            printer.get("printhost_apikey"), printer, print)
    }

    private fun refreshMmuAndPrepare(
        type: String,
        host: String,
        apiKey: String?,
        printer: ConfigObject,
        print: Boolean,
    ) {
        val bed = fragment ?: return
        val context = bed.getContext() ?: return
        preflightAnycubicScan = null
        val progress = bed.showPrinterUploadProgress(
            context.getString(if (SlicePrintPreparationDialog.isAnycubicKobra(printer))
                R.string.UploadAceChecking else R.string.UploadAnalyzingGcode),
        ) ?: return
        if (SlicePrintPreparationDialog.isAnycubicKobra(printer)) {
            MmuFilamentSync.synchronize(printer) { _, error ->
                if (error != null) {
                    bed.dismissPrinterUploadProgress(progress)
                    val activeContext = bed.getContext()
                    if (activeContext != null) {
                        bed.showWorkspaceMessageDialog(
                            title = activeContext.getString(R.string.MmuSyncFailed),
                            message = activeContext.getString(R.string.MmuAssignmentSyncFailed),
                            confirmLabel = activeContext.getString(android.R.string.ok),
                        )
                    }
                    return@synchronize
                }
                scanToolCountAndPrepare(type, host, apiKey, printer, print, progress)
            }
        } else {
            scanToolCountAndPrepare(type, host, apiKey, printer, print, progress)
        }
    }

    private fun scanToolCountAndPrepare(
        type: String,
        host: String,
        apiKey: String?,
        printer: ConfigObject,
        print: Boolean,
        progress: PrinterUploadProgressDialog,
    ) {
        val bed = fragment ?: return
        val gcode: File = BedFragment.tempGCodePath
        progress.setMessage(bed.getContext()?.getString(R.string.UploadAnalyzingGcode).orEmpty())
        IOUtils.IO_POOL.execute {
            val qidiPreflight = QidiGCode3mfPackager.isQidiQ2(printer)
            val preflightStartedAt = android.os.SystemClock.elapsedRealtime()
            val preflight = try {
                if (SlicePreparationTools.isAnycubicKobra3Model(printer.get("printer_model"))) {
                    val startedAt = android.os.SystemClock.elapsedRealtime()
                    val scan = AnycubicGCodeProcessor.scan(gcode)
                    preflightAnycubicScan = scan
                    android.util.Log.i(
                        "SliceUploadPerf",
                        "Kobra preflight scanned ${gcode.length()} bytes in ${android.os.SystemClock.elapsedRealtime() - startedAt} ms",
                    )
                    SlicePreparationTools.Preflight(
                        SlicePreparationTools.ToolUsage(
                            if (scan.usedTools.isEmpty()) intArrayOf(0) else scan.usedTools,
                            if (scan.firstToolAppearance.isEmpty()) intArrayOf(0) else scan.firstToolAppearance,
                        ),
                        SlicePreparationTools.PressureAdvanceCommands(
                            scan.filamentPressureAdvance,
                            scan.customPressureAdvance,
                        ),
                        scan.materials.toList(),
                    )
                } else SlicePreparationTools.readPreflight(gcode)
            } catch (error: Exception) {
                bed.dismissPrinterUploadProgress(progress)
                SliceUploadController.showPreparationFailure(bed, SliceUploadController.describeFailure(error, gcode))
                return@execute
            }
            if (qidiPreflight) {
                android.util.Log.i(
                    "SliceUploadPerf",
                    "QIDI preflight scanned ${gcode.length()} bytes in ${android.os.SystemClock.elapsedRealtime() - preflightStartedAt} ms",
                )
            }
            val toolUsage = preflight.toolUsage
            val pressureAdvance = preflight.pressureAdvance
            val sourceFilamentTypes = preflight.filamentTypes
            val activeTools = toolUsage.used
            val toolCount = maxOf(1, (activeTools.maxOrNull() ?: 0) + 1)
            ViewUtils.postOnMainThread {
                if (bed.getContext() != null) {
                    bed.dismissPrinterUploadProgress(progress)
                    SlicePrintPreparationDialog.show(
                        bed,
                        printer,
                        print,
                        toolCount,
                        activeTools,
                        toolUsage.firstAppearance,
                        sourceFilamentTypes,
                        pressureAdvance,
                        this::activatePrinterProfile,
                        { updatedPrinter ->
                            refreshMmuAndPrepare(
                                updatedPrinter.get("host_type") ?: "octoprint",
                                updatedPrinter.get("print_host").orEmpty(),
                                updatedPrinter.get("printhost_apikey"),
                                updatedPrinter,
                                print,
                            )
                        },
                    ) { sendType, sendHost, sendApiKey, targetPrinter, shouldPrint ->
                        SliceUploadController.upload(
                            bed,
                            sendType,
                            sendHost,
                            sendApiKey,
                            shouldPrint,
                            targetPrinter,
                            activeTools,
                            preflightAnycubicScan,
                        )
                    }
                } else {
                    bed.dismissPrinterUploadProgress(progress)
                }
            }
        }
    }

    private fun activatePrinterProfile(printer: ConfigObject): Boolean {
        val context = fragment?.getContext()
        if (!SliceBeam.applyProfileSelection(printer = printer.title)) {
            if (context != null) {
                android.widget.Toast.makeText(context, R.string.ConfigSaveFailed, android.widget.Toast.LENGTH_LONG).show()
            }
            return false
        }
        fragment?.refreshProfileStatus()
        return true
    }

}

internal fun navigation(bed: BedFragment): MobileNavigationDelegate? =
    (bed.getContext() as? MainActivity)?.navigationDelegate as? MobileNavigationDelegate

/** The three numbers that matter before printing. */
internal data class SliceSummary(val time: String, val weight: String, val layers: String) {
    companion object {
        fun read(bed: BedFragment): SliceSummary? {
            val renderer = bed.glView?.renderer ?: return null
            val viewer = renderer.viewer ?: return null
            val result = renderer.gcodeResult ?: return null
            val count = result.previewLayerCount.takeIf { it > 0 } ?: return null
            val grams = (0 until GCodeViewer.EXTRUSION_ROLES_COUNT).sumOf { result.getUsedFilamentG(it) }
            return SliceSummary(duration(viewer.getEstimatedTime()), weight(grams), count.toString())
        }

        fun duration(seconds: Float): String {
            val minutes = if (seconds.isFinite() && seconds > 0f) kotlin.math.ceil(seconds / 60.0).toInt() else 0
            return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
        }

        fun weight(grams: Double): String = if (grams >= 10) "${Math.round(grams)} g"
            else String.format(java.util.Locale.getDefault(), "%.1f g", grams)
    }
}
