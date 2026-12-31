package ru.ytkab0bp.slicebeam.config

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ru.ytkab0bp.slicebeam.utils.Prefs

/** The values of the "Slicen" dialog: layer height, infill, supports and brim. */
data class SliceValues(
    val layerHeight: String,
    val infillPercent: String,
    val supports: Boolean,
    val brim: Boolean,
    val brimWidth: String = "5",
) {
    /** Engine keys, laid over the active print profile for one slice only. */
    fun overrides(): Map<String, String> = linkedMapOf(
        "layer_height" to layerHeight,
        "sparse_infill_density" to "$infillPercent%",
        "enable_support" to if (supports) "1" else "0",
        "brim_width" to if (brim) brimWidth else "0",
        "brim_type" to if (brim) "outer_only" else "no_brim",
    )

    companion object {
        /** What the "Druck" screen would slice with right now. */
        fun fromPrintProfile(): SliceValues {
            val print = ru.ytkab0bp.slicebeam.SliceBeam.buildCurrentConfigObject()
            val width = print["brim_width"]?.trim()?.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0.0 }
            return SliceValues(
                layerHeight = print["layer_height"]?.trim()?.ifEmpty { null } ?: "0.2",
                infillPercent = print["sparse_infill_density"]?.replace("%", "")?.trim()?.ifEmpty { null } ?: "15",
                supports = print["enable_support"] == "1",
                // A profile set to "no brim" can still carry a leftover width.
                brim = print["brim_type"] != "no_brim" && width != null,
                brimWidth = width ?: "5",
            )
        }
    }
}

/** Slice values remembered for a filament profile; the "Slicen" dialog starts with them. */
object FilamentSliceDefaults {
    private const val KEY = "filament_slice_defaults"

    fun get(title: String?): SliceValues? = all()[title]

    fun all(): Map<String, SliceValues> = parse(Prefs.getPrefs()?.getString(KEY, null))

    fun set(title: String, values: SliceValues?) = update { if (values == null) it.remove(title) else it[title] = values }

    fun rename(oldTitle: String?, newTitle: String?) = update { map ->
        val values = map.remove(oldTitle ?: return@update) ?: return@update
        if (newTitle != null) map[newTitle] = values
    }

    fun replaceAll(values: Map<String, SliceValues>) {
        Prefs.getPrefs()?.edit()?.putString(KEY, serialize(values))?.apply()
        FilamentSlots.changed()
    }

    private fun update(change: (MutableMap<String, SliceValues>) -> Unit) {
        if (Prefs.getPrefs() == null) return
        val before = all()
        val after = LinkedHashMap(before).also(change)
        if (after != before) replaceAll(after)
    }

    internal fun serialize(values: Map<String, SliceValues>): String = JsonObject().apply {
        values.forEach { (title, value) ->
            add(title, JsonObject().apply {
                addProperty("layer", value.layerHeight)
                addProperty("infill", value.infillPercent)
                addProperty("supports", value.supports)
                addProperty("brim", value.brim)
                addProperty("brimWidth", value.brimWidth)
            })
        }
    }.toString()

    internal fun parse(raw: String?): Map<String, SliceValues> = runCatching {
        JsonParser.parseString(raw.orEmpty().ifBlank { "{}" }).asJsonObject.entrySet().associate { (title, element) ->
            val json = element.asJsonObject
            title to SliceValues(json["layer"].asString, json["infill"].asString, json["supports"].asBoolean,
                json["brim"].asBoolean, json["brimWidth"].asString)
        }
    }.getOrDefault(emptyMap())
}
