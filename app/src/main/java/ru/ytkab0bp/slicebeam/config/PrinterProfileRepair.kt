package ru.ytkab0bp.slicebeam.config

import android.util.Log
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.backup.SettingsDiff
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper
import ru.ytkab0bp.slicebeam.utils.Prefs

/**
 * Printers added before 1.6.23 got the values of another model of their brand. Profiles that were
 * never edited get the right ones once; everything the user changed stays as it is.
 */
internal object PrinterProfileRepair {
    private const val KEY_DONE = "per_printer_values"

    fun onConfigLoaded() {
        val config = SliceBeam.CONFIG ?: return
        val prefs = Prefs.getPrefs() ?: return
        var changed = 0
        try {
            if (!prefs.getBoolean(KEY_DONE, false)) changed = repair(config, PrinterProfiles.get()) { brand ->
                SliceBeam.requireInstance().assets.open("orca_profiles/$brand.ini").use { Slic3rConfigWrapper(it) }
            }
            config.filamentConfigs.filterNot { it.has("nozzle_temperature_range_high") && it.has("nozzle_temperature_range_low") }
                .forEach { PrinterProfiles.completeRange(it); changed++ }
            if (changed == 0 || SliceBeam.saveConfig()) prefs.edit().putBoolean(KEY_DONE, true).apply()
        } catch (e: Exception) {
            Log.w("PrinterProfileRepair", "Could not complete the stored profiles", e)
        }
    }

    fun repair(config: Slic3rConfigWrapper, known: PrinterProfiles, bundle: (String) -> Slic3rConfigWrapper): Int {
        var changed = 0
        val active = PrinterProfiles.activePrinter(config)
        // A name shared by two brands belongs to the printer in use.
        val activeBrand = known.brandOf(active)
        for ((brand, printers) in config.printerConfigs.groupBy(known::brandOf).toList().sortedByDescending { it.first == activeBrand }) {
            if (brand == null) continue
            val bundled = runCatching { bundle(brand) }.getOrNull() ?: continue
            val filaments = bundled.filamentConfigs.associateBy { it.title }
            val prints = bundled.printConfigs.associateBy { it.title }
            val models = PrinterProfiles.onePerModel(printers)
            val main = models.firstOrNull { PrinterProfiles.modelOf(it) == PrinterProfiles.modelOf(active) } ?: models.first()
            for (profile in config.filamentConfigs) {
                val base = filaments[profile.title] ?: continue
                val values = known.filament(main, profile.title.orEmpty()) ?: continue
                if (values.isEmpty() || !untouched(profile, base)) continue
                values.forEach { (key, value) -> profile.put(key, value) }
                changed++
            }
            for (profile in config.printConfigs) {
                val title = profile.title.orEmpty().substringBefore(PrinterProfiles.SEPARATOR)
                val printer = printers.firstOrNull { SettingsDiff.variantOf(profile["compatible_printers"]) == it.title } ?: continue
                val base = prints[title] ?: continue
                val values = known.print(printer, title) ?: continue
                if (values.isEmpty() || !untouched(profile, base)) continue
                values.forEach { (key, value) -> profile.put(key, value) }
                changed++
            }
        }
        return changed
    }

    /** Equal to the bundled profile in everything that is set in either of them. */
    internal fun untouched(profile: ConfigObject, bundled: ConfigObject): Boolean =
        (profile.values.keys + bundled.values.keys).map(ConfigObject::migrateKey).toSet()
            .filterNot { it.startsWith("compatible_") || it == "inherits" || it == "name" }
            .all { SettingsDiff.same(text(profile, it), text(bundled, it)) }

    private fun text(profile: ConfigObject, key: String) =
        profile[key]?.let { ConfigObject.normalizeSerializedValue(key, it) }.orEmpty().replace("\\n", "\n")
}
