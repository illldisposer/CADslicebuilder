package ru.ytkab0bp.slicebeam.backup

import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.config.ProfileConfigImportValidator
import ru.ytkab0bp.slicebeam.config.ProfileConfigLoadWarning
import ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef

/** One difference between the file and the app. With a [problem] it is shown but cannot be applied. */
internal data class SettingsChange(
    val kind: String,
    val name: String,
    val key: String,
    val label: String,
    val old: String,
    val new: String,
    val problem: String? = null,
    /** All values of a profile that the app does not have yet. */
    val newProfile: Map<String, String>? = null,
    /** Which of several profiles with this name is meant, and the printer that tells them apart. */
    val occurrence: Int = 0,
    val variant: String = "",
)

/** Compares profile sections with the stored profiles; free of Android, so it can be tested. */
internal object SettingsDiff {
    /** Access data stays on the phone: never written, and ignored when a file contains it. */
    val SECRET_KEYS = setOf("printhost_apikey", "printhost_password", "printhost_user", "printhost_cafile")

    fun isSecret(key: String): Boolean = ConfigObject.migrateKey(key) in SECRET_KEYS || key in SECRET_KEYS

    /** Every setting of a profile, also those it does not store because the default applies. */
    fun effectiveValues(profile: ConfigObject, catalogKeys: Collection<String>,
                        definitions: Map<String, ConfigOptionDef>): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        val keys = LinkedHashSet(catalogKeys)
        profile.values.keys.sorted().forEach { keys += ConfigObject.migrateKey(it) }
        for (key in keys) {
            if (isSecret(key)) continue
            result[key] = profile[key] ?: definitions[key]?.defaultValue ?: continue
        }
        return result
    }

    fun variantOf(compatiblePrinters: String?): String = compatiblePrinters.orEmpty().replace("\"", "").trim()

    /**
     * Print profiles share their name between nozzles, so the printer decides which one a section
     * means. Returns its place among the profiles of that name, null when the app has none, and -1
     * when it cannot be told.
     */
    fun occurrence(section: SettingsSection, sections: List<SettingsSection>, profiles: List<ConfigObject>): Int? {
        val named = profiles.filter { it.title == section.name }
        if (named.size <= 1) return if (named.isEmpty()) null else 0
        val printers = section.values["compatible_printers"]
        if (printers != null) named.indices.filter { variantOf(named[it]["compatible_printers"]) == variantOf(printers) }
            .singleOrNull()?.let { return it }
        // An untouched list still has the same order.
        val same = sections.filter { it.kind == section.kind && it.name == section.name }
        return if (same.size == named.size) same.indexOfFirst { it === section } else -1
    }

    fun profile(section: SettingsSection, stored: ConfigObject?, definitions: Map<String, ConfigOptionDef>,
                label: (String) -> String, issueText: (ProfileConfigLoadWarning.ValueIssue?) -> String): List<SettingsChange> {
        val values = section.values.filterKeys { !isSecret(it) }
        fun problem(key: String, value: String): String? {
            if (key !in definitions && stored?.has(key) != true) return issueText(null)
            limitOf(key)?.let { limit ->
                if (value.split(',').any { part -> (part.trim().toDoubleOrNull() ?: 0.0) > limit })
                    return issueText(ProfileConfigLoadWarning.ValueIssue.OUT_OF_RANGE)
            }
            return ProfileConfigImportValidator.validate(listOf(ConfigObject(section.name).apply { put(key, value) }), definitions)
                .firstOrNull()?.let { issueText(it.issue) }
        }
        if (stored == null) {
            // A copied profile may carry vendor keys that have no definition; only wrong values count.
            val bad = values.entries.filter { it.key in definitions }
                .firstNotNullOfOrNull { (key, value) -> problem(key, value)?.let { "${label(key)}: $it" } }
            return listOf(SettingsChange(section.kind, section.name, "", "", "", "", bad, values))
        }
        return values.mapNotNull { (key, value) ->
            val old = stored[key] ?: definitions[key]?.defaultValue.orEmpty()
            if (same(old, value)) null
            else SettingsChange(section.kind, section.name, key, label(key), old, value, problem(key, value))
        }
    }

    internal fun same(a: String, b: String): Boolean {
        if (normalized(a) == normalized(b)) return true
        val x = a.split(','); val y = b.split(',')
        // "0.20" and "0.2" are the same setting.
        return x.size == y.size && x.indices.all {
            val n = x[it].trim().toBigDecimalOrNull(); val m = y[it].trim().toBigDecimalOrNull()
            if (n != null && m != null) n.compareTo(m) == 0 else x[it].trim() == y[it].trim()
        }
    }

    private fun normalized(text: String) = text.replace("\r", "").lines().joinToString("\n") { it.trim() }.trim()

    /** Values no supported printer reaches; a typo like 2200 °C must not get into a profile. */
    private fun limitOf(key: String): Double? = when {
        key == "nozzle_temperature" || key == "nozzle_temperature_initial_layer" -> 350.0
        key.endsWith("plate_temp") || key.endsWith("plate_temp_initial_layer") -> 120.0
        else -> null
    }
}
