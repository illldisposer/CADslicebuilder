package ru.ytkab0bp.slicebeam.backup

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.config.FilamentSliceDefaults
import ru.ytkab0bp.slicebeam.config.FilamentSlots
import ru.ytkab0bp.slicebeam.config.ProfileConfigLoadWarning.ValueIssue
import ru.ytkab0bp.slicebeam.config.ProfileSettingsRepository
import ru.ytkab0bp.slicebeam.config.SliceValues
import ru.ytkab0bp.slicebeam.config.SlotFilamentProfiles
import ru.ytkab0bp.slicebeam.config.TemporaryProjectSettings
import ru.ytkab0bp.slicebeam.slic3r.PrintConfigDef
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper
import ru.ytkab0bp.slicebeam.slic3r.Slic3rLocalization
import ru.ytkab0bp.slicebeam.ui.settings.OrcaFilamentSettingsCatalog
import ru.ytkab0bp.slicebeam.ui.settings.OrcaPrinterSettingsCatalog
import ru.ytkab0bp.slicebeam.ui.settings.OrcaProcessSettingsCatalog
import ru.ytkab0bp.slicebeam.utils.FilamentSlot
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.tr
import java.io.File

/** Writes all settings into one text file and brings an edited one back. */
internal object SettingsFile {
    const val FILE_NAME = "CADslicebuilder-Einstellungen.txt"
    private const val UNDO_FILE = "settings_before_import.json"
    private val slotPrefs = listOf("filament_palette", "filament_slot_profiles", "filament_slice_defaults")

    // ---------------------------------------------------------------- export

    /** Slow because of the bundled profiles; call it in the background. */
    fun export(context: Context): String {
        SliceBeam.savePendingProfileSettings()
        val config = SliceBeam.requireConfig()
        val definitions = PrintConfigDef.getInstance().options
        val bundled = bundledProfiles(context, config)
        val sections = ArrayList<SettingsSection>()
        val profiles = HashMap<SettingsSection, ConfigObject>()

        sections += SettingsSection(SettingsFileFormat.SELECTION, "", linkedMapOf(
            "printer" to config.presets?.get("printer").orEmpty(),
            "print" to config.presets?.get("print").orEmpty(),
        ))
        sections += SettingsSection(SettingsFileFormat.SLOTS, "", slotLines(config))
        for ((kind, list) in groups(config)) for (profile in list) {
            if (profile.title.isNullOrBlank()) continue
            val section = SettingsSection(kind, profile.title.orEmpty(),
                SettingsDiff.effectiveValues(profile, catalogKeys(kind), definitions))
            sections += section
            profiles[section] = profile
        }
        FilamentSliceDefaults.all().forEach { (title, values) ->
            sections += SettingsSection(SettingsFileFormat.QUICK, title, quickLines(values))
        }
        sections += SettingsSection(SettingsFileFormat.APP, "",
            AppSettingsList.all(context).associateTo(LinkedHashMap()) { it.key to it.read() })

        val appSettings = AppSettingsList.all(context).associateBy { it.key }
        return SettingsFileFormat.write(
            listOf(
                "Version ${BuildConfig.VERSION_NAME}",
                tr("Werte rechts vom = ändern, dann in der App einlesen: App > Einstellungen sichern > Importieren."),
                tr("Zeilen mit # sind nur Erklärung. Zugangscode und Schlüssel stehen absichtlich nicht in dieser Datei."),
            ),
            sections,
        ) { section, key ->
            val profile = profiles[section]
            when {
                profile != null -> describe(key, section.values[key].orEmpty(),
                    bundled[bundledKey(section.kind, section.name, profile["compatible_printers"])]?.get(key) ?: definitions[key]?.defaultValue)
                section.kind == SettingsFileFormat.APP -> appSettings[key]?.let { it.label + " · " + it.hint }
                section.kind == SettingsFileFormat.SLOTS && key == "T0" -> tr("Material | Farbe | Filamentprofil")
                else -> null
            }
        }
    }

    private fun describe(key: String, value: String, standard: String?): String {
        val definition = PrintConfigDef.getInstance().options[key]
        val parts = ArrayList<String>()
        parts += labelOf(key) + definition?.sidetext?.takeIf(String::isNotBlank)
            ?.let { " [" + Slic3rLocalization.getString(it) + "]" }.orEmpty()
        parts += when {
            standard == null -> tr("eigener Wert")
            SettingsDiff.same(value, standard) -> tr("Standard")
            // G-code would repeat a whole page here.
            standard.length > 80 || standard.contains('\n') -> tr("geändert")
            else -> tr("geändert, Standard: {0}", standard)
        }
        definition?.enumValues?.takeIf { it.isNotEmpty() }?.let { parts += tr("möglich: {0}", it.joinToString(", ")) }
        return parts.joinToString(" · ")
    }

    private fun labelOf(key: String): String = PrintConfigDef.getInstance().options[key]?.getFullLabel()
        ?.takeIf(String::isNotBlank)?.let(Slic3rLocalization::getString) ?: key

    private fun groups(config: Slic3rConfigWrapper) = listOf(
        SettingsFileFormat.PRINTER to config.printerConfigs,
        SettingsFileFormat.PRINT to config.printConfigs,
        SettingsFileFormat.FILAMENT to config.filamentConfigs,
    )

    private fun catalogKeys(kind: String): List<String> = when (kind) {
        SettingsFileFormat.PRINTER -> OrcaPrinterSettingsCatalog.leadingCategories().flatMap { it.sections } +
            OrcaPrinterSettingsCatalog.extruderSections() + OrcaPrinterSettingsCatalog.trailingCategories().flatMap { it.sections }
        SettingsFileFormat.PRINT -> OrcaProcessSettingsCatalog.categories().flatMap { it.sections }
        else -> OrcaFilamentSettingsCatalog.categories().flatMap { it.sections }
    }.flatMap { it.keys }

    private fun bundledKey(kind: String, title: String?, compatiblePrinters: String?) =
        "$kind:$title" + if (kind == SettingsFileFormat.PRINT) ":" + SettingsDiff.variantOf(compatiblePrinters) else ""

    /** The profiles as shipped, to tell a changed value from the standard one. */
    private fun bundledProfiles(context: Context, config: Slic3rConfigWrapper): Map<String, ConfigObject> {
        val brands = groups(config).flatMap { it.second }.mapNotNull { it.title?.substringBefore(' ')?.lowercase() }.toSet() +
            config.printerConfigs.mapNotNull { it["printer_vendor"]?.lowercase() }
        val result = HashMap<String, ConfigObject>()
        for (file in context.assets.list("orca_profiles").orEmpty()) {
            if (!file.endsWith(".ini") || file.removeSuffix(".ini").lowercase() !in brands) continue
            runCatching {
                val bundle = context.assets.open("orca_profiles/$file").use { Slic3rConfigWrapper(it) }
                groups(bundle).forEach { (kind, list) -> list.forEach { result[bundledKey(kind, it.title, it["compatible_printers"])] = it } }
            }
        }
        return result
    }

    private fun slotLines(config: Slic3rConfigWrapper): LinkedHashMap<String, String> {
        val lines = LinkedHashMap<String, String>()
        Prefs.getStoredFilamentSlots().forEachIndexed { index, slot ->
            val title = SlotFilamentProfiles.storedProfileTitle(config, index).orEmpty()
            lines["T$index"] = "${slot.type.orEmpty()} | #%06X | $title".format(java.util.Locale.ROOT, slot.color and 0xFFFFFF)
        }
        return lines
    }

    private fun quickLines(values: SliceValues) = linkedMapOf(
        "schichthoehe" to values.layerHeight,
        "fuellung" to values.infillPercent,
        "stuetzen" to if (values.supports) "1" else "0",
        "brim" to if (values.brim) "1" else "0",
        "brim_breite" to values.brimWidth,
    )

    // ---------------------------------------------------------------- compare

    /** What an edited file would change. Lists only differences. */
    fun compare(context: Context, text: String): List<SettingsChange> {
        val config = SliceBeam.requireConfig()
        val definitions = PrintConfigDef.getInstance().options
        val changes = ArrayList<SettingsChange>()
        val sections = SettingsFileFormat.parse(text)
        val newFilaments = sections.filter { it.kind == SettingsFileFormat.FILAMENT }.map { it.name }
        for (section in sections) when (section.kind) {
            SettingsFileFormat.PRINTER, SettingsFileFormat.PRINT, SettingsFileFormat.FILAMENT -> {
                val named = groups(config).first { it.first == section.kind }.second.filter { it.title == section.name }
                val place = SettingsDiff.occurrence(section, sections, named)
                if (place == -1) changes += SettingsChange(section.kind, section.name, "", section.name, "", "",
                    tr("Dieses Profil gibt es mehrfach. Die Zeile compatible_printers fehlt."))
                else {
                    val stored = place?.let(named::get)
                    val variant = if (named.size > 1) SettingsDiff.variantOf(stored?.get("compatible_printers")) else ""
                    changes += SettingsDiff.profile(section, stored, definitions, ::labelOf, ::issueText)
                        .map { it.copy(occurrence = place ?: 0, variant = variant) }
                }
            }
            SettingsFileFormat.SELECTION -> for ((key, label, list) in listOf(
                Triple("printer", tr("Aktiver Drucker"), config.printerConfigs), Triple("print", tr("Aktives Druckprofil"), config.printConfigs))) {
                val value = section.values[key] ?: continue
                val old = config.presets?.get(key).orEmpty()
                if (value != old) changes += SettingsChange(section.kind, "", key, label, old, value,
                    if (list.any { it.title == value }) null else tr("Dieses Profil gibt es in der App nicht."))
            }
            SettingsFileFormat.SLOTS -> {
                val old = slotLines(config)
                if (section.values.isNotEmpty() && old != section.values) {
                    val valid = parseSlots(section) { title -> config.findFilament(title) != null || title in newFilaments } != null
                    changes += SettingsChange(section.kind, "", "", tr("Filamentplätze"), old.values.joinToString("\n"),
                        section.values.values.joinToString("\n"), if (valid) null else tr("Aufbau: Material | #RRGGBB | vorhandenes Filamentprofil"))
                }
            }
            SettingsFileFormat.QUICK -> {
                val old = FilamentSliceDefaults.get(section.name)
                val lines = old?.let(::quickLines)
                if (lines != section.values) changes += SettingsChange(section.kind, section.name, "", section.name,
                    lines?.values?.joinToString(" · ").orEmpty(), quickKeys.joinToString(" · ") { section.values[it].orEmpty() },
                    if (parseQuick(section) != null) null else tr("Ein Wert fehlt oder ist keine gültige Zahl."))
            }
            SettingsFileFormat.APP -> AppSettingsList.all(context).forEach { setting ->
                val value = section.values[setting.key] ?: return@forEach
                val old = setting.read()
                if (value != old) changes += SettingsChange(section.kind, "", setting.key, setting.label, old, value,
                    if (setting.accepts(value)) null else tr("Möglich ist: {0}", setting.hint))
            }
            else -> changes += SettingsChange(section.kind, section.name, "", section.kind, "", "", tr("Diesen Abschnitt kennt die App nicht."))
        }
        return changes
    }

    private fun issueText(issue: ValueIssue?): String = when (issue) {
        null -> tr("Diese Einstellung kennt die App nicht.")
        ValueIssue.OUT_OF_RANGE -> tr("Der Wert liegt außerhalb des erlaubten Bereichs.")
        ValueIssue.INVALID_NUMBER -> tr("Das ist keine gültige Zahl.")
        else -> tr("Diesen Wert gibt es hier nicht.")
    }

    internal fun parseSlots(section: SettingsSection, profileExists: (String) -> Boolean): List<Pair<FilamentSlot, String>>? {
        val lines = section.values.values
        if (lines.isEmpty() || lines.size > Prefs.MAX_FILAMENT_COLORS) return null
        return lines.map { line ->
            val parts = line.split('|').map(String::trim)
            val color = parts.getOrNull(1)?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16) ?: return null
            val title = parts.getOrNull(2).orEmpty()
            // Commas and bars separate slots in the stored palette.
            if (parts.size != 3 || ',' in parts[0] || (title.isNotEmpty() && !profileExists(title))) return null
            FilamentSlot(color.toInt() or 0xFF000000.toInt(), parts[0].ifBlank { null }) to title
        }
    }

    internal fun parseQuick(section: SettingsSection): SliceValues? {
        val v = section.values
        fun number(key: String, range: ClosedFloatingPointRange<Double>) = v[key]?.replace(',', '.')?.takeIf { (it.toDoubleOrNull() ?: return null) in range }
        fun flag(key: String) = when (v[key]) { "1" -> true; "0" -> false; else -> null }
        return SliceValues(number("schichthoehe", 0.01..2.0) ?: return null, number("fuellung", 0.0..100.0) ?: return null,
            flag("stuetzen") ?: return null, flag("brim") ?: return null, number("brim_breite", 0.0..100.0) ?: return null)
    }

    // ---------------------------------------------------------------- apply

    /** Takes over the chosen differences. The state before is kept for [undo]. */
    fun apply(context: Context, changes: List<SettingsChange>): Boolean {
        val usable = changes.filter { it.problem == null }
        if (usable.isEmpty() || !SliceBeam.savePendingProfileSettings() || !saveUndo(context)) return false
        TemporaryProjectSettings.clear()
        val config = SliceBeam.requireConfig()
        for (change in usable) when (change.kind) {
            SettingsFileFormat.PRINTER, SettingsFileFormat.PRINT, SettingsFileFormat.FILAMENT -> {
                val list = groups(config).first { it.first == change.kind }.second
                val profile = list.filter { it.title == change.name }.getOrNull(change.occurrence) ?: ConfigObject(change.name).also {
                    it.profileListType = when (change.kind) {
                        SettingsFileFormat.PRINTER -> ConfigObject.PROFILE_LIST_PRINTER
                        SettingsFileFormat.PRINT -> ConfigObject.PROFILE_LIST_PRINT
                        else -> ConfigObject.PROFILE_LIST_FILAMENT
                    }
                    list.add(it)
                }
                change.newProfile?.forEach { (key, value) -> profile.put(key, value) } ?: profile.put(change.key, change.new)
            }
            SettingsFileFormat.SELECTION -> config.presets?.put(change.key, change.new)
        }
        // Slots name filament profiles, so new ones have to exist already.
        usable.firstOrNull { it.kind == SettingsFileFormat.SLOTS }?.let { change ->
            val section = SettingsSection(change.kind, "")
            change.new.lines().forEachIndexed { index, line -> section.values["T$index"] = line }
            parseSlots(section) { config.findFilament(it) != null }?.let { slots ->
                SlotFilamentProfiles.replaceStored(config, slots.map { it.first }, slots.map { it.second.ifEmpty { null } })
            }
        }
        if (!SliceBeam.saveConfig()) {
            undo(context)
            return false
        }
        usable.filter { it.kind == SettingsFileFormat.QUICK }.forEach { change ->
            val section = SettingsSection(change.kind, change.name)
            change.new.split(" · ").zip(quickKeys).forEach { (value, key) -> section.values[key] = value }
            parseQuick(section)?.let { FilamentSliceDefaults.set(change.name, it) }
        }
        val app = AppSettingsList.all(context).associateBy { it.key }
        usable.filter { it.kind == SettingsFileFormat.APP }.forEach { app[it.key]?.write?.invoke(it.new) }
        FilamentSlots.changed()
        return true
    }

    private val quickKeys = listOf("schichthoehe", "fuellung", "stuetzen", "brim", "brim_breite")

    fun canUndo(context: Context): Boolean = File(context.filesDir, UNDO_FILE).isFile

    private fun saveUndo(context: Context): Boolean = runCatching {
        val prefs = Prefs.getPrefs()!!
        val json = JsonObject().apply {
            addProperty("config", SliceBeam.requireConfig().serialize())
            add("prefs", JsonObject().apply { slotPrefs.forEach { key -> prefs.getString(key, null)?.let { addProperty(key, it) } } })
            addProperty("slot", SlotFilamentProfiles.storedSelectedSlot)
            add("app", JsonObject().apply { AppSettingsList.all(context).forEach { addProperty(it.key, it.read()) } })
        }
        val file = File(context.filesDir, UNDO_FILE)
        val temp = File(context.filesDir, "$UNDO_FILE.tmp")
        temp.writeText(json.toString())
        check(temp.renameTo(file))
    }.isSuccess

    /** Brings back exactly what was there before the last import, once. */
    fun undo(context: Context): Boolean = runCatching {
        val file = File(context.filesDir, UNDO_FILE)
        val json = JsonParser.parseString(file.readText()).asJsonObject
        val previous = Slic3rConfigWrapper(json["config"].asString.byteInputStream())
        TemporaryProjectSettings.clear()
        ProfileSettingsRepository.clearAllDrafts()
        SliceBeam.CONFIG = previous
        check(SliceBeam.saveConfig())
        val saved = json["prefs"].asJsonObject
        Prefs.getPrefs()!!.edit().apply {
            slotPrefs.forEach { key -> saved[key]?.let { putString(key, it.asString) } ?: remove(key) }
        }.commit()
        SlotFilamentProfiles.storedSelectedSlot = json["slot"].asInt
        val app = json["app"].asJsonObject
        AppSettingsList.all(context).forEach { setting -> app[setting.key]?.asString?.takeIf { it != setting.read() }?.let(setting.write) }
        FilamentSlots.changed()
        file.delete()
    }.isSuccess
}
