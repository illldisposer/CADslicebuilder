package ru.ytkab0bp.slicebeam.components.bed_menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationPolicy
import ru.ytkab0bp.slicebeam.printer.Cc2Monitor
import ru.ytkab0bp.slicebeam.ui.navigation.WorkspaceDestination
import ru.ytkab0bp.slicebeam.ui.workspace.StepMainButton
import ru.ytkab0bp.slicebeam.ui.workspace.StepPanel
import ru.ytkab0bp.slicebeam.ui.workspace.StepRow
import ru.ytkab0bp.slicebeam.ui.workspace.StepSideButton
import ru.ytkab0bp.slicebeam.ui.workspace.StepTitle
import ru.ytkab0bp.slicebeam.utils.tr

/** Step 5: sends the sliced file and watches the printer. */
class PrintStepMenu : ListBedMenu() {
    private var revision by mutableIntStateOf(0)

    fun refresh() { revision++ }

    @Composable
    override fun WorkspaceContent(portrait: Boolean) {
        val bed = fragment ?: return
        val sliced = remember(revision, bed) { bed.hasSliceResult() }
        val target = remember(revision, SliceBeam.CONFIG_UID) { SliceMenuItems.sendTarget() }
        StepPanel {
            StepTitle(if (sliced) tr("Alles bereit?") else tr("Noch nicht geslict"))
            when {
                !sliced -> StepMainButton(tr("Zum Slicen")) { bed.openStep(WorkspaceDestination.SLICE) }
                target != null -> {
                    StepMainButton(tr("Senden und drucken"), tag = "step-print") { bed.sendToPrinter(true) }
                    StepSideButton(tr("Nur senden"), Modifier.fillMaxWidth()) { bed.sendToPrinter(false) }
                }
                else -> Text(tr("Für diesen Drucker ist keine Adresse eingetragen. Du kannst die Druckdatei speichern oder die Adresse unter „Drucker“ nachtragen."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 19.sp)
            }
            if (sliced) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StepSideButton(tr("Als Datei"), Modifier.weight(1f), icon = R.drawable.step_save) { SliceMenuItems.export(bed) }
                StepSideButton(tr("Teilen"), Modifier.weight(1f), icon = R.drawable.step_share) { SliceMenuItems.share(bed) }
            }
            when {
                Cc2Monitor.configured -> {
                    StepRow(tr("Druckerfenster"), when (val link = Cc2Monitor.link) {
                        Cc2Monitor.Link.Online -> tr("Verbunden. Fortschritt, Kamera, Temperaturen")
                        Cc2Monitor.Link.Connecting -> tr("Verbinde …")
                        is Cc2Monitor.Link.Offline -> bed.getContext()?.getString(link.message).orEmpty()
                    }, R.drawable.step_print) { Cc2Monitor.openWindow() }
                    StepRow(tr("Webseite des Druckers"), "", R.drawable.step_web) { bed.openPrinterPage() }
                }
                target != null -> StepRow(tr("Webseite des Druckers"), "", R.drawable.step_web) { bed.openPrinterPage() }
                else -> StepRow(tr("Drucker einrichten"), SliceBeam.CONFIG?.presets?.get("printer").orEmpty(), R.drawable.step_print) {
                    navigation(bed)?.switchToSlot(MobileNavigationPolicy.PRINTER_SLOT)
                }
            }
        }
    }
}
