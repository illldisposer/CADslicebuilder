package ru.ytkab0bp.slicebeam.config

import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.slic3r.PrintConfigDef
import ru.ytkab0bp.slicebeam.slic3r.Slic3rLocalization

/** A build plate with the bed temperature that the filaments of this job have for it. */
data class BuildPlate(val value: String, val label: String, val bed: String) {
    /** "0" means the filament has no temperature for this plate, so the bed would stay cold. */
    val cold: Boolean get() = bed.split('/').any { (it.toDoubleOrNull() ?: 0.0) <= 0.0 }
}

/** The plate is chosen when sending, because the sliced file already contains its bed temperature. */
object BuildPlates {
    private const val KEY = "curr_bed_type"

    fun current(): String {
        val config = SliceBeam.requireConfig()
        return SliceBeam.buildCurrentConfigObject()[KEY]?.trim()?.takeIf { it.isNotEmpty() }
            ?: BedSurfaceTemperaturePolicy.printerDefaultValue(
                config.findPrinter(config.presets?.get("printer"))?.get("default_bed_type"))
            // The engine falls back to this plate as well.
            ?: "High Temp Plate"
    }

    fun all(toolCount: Int, tools: IntArray): List<BuildPlate> {
        val definition = PrintConfigDef.getInstance().options[KEY] ?: return emptyList()
        val labels = definition.enumLabels.orEmpty()
        val values = SliceBeam.buildCurrentConfigObject(toolCount, tools)
        return definition.enumValues.orEmpty().mapIndexedNotNull { index, value ->
            if (value.equals("Default Plate", ignoreCase = true)) return@mapIndexedNotNull null
            val keys = BedSurfaceTemperaturePolicy.keysFor(value)
            val temperatures = tools.map { FilamentSlots.toolValue(values[keys.firstLayer], it) }.distinct()
            BuildPlate(value, Slic3rLocalization.getString(labels.getOrNull(index) ?: value), temperatures.joinToString("/"))
        }
    }

    /** Stores the plate with the active printer. */
    fun select(value: String): Boolean {
        val config = SliceBeam.requireConfig()
        val printer = config.findPrinter(config.presets?.get("printer")) ?: return false
        val old = printer[KEY]
        printer.put(KEY, value)
        if (!SliceBeam.saveConfig()) {
            if (old == null) printer.values.remove(KEY) else printer.put(KEY, old)
            return false
        }
        if (TemporaryProjectSettings.ownsKey(ConfigObject.PROFILE_LIST_PRINTER, KEY))
            TemporaryProjectSettings.setValue(ConfigObject.PROFILE_LIST_PRINTER, KEY, value)
        return true
    }
}
