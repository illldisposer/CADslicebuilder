package ru.ytkab0bp.slicebeam.components.bed_menu

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.config.SlotFilamentProfiles
import ru.ytkab0bp.slicebeam.config.TemporaryProjectSettings
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import java.math.BigDecimal

/** Quick slicing with larger, scrollable fields and validated profile values. */
object QuickSliceDialog {
    @JvmStatic
    fun show(fragment: BedFragment, anchor: android.view.View) {
        val context = anchor.context
        val config = SliceBeam.requireConfig()
        val presets = config.presets ?: return
        val printerNames = config.printerConfigs.map { it.title.orEmpty() }
        val projectFilaments = TemporaryProjectSettings.slots()
        val filamentNames = if (projectFilaments != null) emptyList()
            else config.filamentConfigs.map { it.title.orEmpty() }
        val projectFilamentSummary = projectFilaments?.mapIndexed { index, slot ->
            "${index + 1}: ${slot.type.orEmpty()} #${"%06X".format(slot.color and 0xFFFFFF)}"
        }?.joinToString(" · ")
        val modelSlot = if (projectFilaments != null) null
            else fragment.glView?.renderer?.model?.usedTools?.singleOrNull()
        val modelFilament = modelSlot?.let { SlotFilamentProfiles.profileForSlot(config, it, presets["filament"])?.title }
            ?: presets["filament"]
        val qualityOptions = context.resources.getStringArray(R.array.QuickSliceQualities).toList()
        val currentPrint = SliceBeam.buildCurrentConfigObject()
        val originalLayerHeight = currentPrint?.get("layer_height") ?: "0.20"
        val options = QuickSliceDialogOptions(
            printerNames = printerNames,
            filamentNames = filamentNames,
            projectFilamentSummary = projectFilamentSummary,
            qualityOptions = qualityOptions,
            selectedPrinter = printerNames.indexOf(presets["printer"]).coerceAtLeast(0),
            selectedFilament = filamentNames.indexOf(modelFilament).coerceAtLeast(0),
            selectedQuality = QuickSliceProfileValues.qualityIndexFor(originalLayerHeight)
                .coerceAtMost((qualityOptions.size - 1).coerceAtLeast(0)),
            layerHeight = originalLayerHeight,
            infill = currentPrint?.get("fill_density")?.replace("%", "") ?: "15",
            supports = currentPrint?.get("support_material") == "1",
            // Brim is only on when the type is not "no_brim" AND the width is positive; otherwise
            // a profile set to "Kein Brim" with a leftover width was switched back to outer_only.
            brim = currentPrint?.get("brim_type") != "no_brim" &&
                (currentPrint?.get("brim_width")?.toDoubleOrNull() ?: 0.0) > 0.0,
            brimWidth = currentPrint?.get("brim_width")?.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0.0 }
                ?: QuickSliceProfileValues.DEFAULT_BRIM_WIDTH,
        )
        fragment.showWorkspaceComposeDialog { dismiss ->
            QuickSliceDialogContent(
                options = options,
                onDismiss = dismiss,
                onStart = onStart@{ selectedPrinter, selectedFilament, settings ->
                    val selectedPrinterName = printerNames.getOrNull(selectedPrinter)
                    val selectedFilamentName = filamentNames.getOrNull(selectedFilament)
                    val temporary = TemporaryProjectSettings.active
                    val printer = selectedPrinterName.takeIf { !temporary || it != presets["printer"] }
                    val filament = selectedFilamentName.takeIf { !temporary || it != presets["filament"] }
                    if (modelSlot != null) SlotFilamentProfiles.select(modelSlot)
                    if ((printer != null || filament != null) && !SliceBeam.applyProfileSelection(printer, filament)) {
                        Toast.makeText(context, R.string.ConfigSaveFailed, Toast.LENGTH_LONG).show()
                        return@onStart
                    }
                    when (QuickSliceProfileTransaction.apply(
                        config,
                        QuickSliceProfileTransaction.Values(
                            layerHeight = settings.layerHeight,
                            infillPercent = settings.infillPercent,
                            supports = settings.supports,
                            brim = settings.brim,
                            brimWidth = settings.brimWidth,
                        ),
                        SliceBeam::saveConfig,
                    )) {
                        QuickSliceProfileTransaction.Result.SAVED -> Unit
                        QuickSliceProfileTransaction.Result.PRINT_PROFILE_MISSING -> {
                            Toast.makeText(context, R.string.QuickSliceProfileMissing, Toast.LENGTH_LONG).show()
                            return@onStart
                        }
                        QuickSliceProfileTransaction.Result.SAVE_FAILED -> {
                            fragment.refreshProfileStatus()
                            Toast.makeText(context, R.string.ConfigSaveFailed, Toast.LENGTH_LONG).show()
                            return@onStart
                        }
                    }
                    fragment.refreshProfileStatus()
                    dismiss()
                    fragment.startSlicing()
                }
            )
        }
    }
}

internal data class QuickSliceDialogOptions(
    val printerNames: List<String>,
    val filamentNames: List<String>,
    val projectFilamentSummary: String?,
    val qualityOptions: List<String>,
    val selectedPrinter: Int,
    val selectedFilament: Int,
    val selectedQuality: Int,
    val layerHeight: String,
    val infill: String,
    val supports: Boolean,
    val brim: Boolean,
    val brimWidth: String = QuickSliceProfileValues.DEFAULT_BRIM_WIDTH,
)

@Composable
internal fun QuickSliceDialogContent(
    options: QuickSliceDialogOptions,
    onDismiss: () -> Unit,
    onStart: (selectedPrinter: Int, selectedFilament: Int, settings: QuickSliceProfileSettings) -> Unit,
) {
    var selectedPrinter by remember(options) { mutableIntStateOf(options.selectedPrinter) }
    var selectedFilament by remember(options) { mutableIntStateOf(options.selectedFilament) }
    var selectedQuality by remember(options) { mutableIntStateOf(options.selectedQuality) }
    var layerHeight by remember(options) { mutableStateOf(options.layerHeight) }
    var infill by remember(options) { mutableStateOf(options.infill) }
    var supports by remember(options) { mutableStateOf(options.supports) }
    var brim by remember(options) { mutableStateOf(options.brim) }
    var brimWidth by remember(options) { mutableStateOf(options.brimWidth) }
    var invalidLayerHeight by remember(options) { mutableStateOf(false) }
    var invalidInfill by remember(options) { mutableStateOf(false) }
    var invalidBrimWidth by remember(options) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ManualSliceTitle)) },
        text = {
            QuickSliceContent(
                printerNames = options.printerNames,
                filamentNames = options.filamentNames,
                projectFilamentSummary = options.projectFilamentSummary,
                qualityOptions = options.qualityOptions,
                selectedPrinter = selectedPrinter,
                selectedFilament = selectedFilament,
                selectedQuality = selectedQuality,
                onPrinterSelected = { selectedPrinter = it },
                onFilamentSelected = { selectedFilament = it },
                onQualitySelected = {
                    // The field always shows the height that is sliced, so a preset fills it in visibly.
                    selectedQuality = it
                    layerHeight = QuickSliceProfileValues.layerHeightFor(it)
                    invalidLayerHeight = false
                },
                layerHeight = layerHeight,
                onLayerHeightChanged = { layerHeight = it; invalidLayerHeight = false },
                infill = infill,
                onInfillChanged = { infill = it; invalidInfill = false },
                supports = supports,
                onSupportsChanged = { supports = it },
                brim = brim,
                onBrimChanged = { brim = it; invalidBrimWidth = false },
                brimWidth = brimWidth,
                onBrimWidthChanged = { brimWidth = it; invalidBrimWidth = false },
                invalidLayerHeight = invalidLayerHeight,
                invalidInfill = invalidInfill,
                invalidBrimWidth = invalidBrimWidth,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val result = QuickSliceProfileValues.resolve(
                        qualityIndex = selectedQuality,
                        enteredLayerHeight = layerHeight,
                        enteredInfill = infill,
                        supports = supports,
                        brim = brim,
                        enteredBrimWidth = brimWidth,
                    )
                    invalidLayerHeight = result.invalidLayerHeight
                    invalidInfill = result.invalidInfill
                    invalidBrimWidth = result.invalidBrimWidth
                    result.settings?.let { onStart(selectedPrinter, selectedFilament, it) }
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.QuickSliceStart)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun QuickSliceContent(
    printerNames: List<String>,
    filamentNames: List<String>,
    projectFilamentSummary: String?,
    qualityOptions: List<String>,
    selectedPrinter: Int,
    selectedFilament: Int,
    selectedQuality: Int,
    onPrinterSelected: (Int) -> Unit,
    onFilamentSelected: (Int) -> Unit,
    onQualitySelected: (Int) -> Unit,
    layerHeight: String,
    onLayerHeightChanged: (String) -> Unit,
    infill: String,
    onInfillChanged: (String) -> Unit,
    supports: Boolean,
    onSupportsChanged: (Boolean) -> Unit,
    brim: Boolean,
    onBrimChanged: (Boolean) -> Unit,
    brimWidth: String,
    onBrimWidthChanged: (String) -> Unit,
    invalidLayerHeight: Boolean,
    invalidInfill: Boolean,
    invalidBrimWidth: Boolean,
) {
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.76f
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(if (projectFilamentSummary == null) R.string.QuickSliceHelp
            else R.string.QuickSliceProjectHelp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        if (printerNames.isNotEmpty()) SliceChoiceField(
            stringResource(R.string.QuickSlicePrinter), selectedPrinter, printerNames, onPrinterSelected,
        )
        if (filamentNames.isNotEmpty()) SliceChoiceField(
            stringResource(R.string.QuickSliceFilament), selectedFilament, filamentNames, onFilamentSelected,
        )
        if (projectFilamentSummary != null) Text(
            stringResource(R.string.QuickSliceProjectFilaments, projectFilamentSummary),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
        )
        SliceChoiceField(stringResource(R.string.QuickSliceQuality), selectedQuality, qualityOptions, onQualitySelected)
        OutlinedTextField(
            value = layerHeight,
            onValueChange = onLayerHeightChanged,
            modifier = Modifier.fillMaxWidth().testTag("quick-slice-layer-height"),
            label = { Text(stringResource(R.string.QuickSliceLayerHeight)) },
            supportingText = if (invalidLayerHeight) ({ Text(stringResource(R.string.QuickSliceInvalidLayerHeight)) }) else null,
            isError = invalidLayerHeight,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        OutlinedTextField(
            value = infill,
            onValueChange = onInfillChanged,
            modifier = Modifier.fillMaxWidth().testTag("quick-slice-infill"),
            label = { Text(stringResource(R.string.QuickSliceInfill)) },
            supportingText = if (invalidInfill) ({ Text(stringResource(R.string.QuickSliceInvalidInfill)) }) else null,
            isError = invalidInfill,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        QuickSliceToggle(stringResource(R.string.QuickSliceSupport), supports, onSupportsChanged)
        QuickSliceToggle(stringResource(R.string.QuickSliceBrim), brim, onBrimChanged)
        if (brim) OutlinedTextField(
            value = brimWidth,
            onValueChange = onBrimWidthChanged,
            modifier = Modifier.fillMaxWidth().testTag("quick-slice-brim-width"),
            label = { Text(stringResource(R.string.QuickSliceBrimWidth)) },
            supportingText = if (invalidBrimWidth) ({ Text(stringResource(R.string.QuickSliceInvalidBrimWidth)) }) else null,
            isError = invalidBrimWidth,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    }
}

@Composable
private fun QuickSliceToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
    }
}

internal data class QuickSliceProfileSettings(
    val layerHeight: String,
    val infillPercent: String,
    val supports: Boolean,
    val brim: Boolean,
    val brimWidth: String = QuickSliceProfileValues.DEFAULT_BRIM_WIDTH,
)

internal data class QuickSliceProfileResolution(
    val settings: QuickSliceProfileSettings?,
    val invalidLayerHeight: Boolean,
    val invalidInfill: Boolean,
    val invalidBrimWidth: Boolean,
)

/** Pure validation keeps quick-slice UI values safe before they are written into Orca profiles. */
internal object QuickSliceProfileValues {
    const val DEFAULT_BRIM_WIDTH = "5"

    fun layerHeightFor(qualityIndex: Int): String = when (qualityIndex) {
        0 -> "0.28"
        2 -> "0.12"
        else -> "0.20"
    }

    fun qualityIndexFor(layerHeight: String): Int {
        val height = layerHeight.trim().replace(',', '.').toBigDecimalOrNull() ?: return 1
        return (0..2).firstOrNull { layerHeightFor(it).toBigDecimal().compareTo(height) == 0 } ?: 1
    }

    fun resolve(
        qualityIndex: Int,
        enteredLayerHeight: String,
        enteredInfill: String,
        supports: Boolean,
        brim: Boolean,
        enteredBrimWidth: String = DEFAULT_BRIM_WIDTH,
    ): QuickSliceProfileResolution {
        val enteredLayer = enteredLayerHeight.trim().replace(',', '.')
        val layer = if (enteredLayer.isEmpty()) layerHeightFor(qualityIndex)
            else enteredLayer.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }?.canonical()
        val rawInfill = enteredInfill.trim().replace(',', '.').ifEmpty { "15" }
        val infillNumber = rawInfill.toBigDecimalOrNull()
        val infill = infillNumber?.takeIf { it >= BigDecimal.ZERO && it <= BigDecimal("100") }?.canonical()
        val invalidLayer = layer == null
        val invalidInfill = infill == null
        // The width only counts while the brim is on, so a hidden field can never block slicing.
        val brimWidth = if (!brim) DEFAULT_BRIM_WIDTH else enteredBrimWidth.trim().replace(',', '.')
            .ifEmpty { DEFAULT_BRIM_WIDTH }.toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it <= BigDecimal("100") }?.canonical()
        val invalidBrimWidth = brimWidth == null
        val settings = if (invalidLayer || invalidInfill || invalidBrimWidth) null else QuickSliceProfileSettings(
            layerHeight = layer!!,
            infillPercent = infill!!,
            supports = supports,
            brim = brim,
            brimWidth = brimWidth!!,
        )
        return QuickSliceProfileResolution(settings, invalidLayer, invalidInfill, invalidBrimWidth)
    }

    private fun BigDecimal.canonical(): String = stripTrailingZeros().toPlainString()
}
