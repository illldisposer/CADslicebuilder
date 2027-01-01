package ru.ytkab0bp.slicebeam.config

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper
import ru.ytkab0bp.slicebeam.slic3r.Slic3rUtils

/**
 * What belongs to which printer. The bundled profiles hold one version per name for a whole brand;
 * the files in "per_printer" add what OrcaSlicer sets differently for the single printer.
 */
internal class PrinterProfiles(private val open: (String) -> String?) {
    private val brands: Map<String, Brand> = open("index")?.let { text ->
        JsonParser.parseString(text).asJsonObject.entrySet().associate { (name, value) ->
            val json = value.asJsonObject
            name to Brand(json["models"].asJsonArray.map { it.asString }.toSet(), json["filaments"].asJsonArray.map { it.asString }.toSet())
        }
    }.orEmpty()
    private val brandOfModel = HashMap<String, String>().apply { brands.forEach { (name, brand) -> brand.models.forEach { put(it, name) } } }
    private val known: Set<String> = brands.values.flatMapTo(HashSet()) { it.filaments }
    private val files = HashMap<String, JsonObject?>()

    private class Brand(val models: Set<String>, val filaments: Set<String>)

    /** File name of the brand, or null for an own printer that no brand knows. */
    fun brandOf(printer: ConfigObject?): String? {
        val model = modelOf(printer)?.takeIf { it.isNotBlank() } ?: return null
        return brandOfModel[model]
            // Bundled extras such as the Kobra 3 V2 are not listed; their name still starts with the brand.
            ?: brandOfModel.entries.firstOrNull { it.key.substringBefore(' ') == model.substringBefore(' ') }?.value
    }

    /** Own profiles fit everywhere, bundled ones only the printers of a brand that ships them. */
    fun fits(brand: String?, title: String?): Boolean {
        if (brand == null || title == null) return true
        val model = title.substringAfter(SEPARATOR, "")
        brandOfModel[model]?.let { return it == brand }
        val base = title.substringBefore(SEPARATOR)
        return base !in known || base in brands[brand]?.filaments.orEmpty()
    }

    /** As above; a filament the user picked from the manufacturer list fits every printer. */
    fun fits(brand: String?, profile: ConfigObject): Boolean = FilamentCatalog.isChosen(profile) || fits(brand, profile.title)

    /** Values of this printer that differ from the bundled profile; null when nothing is known. */
    fun filament(printer: ConfigObject, title: String): Map<String, String>? = values(printer, "filament", title)

    fun print(printer: ConfigObject, title: String): Map<String, String>? = values(printer, "print", title)

    /** Names of the print profiles made for this printer; null when they are not known. */
    fun prints(printer: ConfigObject): Set<String>? = entry(printer)?.getAsJsonObject("print")?.keySet()

    private fun entry(printer: ConfigObject): JsonObject? = file(printer)?.getAsJsonObject("printers")?.getAsJsonObject(printer.title.orEmpty())

    private fun file(printer: ConfigObject): JsonObject? = brandOf(printer)?.let { brand ->
        synchronized(files) { files.getOrPut(brand) { open(brand)?.let { JsonParser.parseString(it).asJsonObject } } }
    }

    private fun values(printer: ConfigObject, kind: String, title: String): Map<String, String>? {
        val index = entry(printer)?.getAsJsonObject(kind)?.get(title)?.asInt ?: return null
        return file(printer)!!.getAsJsonArray("values")[index].asJsonObject.entrySet().associate { it.key to it.value.asString }
    }

    /**
     * A bundled filament with the values of each of [printers]. Printers of the same brand can need
     * different ones; then the further ones carry the model in their name.
     */
    fun filamentsFor(bundled: ConfigObject, printers: List<ConfigObject>): List<ConfigObject> {
        val title = bundled.title.orEmpty()
        val seen = HashSet<Map<String, String>>()
        val result = ArrayList<ConfigObject>()
        for (printer in onePerModel(printers)) {
            val values = filament(printer, title) ?: emptyMap()
            if (!seen.add(values)) continue
            result += ConfigObject(bundled).apply {
                if (result.isNotEmpty()) setTitle(title + SEPARATOR + modelOf(printer))
                values.forEach { (key, value) -> put(key, value) }
                completeRange(this)
            }
        }
        return result.ifEmpty { listOf(ConfigObject(bundled).also(::completeRange)) }
    }

    /**
     * The print profiles for one printer and nozzle, tagged with its name. Where OrcaSlicer says which
     * ones belong to it, only those; otherwise all of the brand whose height and width suit the nozzle.
     */
    fun printsFor(bundled: List<ConfigObject>, printer: ConfigObject, nozzle: String?, accepts: (ConfigObject) -> Boolean = { true }): List<ConfigObject> {
        val usable = bundled.filter { it.title != null && !(it.title!!.startsWith("*") && it.title!!.endsWith("*")) && accepts(it) }
        fun tagged(profile: ConfigObject) = ConfigObject(profile).apply {
            if (get("compatible_printers").isNullOrEmpty()) put("compatible_printers", printer.title)
        }
        val own = prints(printer)
        val named = usable.filter { own != null && it.title in own }.map { profile ->
            tagged(profile).apply { print(printer, profile.title!!)?.forEach { (key, value) -> put(key, value) } }
        }
        fun suits(profile: ConfigObject) = Slic3rUtils.layerHeightFitsNozzle(profile["layer_height"], nozzle) &&
            Slic3rUtils.lineWidthFitsNozzle(profile["line_width"], nozzle)
        named.filter(::suits).ifEmpty { null }?.let { return it }
        usable.filter(::suits).map(::tagged).ifEmpty { null }?.let { return it }
        // No profile for this nozzle at all: a plain one of half its width, line widths chosen by the engine.
        val base = usable.firstOrNull { it.title!!.contains("Standard") } ?: usable.firstOrNull() ?: return emptyList()
        val diameter = nozzle?.toDoubleOrNull() ?: return listOf(tagged(base))
        val height = "%.2f".format(java.util.Locale.ROOT, diameter / 2)
        return listOf(tagged(base).apply {
            setTitle("${height}mm Standard")
            put("layer_height", height)
            put("initial_layer_print_height", height)
            values.keys.filter { it.endsWith("line_width") }.forEach { put(it, "0") }
        })
    }

    /** The profile to start with on a printer: its own default if the material fits, else the plainest of its brand. */
    fun choose(profiles: List<ConfigObject>, printer: ConfigObject?, material: String?): ConfigObject? {
        val brand = brandOf(printer)
        val fitting = profiles.filter { fits(brand, it) && SlotFilamentProfiles.materialOf(it).equals(material?.trim(), ignoreCase = true) }
        val model = modelOf(printer)
        fitting.filter { it.title.orEmpty().endsWith(SEPARATOR + model) }.minByOrNull { it.title!!.length }?.let { return it }
        val default = printer?.get("default_filament_profile").orEmpty().trim('"', ' ').substringBefore(" @")
        return fitting.firstOrNull { it.title == default }
            // "Bambu PLA Basic" as default says that "Bambu ABS" is the own one, not "BETA ABS".
            ?: default.substringBefore(' ').takeIf { it.isNotEmpty() }?.let { name ->
                fitting.filter { it.title.orEmpty().startsWith("$name ") }.minByOrNull { it.title!!.length }
            }
            ?: fitting.filter { !it.title.orEmpty().startsWith("Generic") }.minByOrNull { it.title.orEmpty().length }
            ?: fitting.firstOrNull()
    }

    companion object {
        const val SEPARATOR = " · "

        private val shared by lazy {
            PrinterProfiles { name ->
                runCatching {
                    SliceBeam.requireInstance().assets.open("orca_profiles/per_printer/$name.json").bufferedReader().use { it.readText() }
                }.getOrNull()
            }
        }

        fun get(): PrinterProfiles = shared

        fun modelOf(printer: ConfigObject?): String? = printer?.get("printer_model") ?: printer?.title

        fun activePrinter(config: Slic3rConfigWrapper): ConfigObject? = config.findPrinter(config.presets?.get("printer"))

        /** All filaments, those of the active printer first; the order stays the same otherwise. */
        fun filaments(config: Slic3rConfigWrapper): List<ConfigObject> {
            val profiles = runCatching { get() }.getOrNull() ?: return config.filamentConfigs
            val brand = profiles.brandOf(activePrinter(config)) ?: return config.filamentConfigs
            return config.filamentConfigs.partition { profiles.fits(brand, it) }.let { it.first + it.second }
        }

        internal fun onePerModel(printers: List<ConfigObject>): List<ConfigObject> =
            printers.groupBy(::modelOf).values.map { same -> same.firstOrNull { it["printer_variant"] == "0.4" } ?: same.first() }

        /**
         * Some printers flush at the upper end of this range when the color changes. Without it the
         * engine takes 240 °C for every material, too cold for ABS.
         */
        fun completeRange(filament: ConfigObject) {
            val nozzle = listOf("nozzle_temperature", "nozzle_temperature_initial_layer")
                .mapNotNull { filament[it]?.split(',')?.firstOrNull()?.trim()?.toDoubleOrNull() }.maxOrNull()?.toInt() ?: return
            if (nozzle < 150) return
            val material = SlotFilamentProfiles.materialOf(filament).orEmpty().uppercase()
            val range = ranges.entries.firstOrNull { material.startsWith(it.key) }?.value ?: (nozzle - 20..nozzle + 10)
            fun number(key: String) = filament[key]?.split(',')?.firstOrNull()?.trim()?.toDoubleOrNull()?.toInt()
            val high = number("nozzle_temperature_range_high")
            if (number("nozzle_temperature_range_low") == null) filament.put("nozzle_temperature_range_low", minOf(range.first, nozzle).toString())
            if (high == null) filament.put("nozzle_temperature_range_high", maxOf(range.last, nozzle).toString())
        }

        private val ranges = linkedMapOf("PLA" to 190..240, "PETG" to 220..260, "ABS" to 240..280, "ASA" to 240..280, "TPU" to 200..250)
    }
}
