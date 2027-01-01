package ru.ytkab0bp.slicebeam.components.bed_menu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.eventbus.EventHandler
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.components.AcePhysicalSlotsBar
import ru.ytkab0bp.slicebeam.components.PreSliceFilamentDialog
import ru.ytkab0bp.slicebeam.config.FilamentSlotInfo
import ru.ytkab0bp.slicebeam.config.FilamentSlots
import ru.ytkab0bp.slicebeam.events.ObjectsListChangedEvent
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.events.SelectedObjectChangedEvent
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationDelegate
import ru.ytkab0bp.slicebeam.printer.FilamentPrinterSync
import ru.ytkab0bp.slicebeam.ui.LocalBeamLayoutFontScale
import ru.ytkab0bp.slicebeam.ui.workspace.StepPanel
import ru.ytkab0bp.slicebeam.ui.workspace.StepSideButton
import ru.ytkab0bp.slicebeam.ui.workspace.StepTitle
import ru.ytkab0bp.slicebeam.ui.workspace.stepCard
import ru.ytkab0bp.slicebeam.utils.MmuFilamentSync
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.tr

/** Slot-count rules of the palette. */
internal object FilamentPalettePolicy {
    fun canAddSlot(slotCount: Int): Boolean = slotCount in 0 until Prefs.MAX_FILAMENT_COLORS
}

/** Step 2: the filament slots. A tap prints the model with that slot, the pencil opens its values. */
class FilamentStepMenu : ListBedMenu() {
    private var modelRevision by mutableIntStateOf(0)
    private var syncing by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)

    @Composable
    override fun WorkspaceContent(portrait: Boolean) {
        val bed = fragment ?: return
        val revision = FilamentSlots.revision
        val slots = remember(revision, modelRevision) { FilamentSlots.infos() }
        val printerTitle = SliceBeam.CONFIG?.presets?.get("printer").orEmpty()
        val printer = SliceBeam.CONFIG?.findPrinter(printerTitle)
        val usesGates = printer?.let(PreSliceFilamentDialog::supportsPhysicalSlots) == true
        val gates = remember(revision, modelRevision, printerTitle) { MmuFilamentSync.physicalGates(printerTitle) }
        val used = bed.usedSlots
        LaunchedEffect(bed, modelRevision) { bed.refreshUsedSlots() }
        StepPanel {
            StepTitle(tr("Filament wählen")) {
                if (!printer?.get("print_host").isNullOrBlank()) StepSideButton(
                    if (syncing) tr("Lese …") else tr("Vom Drucker"), enabled = !syncing, icon = R.drawable.step_sync,
                ) { synchronize() }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 17.sp) }
            if (gates.isNotEmpty()) AcePhysicalSlotsBar(gates)
            val columns = if (!portrait || LocalBeamLayoutFontScale.current >= 1.3f) 1 else 2
            slots.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { info -> SlotCard(info, info.index in used, Modifier.weight(1f), { edit(info.index) }) { pick(bed, info, used, usesGates) } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (bed.hasModel) StepSideButton(tr("Farben und Objekte einzeln zuordnen"), Modifier.fillMaxWidth(), icon = R.drawable.step_color) {
                bed.showModelColorSlots()
            }
            if (FilamentPalettePolicy.canAddSlot(slots.size)) StepSideButton(tr("Weiteren Slot anlegen"), Modifier.fillMaxWidth(), icon = R.drawable.step_plus) {
                FilamentSlots.add()?.let { bed.onFilamentPaletteChanged(); edit(it) }
            }
        }
    }

    private fun pick(bed: BedFragment, info: FilamentSlotInfo, used: Set<Int>, usesGates: Boolean) {
        when {
            !bed.hasModel -> message = tr("Lade zuerst ein Modell.")
            info.empty -> edit(info.index)
            // Several colors, or an ACE unit with its own slots: one tap must not overwrite the assignment.
            used.size > 1 || usesGates -> bed.showModelColorSlots()
            else -> bed.assignSlot(info.index) {
                SliceFilaments.remember(info)
                message = null
                modelRevision++
            }
        }
    }

    private fun edit(index: Int) {
        ((fragment?.getContext() as? MainActivity)?.navigationDelegate as? MobileNavigationDelegate)?.editFilamentSlot(index)
    }

    private fun synchronize() {
        val context = fragment?.getContext() ?: return
        syncing = true
        message = null
        FilamentPrinterSync.start { updated, error ->
            syncing = false
            message = error ?: context.getString(R.string.MmuSyncSuccess, updated)
            if (error == null) fragment?.onFilamentPaletteChanged()
            modelRevision++
        }
    }

    @EventHandler(runOnMainThread = true)
    fun onObjectsChanged(event: ObjectsListChangedEvent) { modelRevision++ }

    @EventHandler(runOnMainThread = true)
    fun onSelectionChanged(event: SelectedObjectChangedEvent) { modelRevision++ }
}

@Composable
internal fun SlotCard(info: FilamentSlotInfo, selected: Boolean, modifier: Modifier, onEdit: () -> Unit, onPick: () -> Unit) {
    Row(
        modifier.heightIn(min = 76.dp).stepCard(selected, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.RadioButton, onClick = onPick).semantics { this.selected = selected }
            .testTag("filament-slot-${info.index}").padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilamentSpool(info.color, 38)
        Column(Modifier.weight(1f)) {
            Text("T${info.index}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 14.sp)
            Text(if (info.empty) tr("leer") else info.title, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!info.empty) Text("${info.nozzle}°/${info.bed}°", color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1)
        }
        Box(
            Modifier.size(width = 40.dp, height = 48.dp).clickable(role = Role.Button, onClick = onEdit).testTag("filament-slot-edit-${info.index}"),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.step_edit), tr("Werte von T{0} bearbeiten", info.index), Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** A spool seen from the side, wound with the color of the slot. */
@Composable
internal fun FilamentSpool(color: Int, size: Int) {
    val rim = MaterialTheme.colorScheme.outline
    val hub = MaterialTheme.colorScheme.surface
    Canvas(Modifier.size(size.dp)) {
        val r = this.size.minDimension / 2
        drawCircle(Color(color or 0xFF000000.toInt()), r * 0.9f)
        drawCircle(rim, r * 0.96f, style = Stroke(r * 0.07f))
        drawCircle(hub, r * 0.42f)
        drawCircle(rim, r * 0.42f, style = Stroke(r * 0.07f))
        drawCircle(rim, r * 0.14f)
    }
}
