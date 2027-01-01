package ru.ytkab0bp.slicebeam.config

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper

/**
 * Filaments of every manufacturer OrcaSlicer knows, whatever printer they were listed for.
 * Temperatures come from the manufacturer's entry; flow, fans and G-code from the printer in use.
 */
internal class FilamentCatalog(json: String) {
    class Entry(val brand: String, val name: String, val material: String, val values: Map<String, String>) {
        val nozzle: String get() = values["nozzle_temperature"].orEmpty()
        val bed: String get() = (values["textured_plate_temp"] ?: values["hot_plate_temp"]).orEmpty()
    }

    val brands: Map<String, List<Entry>> = JsonParser.parseString(json).asJsonObject.let { root ->
        val keys = root["keys"].asJsonArray.map { it.asString }
        root["brands"].asJsonObject.entrySet().associate { (brand, list) ->
            brand to list.asJsonArray.map { item ->
                val fields: List<JsonElement> = item.asJsonArray.toList()
                Entry(brand, fields[0].asString, fields[1].asString, keys.mapIndexedNotNull { index, key ->
                    fields[index + 2].takeIf { !it.isJsonNull && it.asDouble > 0 }?.let { key to it.asString }
                }.toMap())
            }
        }
    }

    /** Materials offered for a brand that is not in the list. */
    val materials: List<Entry> = brands["Generic"].orEmpty().filter { it.name == "Generic ${it.material}" }
        .sortedBy { listOf("PLA", "PETG", "ABS", "ASA", "TPU").indexOf(it.material).let { place -> if (place < 0) 99 else place } }

    companion object {
        /** Marks a filament the user picked on purpose; it counts as fitting on every printer. */
        const val CHOSEN = "CADslicebuilder: eigene Auswahl"

        private val shared by lazy {
            FilamentCatalog(SliceBeam.requireInstance().assets.open("orca_profiles/per_printer/filaments.json").bufferedReader().use { it.readText() })
        }

        fun get(): FilamentCatalog = shared

        fun isChosen(profile: ConfigObject?): Boolean = profile?.get("filament_notes")?.startsWith(CHOSEN) == true

        fun brandOf(profile: ConfigObject?): String = profile?.get("filament_vendor")?.trim('"', ' ')?.takeIf { it.isNotEmpty() } ?: "Generic"

        /** An entry for a brand nobody lists: its name with the usual values of the material. */
        fun own(brand: String, material: Entry): Entry {
            val name = brand.replace(Regex("[\\[\\]\\r\\n]"), " ").replace(PrinterProfiles.SEPARATOR, " ").trim()
            return Entry(name, "$name ${material.material}", material.material, material.values)
        }

        /**
         * Builds the profile. [profiles] are searched for a base of the same material made for
         * [printer], so its flow, fans and start G-code stay; only what belongs to the filament changes.
         */
        fun create(entry: Entry, profiles: List<ConfigObject>, printer: ConfigObject?, known: PrinterProfiles): ConfigObject {
            val base = known.choose(profiles, printer, entry.material)
                ?: known.choose(profiles, printer, entry.material.substringBefore('-'))
                ?: profiles.firstOrNull { SlotFilamentProfiles.materialOf(it).equals("PLA", ignoreCase = true) }
                ?: profiles.firstOrNull()
            return ConfigObject(entry.name).apply {
                profileListType = ConfigObject.PROFILE_LIST_FILAMENT
                base?.values?.forEach { (key, value) -> put(key, value) }
                // Old temperatures of the base must not survive on a plate the entry does not name.
                val bed = entry.values["hot_plate_temp"]
                val firstBed = entry.values["hot_plate_temp_initial_layer"] ?: bed
                if (bed != null) for (plate in listOf("eng_plate", "textured_cool_plate", "textured_plate", "hot_plate")) {
                    put("${plate}_temp", bed)
                    put("${plate}_temp_initial_layer", firstBed)
                }
                remove("nozzle_temperature_range_low")
                remove("nozzle_temperature_range_high")
                entry.values.forEach { (key, value) -> put(key, value) }
                put("filament_type", entry.material)
                put("filament_vendor", entry.brand)
                put("filament_notes", CHOSEN)
                remove("inherits")
                remove("compatible_printers")
                remove("compatible_printers_condition")
                PrinterProfiles.completeRange(this)
            }
        }

        /** The stored profile of that name, or a new one; nothing is saved yet. */
        fun profileFor(entry: Entry, config: Slic3rConfigWrapper): ConfigObject {
            config.findFilament(entry.name)?.let { return it }
            val known = PrinterProfiles.get()
            val printer = PrinterProfiles.activePrinter(config)
            val bundled = known.brandOf(printer)?.let { brand ->
                runCatching { SliceBeam.requireInstance().assets.open("orca_profiles/$brand.ini").use { Slic3rConfigWrapper(it) } }.getOrNull()
            }
            // The printer's own brand has exact values for this very filament.
            bundled?.findFilament(entry.name)?.let { own ->
                if (printer != null) return known.filamentsFor(own, listOf(printer)).single().apply { put("filament_notes", CHOSEN) }
            }
            val fresh = bundled?.filamentConfigs.orEmpty().map { filament ->
                if (printer == null) filament else known.filamentsFor(filament, listOf(printer)).single()
            }
            return create(entry, fresh.ifEmpty { config.filamentConfigs }, printer, known)
        }
    }
}
