package ru.ytkab0bp.slicebeam.components.bed_menu

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.components.PreSliceFilamentDialog
import ru.ytkab0bp.slicebeam.config.FilamentSliceDefaults
import ru.ytkab0bp.slicebeam.config.FilamentSlotInfo
import ru.ytkab0bp.slicebeam.config.FilamentSlots
import ru.ytkab0bp.slicebeam.config.SliceValues
import ru.ytkab0bp.slicebeam.config.TemporaryProjectSettings
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.ui.settings.FilamentColorDot
import ru.ytkab0bp.slicebeam.utils.tr
import java.math.BigDecimal

/** Asks for filament, quality, infill, supports and brim right before slicing. */
object QuickSliceDialog {
    @JvmStatic
    fun show(fragment: BedFragment, anchor: android.view.View) {
        val context = anchor.context
        val config = SliceBeam.requireConfig()
        val presets = config.presets ?: return
        val model = fragment.glView?.renderer?.model ?: return
        val printerNames = config.printerConfigs.map { it.title.orEmpty() }
        val infos = FilamentSlots.infos()
        val tools = model.usedTools.distinct().sorted()
        // A model with several colors keeps them; its slots are assigned in the next step.
        val multiColor = tools.size > 1
        val filaments = infos.filter { if (multiColor) it.index in tools else !it.empty }
        val options = QuickSliceDialogOptions(
            printerNames = printerNames,
            filaments = filaments,
            multiColor = multiColor,
            qualityOptions = context.resources.getStringArray(R.array.QuickSliceQualities).toList(),
            selectedPrinter = printerNames.indexOf(presets["printer"]).coerceAtLeast(0),
            selectedFilament = filaments.indexOfFirst { it.index == (tools.firstOrNull() ?: 0) }.coerceAtLeast(0),
            printValues = SliceValues.fromPrintProfile(),
            storedValues = FilamentSliceDefaults.all(),
            canRemember = !TemporaryProjectSettings.importsFilamentSettings,
        )
        fragment.showWorkspaceComposeDialog { dismiss ->
            QuickSliceDialogContent(
                options = options,
                onDismiss = dismiss,
                onStart = onStart@{ result ->
                    val printer = printerNames.getOrNull(result.printer)
                    if (printer != presets["printer"] && !SliceBeam.applyProfileSelection(printer = printer)) {
                        Toast.makeText(context, R.string.ConfigSaveFailed, Toast.LENGTH_LONG).show()
                        return@onStart
                    }
                    val filament = filaments.getOrNull(result.filament)
                    if (result.remember && filament != null) FilamentSliceDefaults.set(filament.title, result.values)
                    fragment.refreshProfileStatus()
                    dismiss()
                    // An ACE unit still needs its physical slot, which the next dialog asks for.
                    val usesGates = config.findPrinter(presets["printer"])?.let(PreSliceFilamentDialog::supportsPhysicalSlots) == true
                    if (multiColor || filament == null || usesGates) fragment.startSlicing(result.values)
                    else fragment.startSlicingWithSlot(filament.index, result.values)
                },
            )
        }
    }
}

internal data class QuickSliceDialogOptions(
    val printerNames: List<String>,
    val filaments: List<FilamentSlotInfo>,
    val multiColor: Boolean,
    val qualityOptions: List<String>,
    val selectedPrinter: Int,
    val selectedFilament: Int,
    val printValues: SliceValues,
    val storedValues: Map<String, SliceValues> = emptyMap(),
    val canRemember: Boolean = true,
)

internal data class QuickSliceResult(val printer: Int, val filament: Int, val values: SliceValues, val remember: Boolean)

/** Entered values with their error marks, shared by "Manuell slicen" and the filament screen. */
internal class SliceValuesState(initial: SliceValues) {
    var quality by mutableIntStateOf(0)
    var layerHeight by mutableStateOf("")
    var infill by mutableStateOf("")
    var supports by mutableStateOf(false)
    var brim by mutableStateOf(false)
    var brimWidth by mutableStateOf("")
    var errors by mutableStateOf(QuickSliceProfileResolution(null, false, false, false))

    init { load(initial) }

    fun load(values: SliceValues) {
        quality = QuickSliceProfileValues.qualityIndexFor(values.layerHeight)
        layerHeight = values.layerHeight
        infill = values.infillPercent
        supports = values.supports
        brim = values.brim
        brimWidth = values.brimWidth
        errors = QuickSliceProfileResolution(null, false, false, false)
    }

    /** Null while a field is wrong; the field then shows why. */
    fun resolve(): SliceValues? =
        QuickSliceProfileValues.resolve(quality, layerHeight, infill, supports, brim, brimWidth).also { errors = it }.settings
}

@Composable
internal fun QuickSliceDialogContent(
    options: QuickSliceDialogOptions,
    onDismiss: () -> Unit,
    onStart: (QuickSliceResult) -> Unit,
) {
    fun valuesOf(index: Int) = options.storedValues[options.filaments.getOrNull(index)?.title] ?: options.printValues
    var printer by remember(options) { mutableIntStateOf(options.selectedPrinter) }
    var filament by remember(options) { mutableIntStateOf(options.selectedFilament) }
    var rememberValues by remember(options) { mutableStateOf(options.canRemember) }
    val values = remember(options) { SliceValuesState(valuesOf(options.selectedFilament)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ManualSliceTitle)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.76f)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (options.printerNames.size > 1) SliceChoiceField(
                    stringResource(R.string.QuickSlicePrinter), printer, options.printerNames, { printer = it },
                )
                if (options.filaments.isNotEmpty()) Text(stringResource(R.string.QuickSliceFilament),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                options.filaments.forEachIndexed { index, info ->
                    FilamentChoiceRow(info, selected = !options.multiColor && index == filament,
                        onSelect = if (options.multiColor) null else ({
                            filament = index
                            values.load(valuesOf(index))
                        }))
                }
                if (options.multiColor) Text(tr("Das Modell hat mehrere Farben. Die Slots ordnest du im nächsten Schritt zu."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                SliceValueFields(values, options.qualityOptions)
                if (options.canRemember) options.filaments.getOrNull(filament)?.let { info ->
                    QuickSliceToggle(tr("Für {0} merken (gilt dann auch für „Schnell slicen“)", info.title),
                        rememberValues) { rememberValues = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    values.resolve()?.let {
                        onStart(QuickSliceResult(printer, filament, it, options.canRemember && rememberValues))
                    }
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
private fun FilamentChoiceRow(info: FilamentSlotInfo, selected: Boolean, onSelect: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (onSelect != null) Modifier.clickable(role = Role.RadioButton, onClick = onSelect) else Modifier)
            .heightIn(min = 48.dp).testTag("quick-slice-filament-${info.index}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onSelect != null) RadioButton(selected = selected, onClick = null)
        FilamentColorDot(info.color, 24)
        Column(Modifier.weight(1f)) {
            Text("T${info.index} · ${info.title}", color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
            Text(tr("Düse {0} °C · Bett {1} °C", info.nozzle, info.bed),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SliceNumberField(value: String, label: Int, error: Int?, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        label = { Text(stringResource(label)) },
        supportingText = error?.let { { Text(stringResource(it)) } },
        isError = error != null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun SliceValueFields(state: SliceValuesState, qualityOptions: List<String>) {
    SliceChoiceField(stringResource(R.string.QuickSliceQuality), state.quality, qualityOptions, {
        // The field always shows the height that is sliced, so a preset fills it in visibly.
        state.quality = it
        state.layerHeight = QuickSliceProfileValues.layerHeightFor(it)
        state.errors = state.errors.copy(invalidLayerHeight = false)
    })
    SliceNumberField(state.layerHeight, R.string.QuickSliceLayerHeight,
        R.string.QuickSliceInvalidLayerHeight.takeIf { state.errors.invalidLayerHeight }, "quick-slice-layer-height") {
        state.layerHeight = it; state.errors = state.errors.copy(invalidLayerHeight = false)
    }
    SliceNumberField(state.infill, R.string.QuickSliceInfill,
        R.string.QuickSliceInvalidInfill.takeIf { state.errors.invalidInfill }, "quick-slice-infill") {
        state.infill = it; state.errors = state.errors.copy(invalidInfill = false)
    }
    QuickSliceToggle(stringResource(R.string.QuickSliceSupport), state.supports) { state.supports = it }
    QuickSliceToggle(stringResource(R.string.QuickSliceBrim), state.brim) {
        state.brim = it; state.errors = state.errors.copy(invalidBrimWidth = false)
    }
    if (state.brim) SliceNumberField(state.brimWidth, R.string.QuickSliceBrimWidth,
        R.string.QuickSliceInvalidBrimWidth.takeIf { state.errors.invalidBrimWidth }, "quick-slice-brim-width") {
        state.brimWidth = it; state.errors = state.errors.copy(invalidBrimWidth = false)
    }
}

/** Shown on the filament screen: what "Schnell slicen" does with this filament. */
@Composable
internal fun FilamentSliceDefaultsRow(stored: SliceValues?, modifier: Modifier, onClick: () -> Unit) {
    Surface(modifier.clickable(role = Role.Button, onClick = onClick), shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.QuickSliceTitle), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
                Text(stored?.let(::describeSliceValues) ?: tr("Werte aus dem Reiter „Druck“"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            Text("›", color = MaterialTheme.colorScheme.primary, fontSize = 26.sp)
        }
    }
}

internal fun describeSliceValues(values: SliceValues): String = buildList {
    add("${values.layerHeight} mm")
    add(tr("Füllung {0} %", values.infillPercent))
    add(if (values.supports) tr("mit Stützen") else tr("ohne Stützen"))
    add(if (values.brim) tr("Brim {0} mm", values.brimWidth) else tr("ohne Brim"))
}.joinToString(" · ")

@Composable
internal fun FilamentSliceDefaultsDialog(
    title: String,
    initial: SliceValues,
    canRemove: Boolean,
    onDismiss: () -> Unit,
    onSave: (SliceValues?) -> Unit,
) {
    val values = remember(title) { SliceValuesState(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Schnell slicen mit {0}", title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.7f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SliceValueFields(values, stringArrayResource(R.array.QuickSliceQualities).toList())
                if (canRemove) TextButton(onClick = { onSave(null) }) { Text(tr("Wieder Werte aus dem Reiter „Druck“ nehmen")) }
            }
        },
        confirmButton = {
            TextButton(onClick = { values.resolve()?.let(onSave) }) { Text(stringResource(R.string.SettingsSave)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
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

internal data class QuickSliceProfileResolution(
    val settings: SliceValues?,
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
        val settings = if (invalidLayer || invalidInfill || invalidBrimWidth) null else SliceValues(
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
