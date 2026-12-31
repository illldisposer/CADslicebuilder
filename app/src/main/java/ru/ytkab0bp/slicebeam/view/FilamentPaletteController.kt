package ru.ytkab0bp.slicebeam.view

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.ColorUtils
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.ui.OrkanUiTokens
import ru.ytkab0bp.slicebeam.components.AcePhysicalSlotsBar
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.utils.MmuFilamentSync
import ru.ytkab0bp.slicebeam.config.FilamentSlots
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.tr

/** Slot-count rules shared by the Compose palette and its regression tests. */
internal object FilamentPalettePolicy {
    enum class WorkspacePresentation { BOTTOM_SHEET, SIDE_PANEL }

    fun workspacePresentation(screenWidthDp: Int): WorkspacePresentation =
        if (screenWidthDp >= 600) WorkspacePresentation.SIDE_PANEL else WorkspacePresentation.BOTTOM_SHEET

    fun canAddSlot(slotCount: Int): Boolean = slotCount in 0 until Prefs.MAX_FILAMENT_COLORS

    fun canDeleteSlot(slotCount: Int): Boolean = slotCount > 1

    fun canDeleteAt(index: Int, slotCount: Int): Boolean =
        canDeleteSlot(slotCount) && index in 0 until slotCount
}

/** The list of filament slots; editing one opens the filament screen with all its values. */
class FilamentPaletteController(
    private val onEditSlot: (Int) -> Unit,
    private val onPaletteChanged: () -> Unit = {},
) {
    private var paletteRevision by mutableIntStateOf(0)

    fun reload() {
        paletteRevision++
    }

    /** Full, on-demand palette used by the workspace entry point. */
    @Composable
    fun WorkspaceSheetContent(
        hasModel: Boolean,
        sidePanel: Boolean,
        onAssignModel: () -> Unit,
        onDismiss: () -> Unit,
        onSyncFilaments: ((MmuFilamentSync.Callback) -> Unit)?,
    ) {
        val context = LocalContext.current
        val screenHeight = LocalConfiguration.current.screenHeightDp.dp
        val snapshots = remember(paletteRevision, FilamentSlots.revision) { FilamentSlots.infos() }
        val materialCount = snapshots.count { !it.empty }
        val printerTitle = SliceBeam.CONFIG?.presets?.get("printer").orEmpty()
        val printer = SliceBeam.CONFIG?.findPrinter(printerTitle)
        var isSyncing by remember(printerTitle) { mutableStateOf(false) }
        var syncMessage by remember(printerTitle) { mutableStateOf<String?>(null) }
        val canSync = onSyncFilaments != null && !printer?.get("print_host").isNullOrBlank()
        val selectedGates = remember(paletteRevision, printerTitle) {
            if (Prefs.isMmuSyncedPrinter(printerTitle))
                MmuFilamentSync.getSelectedGates(printerTitle, snapshots.size) else null
        }
        val physicalGates = remember(paletteRevision, printerTitle) { MmuFilamentSync.physicalGates(printerTitle) }

        val panelShape = if (sidePanel) RoundedCornerShape(
            topStart = OrkanUiTokens.sheetTopCornerRadius,
            bottomStart = OrkanUiTokens.sheetTopCornerRadius,
        ) else RoundedCornerShape(
            topStart = OrkanUiTokens.sheetTopCornerRadius,
            topEnd = OrkanUiTokens.sheetTopCornerRadius,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (sidePanel) Modifier.fillMaxHeight() else
                    Modifier.heightIn(max = screenHeight * OrkanUiTokens.sheetMaxHeightFraction))
                .clip(panelShape)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = OrkanUiTokens.panelPadding, vertical = OrkanUiTokens.regularGap + OrkanUiTokens.compactGap),
            verticalArrangement = Arrangement.spacedBy(OrkanUiTokens.regularGap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.WorkspaceFilamentPaletteTitle),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.WorkspaceFilamentPaletteCount, materialCount),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = OrkanUiTokens.touchTarget),
                ) { Text(stringResource(android.R.string.cancel)) }
            }
            if (canSync) {
                OutlinedButton(
                    onClick = {
                        if (isSyncing) return@OutlinedButton
                        isSyncing = true
                        syncMessage = null
                        onSyncFilaments?.invoke(MmuFilamentSync.Callback { updated, error ->
                            isSyncing = false
                            if (error == null) {
                                changed()
                                syncMessage = context.getString(R.string.MmuSyncSuccess, updated)
                            } else {
                                syncMessage = error
                            }
                        })
                    },
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = OrkanUiTokens.touchTarget)
                        .semantics { contentDescription = context.getString(R.string.MmuSyncDescription) },
                ) {
                    if (isSyncing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else androidx.compose.material3.Icon(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.print_filament_sync_24),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        stringResource(if (isSyncing) R.string.MmuSyncWorkingShort else R.string.MmuSyncButton),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                syncMessage?.let { message ->
                    Text(
                        message,
                        color = if (isSyncing) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (physicalGates.isNotEmpty()) {
                AcePhysicalSlotsBar(physicalGates)
            }
            LazyColumn(
                modifier = if (sidePanel) Modifier.weight(1f) else
                    Modifier.weight(1f, fill = false).heightIn(max = screenHeight * 0.58f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(snapshots) { index, slot ->
                    val material = if (slot.empty) context.getString(R.string.AcePhysicalSlotEmpty) else slot.title
                    val description = context.getString(R.string.FilamentPaletteSlotDescription, index, material)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = OrkanUiTokens.filamentRowHeight)
                            .clip(RoundedCornerShape(OrkanUiTokens.cornerRadius))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .semantics(mergeDescendants = true) {
                                role = Role.Button
                                contentDescription = description
                            }
                            .clickable(role = Role.Button) { onEditSlot(index) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(OrkanUiTokens.compactCornerRadius))
                                .background(Color(slot.color))
                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                    RoundedCornerShape(OrkanUiTokens.compactCornerRadius)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(stringResource(R.string.FilamentToolLabel, index),
                                color = if (ColorUtils.calculateLuminance(slot.color) > 0.5) Color.Black else Color.White,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(material, color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            if (!slot.empty) Text(tr("Düse {0} °C · Bett {1} °C", slot.nozzle, slot.bed),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall)
                            selectedGates?.getOrNull(index)?.let { gate ->
                                Text(stringResource(R.string.AcePaletteAssignment, gate + 1),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(stringResource(R.string.WorkspaceFilamentPaletteEdit),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (FilamentPalettePolicy.canAddSlot(snapshots.size)) {
                    item(key = "add-filament") {
                        TextButton(
                            onClick = { FilamentSlots.add()?.let { changed(); onEditSlot(it) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = OrkanUiTokens.touchTarget),
                        ) { Text(stringResource(R.string.FilamentPaletteAdd)) }
                    }
                }
            }
            if (hasModel) {
                androidx.compose.material3.Button(
                    onClick = onAssignModel,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.WorkspaceFilamentAssignModel)) }
            }
        }
    }

    private fun changed() {
        reload()
        onPaletteChanged()
    }
}
