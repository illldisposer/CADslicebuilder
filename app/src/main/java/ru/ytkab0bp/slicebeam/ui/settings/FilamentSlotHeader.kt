package ru.ytkab0bp.slicebeam.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.components.ColorChooserDialog
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.FilamentCatalog
import ru.ytkab0bp.slicebeam.config.FilamentSlots
import ru.ytkab0bp.slicebeam.config.SlotFilamentProfiles
import ru.ytkab0bp.slicebeam.config.TemporaryProjectSettings
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.tr

@Composable
fun FilamentColorDot(color: Int, size: Int = 16) {
    Box(Modifier.size(size.dp).background(Color(color), CircleShape)
        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

/** Which slot the filament screen edits, with its color and "remove". The profile follows below. */
@Composable
internal fun FilamentSlotHeader(onSelect: (Int) -> Unit, onRemoved: () -> Unit, onBrandFilament: (FilamentCatalog.Entry) -> Unit) {
    val revision = FilamentSlots.revision
    val slots = remember(revision) { Prefs.getFilamentSlots() }
    val imported = TemporaryProjectSettings.importsFilamentSettings
    val selected = remember(revision) {
        (if (imported) TemporaryProjectSettings.uiState.value.selectedFilament else SlotFilamentProfiles.selectedSlot)
            .coerceIn(0, slots.lastIndex.coerceAtLeast(0))
    }
    var choosingColor by remember { mutableStateOf(false) }
    var choosingBrand by remember { mutableStateOf(false) }
    val brand = remember(revision) { SliceBeam.CONFIG?.let { FilamentCatalog.brandOf(it.findFilament(SlotFilamentProfiles.currentTitle(it))) } }
    val slot = slots.getOrNull(selected) ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            slots.forEachIndexed { index, item ->
                FilterChip(
                    selected = selected == index,
                    onClick = { onSelect(index) },
                    leadingIcon = { FilamentColorDot(item.color) },
                    label = { Text("T$index ${item.type.orEmpty()}", maxLines = 1) },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { choosingColor = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                FilamentColorDot(slot.color, 24)
                Text(stringResource(R.string.FilamentSlotColor), Modifier.padding(start = 8.dp))
            }
            Box(Modifier.weight(1f))
            if (slots.size > 1) TextButton(
                onClick = { if (FilamentSlots.remove(selected)) onRemoved() },
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.RemoveFilament)) }
        }
        if (!imported && brand != null) OutlinedButton(
            onClick = { choosingBrand = true },
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 48.dp),
        ) { Text(tr("Hersteller: {0}", brand), Modifier.weight(1f)); Text(tr("Ändern")) }
    }
    if (choosingBrand) FilamentBrandDialog(onDismiss = { choosingBrand = false }) {
        choosingBrand = false
        onBrandFilament(it)
    }
    if (choosingColor) ColorChooserDialog(
        initialColor = slot.color,
        onDismiss = { choosingColor = false },
        onColorChosen = { FilamentSlots.recolor(selected, it) },
    )
}
