package ru.ytkab0bp.slicebeam.config

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper
import ru.ytkab0bp.slicebeam.utils.FilamentSlot
import ru.ytkab0bp.slicebeam.utils.Prefs

/** Every printer model keeps its own filament slots; they come back when it is chosen again. */
internal object PrinterPalettes {
    private const val KEY = "filament_palette_by_printer"

    /** [oldFilament] is the profile of the selected slot before the change. The caller saves the config. */
    fun switch(config: Slic3rConfigWrapper, old: ConfigObject?, new: ConfigObject?, oldFilament: String?): Boolean {
        val prefs = Prefs.getPrefs() ?: return false
        val newModel = PrinterProfiles.modelOf(new) ?: return false
        val oldModel = PrinterProfiles.modelOf(old)
        if (oldModel == newModel) return false
        val slots = Prefs.getStoredFilamentSlots()
        val selected = SlotFilamentProfiles.storedSelectedSlot.coerceIn(0, maxOf(0, slots.lastIndex))
        val titles = slots.indices.map { if (it == selected) oldFilament else SlotFilamentProfiles.storedTitleAt(it) }
        val all = runCatching { JsonParser.parseString(prefs.getString(KEY, null) ?: "{}").asJsonObject }.getOrElse { JsonObject() }
        if (oldModel != null) all.add(oldModel, write(slots, titles, selected))
        val stored = all.getAsJsonObject(newModel)?.let(::read)
        prefs.edit().putString(KEY, all.toString()).apply()
        val next = stored ?: Palette(slots, assign(PrinterProfiles.get(), config.filamentConfigs, new, slots, titles), selected)
        SlotFilamentProfiles.replaceStored(config, next.slots, next.titles.map { title -> title?.takeIf { config.findFilament(it) != null } })
        val index = next.selected.coerceIn(0, maxOf(0, next.slots.lastIndex))
        next.titles.getOrNull(index)?.takeIf { config.findFilament(it) != null }?.let {
            SlotFilamentProfiles.storedSelectedSlot = index
            config.presets?.put("filament", it)
        }
        return true
    }

    class Palette(val slots: List<FilamentSlot>, val titles: List<String?>, val selected: Int)

    /** First time on a printer: same materials and colors, but with the filaments that belong to it. */
    fun assign(known: PrinterProfiles, profiles: List<ConfigObject>, printer: ConfigObject?, slots: List<FilamentSlot>,
               titles: List<String?>): List<String?> {
        val brand = known.brandOf(printer)
        return slots.mapIndexed { index, slot ->
            val current = profiles.firstOrNull { it.title == titles.getOrNull(index) }
            val own = known.choose(profiles, printer, slot.type ?: SlotFilamentProfiles.materialOf(current))
            val keeps = current != null && known.fits(brand, current.title) &&
                own?.title?.endsWith(PrinterProfiles.SEPARATOR + PrinterProfiles.modelOf(printer)) != true
            if (keeps) current?.title else own?.title ?: current?.title
        }
    }

    fun write(slots: List<FilamentSlot>, titles: List<String?>, selected: Int) = JsonObject().apply {
        addProperty("selected", selected)
        add("slots", JsonArray().apply {
            slots.forEachIndexed { index, slot ->
                add(JsonObject().apply {
                    addProperty("color", slot.color)
                    slot.type?.let { addProperty("type", it) }
                    titles.getOrNull(index)?.let { addProperty("profile", it) }
                })
            }
        })
    }

    fun read(json: JsonObject): Palette? = runCatching {
        val entries = json.getAsJsonArray("slots").map { it.asJsonObject }
        require(entries.isNotEmpty())
        Palette(entries.map { FilamentSlot(it["color"].asInt, it["type"]?.asString) }, entries.map { it["profile"]?.asString }, json["selected"].asInt)
    }.getOrNull()
}
