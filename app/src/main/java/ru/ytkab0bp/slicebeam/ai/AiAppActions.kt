package ru.ytkab0bp.slicebeam.ai

import android.app.Activity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.config.ProfileSettingsRepository
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationDelegate
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationPolicy
import ru.ytkab0bp.slicebeam.ui.settings.ProfileSettingsViewModel
import ru.ytkab0bp.slicebeam.utils.FilamentSlot
import ru.ytkab0bp.slicebeam.utils.Prefs

/** CADslicebuilder/Cadi: opening screens and changing profile values. Runs on the main thread. */
object AiAppActions {
    /** Hardware limits of the Centauri Carbon 2. */
    private const val MAX_NOZZLE = 350.0
    private const val MAX_BED = 110.0

    data class SettingChange(
        val profileType: Int,
        val profile: ConfigObject,
        val key: String,
        val oldValue: String?,
        val newValue: String,
    )

    data class SettingPlan(
        val profileName: String,
        val changes: List<SettingChange>,
        val warnings: List<String>,
        val blocked: String?,
    )

    private fun profileType(p: AiCommand.Profile) = when (p) {
        AiCommand.Profile.PRINT -> ConfigObject.PROFILE_LIST_PRINT
        AiCommand.Profile.FILAMENT -> ConfigObject.PROFILE_LIST_FILAMENT
        AiCommand.Profile.PRINTER -> ConfigObject.PROFILE_LIST_PRINTER
    }

    private fun activeProfile(p: AiCommand.Profile): ConfigObject? {
        val config = SliceBeam.CONFIG ?: return null
        val presets = config.presets ?: return null
        return when (p) {
            AiCommand.Profile.PRINT -> config.findPrint(presets["print"])
            AiCommand.Profile.FILAMENT -> config.findFilament(ru.ytkab0bp.slicebeam.config.SlotFilamentProfiles.currentTitle(config)?.split(';')?.firstOrNull())
            AiCommand.Profile.PRINTER -> config.findPrinter(presets["printer"])
        }
    }

    private fun value(p: AiCommand.Profile, key: String): String? = runCatching {
        activeProfile(p)?.let { ProfileSettingsRepository.valueFor(profileType(p), it, key, true) }
    }.getOrNull()

    private fun number(p: AiCommand.Profile, key: String): Double? =
        value(p, key)?.split(',', ';')?.firstOrNull()?.trim()?.removeSuffix("%")?.toDoubleOrNull()

    /** Layer heights of the active print profile. */
    fun layerInfo(): LayerInfo {
        val height = number(AiCommand.Profile.PRINT, "layer_height")?.takeIf { it in 0.02..2.0 } ?: 0.2
        return LayerInfo(number(AiCommand.Profile.PRINT, "initial_layer_print_height")?.takeIf { it in 0.02..2.0 } ?: height, height)
    }

    /** Loaded filaments and the values Cadi is asked about most. */
    fun profileSummary(): String = buildString {
        val slots = Prefs.getFilamentSlots()
        append("Filamentplätze: ")
        append(slots.withIndex().joinToString(", ") { (i, s) -> "${i + 1} = ${AiColors.family(s.color)} (${s.type ?: "?"})" }).append(". ")
        val l = layerInfo()
        append("Schichthöhe ${l.height} mm, erste ${l.first} mm. ")
        for ((p, key, label) in listOf(
            Triple(AiCommand.Profile.FILAMENT, "nozzle_temperature", "Düse"), Triple(AiCommand.Profile.FILAMENT, "hot_plate_temp", "Bett"),
            Triple(AiCommand.Profile.PRINT, "wall_loops", "Wände"), Triple(AiCommand.Profile.PRINT, "sparse_infill_density", "Füllung"),
            Triple(AiCommand.Profile.PRINT, "enable_support", "Stützen"), Triple(AiCommand.Profile.PRINT, "brim_type", "Brim"),
        )) value(p, key)?.let { append(label).append(' ').append(AiCommand.valueText(key, it.substringBefore(','))).append(", ") }
        append("Filamentprofil ").append(runCatching { activeProfile(AiCommand.Profile.FILAMENT)?.title }.getOrNull() ?: "?").append('.')
    }

    fun slotOf(color: AiCommand.ColorRef): Int? = AiColors.slotFor(color, Prefs.getFilamentSlots().map { it.color and 0xFFFFFF })

    /** Why [color] cannot be used, or null. */
    fun colorProblem(color: AiCommand.ColorRef): String? {
        if (slotOf(color) != null) return null
        val loaded = Prefs.getFilamentSlots().withIndex().joinToString(", ") { (i, s) -> "Platz ${i + 1} ${AiColors.family(s.color)}" }
        return "${color.name} ist in keinem Filamentplatz. Geladen ist: $loaded. Liegt die Farbe doch drin? Dann sag mir zum Beispiel „Auf Platz 2 liegt Rot“."
    }

    fun colorProblem(command: AiCommand): String? = when (command) {
        is AiCommand.ColorAll -> colorProblem(command.color)
        is AiCommand.ColorSide -> colorProblem(command.color)
        is AiCommand.ColorLayers -> colorProblem(command.color)
        is AiCommand.ColorHeight -> colorProblem(command.color)
        else -> null
    }

    fun settingProblem(c: AiCommand.SetSetting): String? {
        val key = c.keys.firstOrNull() ?: return "SET ohne Schlüssel"
        val known = activeProfile(c.profile)?.has(key) == true || AiKnowledge.places.any { it.key == key }
        if (!known) return "SET $key: diese Einstellung gibt es nicht. Ähnliche: " + AiKnowledge.matchPlaces(key.replace('_', ' '), 4).joinToString(", ") { it.key }
        return plan(c).blocked?.let { "SET $key: $it" }
    }

    private fun mapNumbers(raw: String, transform: (Double) -> Double): String? {
        val parts = raw.split(',')
        val out = parts.map { part ->
            val t = part.trim()
            val percent = t.endsWith("%")
            val n = t.removeSuffix("%").toDoubleOrNull() ?: return null
            AiCommand.fmtPlain(Math.round(transform(n) * 1000.0) / 1000.0) + if (percent) "%" else ""
        }
        return out.joinToString(",")
    }

    fun plan(command: AiCommand.SetSetting): SettingPlan {
        val type = profileType(command.profile)
        val profile = activeProfile(command.profile)
            ?: return SettingPlan("?", emptyList(), emptyList(), "Kein aktives Profil gefunden")
        val keys = command.keys.filter { profile.has(it) }.ifEmpty { command.keys.take(1) }
        val changes = ArrayList<SettingChange>()
        val warnings = ArrayList<String>()
        var blocked: String? = null
        for (key in keys) {
            val old = ProfileSettingsRepository.valueFor(type, profile, key, true)
            val new = when {
                command.delta != null -> old?.let { mapNumbers(it, { v -> v + command.delta }) }
                command.value != null -> {
                    val count = old?.split(',')?.size ?: 1
                    if (count > 1 && !command.value.contains(',')) List(count) { command.value }.joinToString(",") else command.value
                }
                else -> null
            } ?: continue
            if (new == old) continue
            val number = new.split(',').first().removeSuffix("%").toDoubleOrNull()
            if (number != null) {
                if (key.startsWith("nozzle_temperature") && number > MAX_NOZZLE) blocked = "Düse über $MAX_NOZZLE °C schafft der Drucker nicht"
                if (key.contains("plate_temp") && number > MAX_BED) blocked = "Bett über $MAX_BED °C schafft der Drucker nicht"
                if (number < 0) blocked = "Negativer Wert nicht möglich"
                if (key == "nozzle_temperature" || key == "nozzle_temperature_initial_layer") {
                    val low = profile["nozzle_temperature_range_low"]?.split(',')?.first()?.toDoubleOrNull()
                    val high = profile["nozzle_temperature_range_high"]?.split(',')?.first()?.toDoubleOrNull()
                    if (low != null && number < low) warnings += "Unter der Empfehlung für dieses Filament (${AiCommand.fmt(low)}–${AiCommand.fmt(high ?: low)} °C)"
                    if (high != null && number > high) warnings += "Über der Empfehlung für dieses Filament (${AiCommand.fmt(low ?: high)}–${AiCommand.fmt(high)} °C)"
                }
                if (key == "layer_height" && (number < 0.04 || number > 0.32)) warnings += "Ungewöhnliche Schichthöhe für eine 0,4-mm-Düse"
            }
            changes += SettingChange(type, profile, key, old, new)
        }
        return SettingPlan(profile.title ?: "?", changes, warnings.distinct(), blocked)
    }

    fun describe(command: AiCommand): String = when (command) {
        is AiCommand.SetSetting -> {
            val plan = plan(command)
            val first = plan.changes.firstOrNull()
            val base = if (first == null) command.label + ": keine Änderung nötig"
            else command.label + " (" + plan.profileName + "): " +
                AiCommand.valueText(first.key, first.oldValue) + " → " + AiCommand.valueText(first.key, first.newValue) +
                (if (plan.changes.size > 1) " (+${plan.changes.size - 1} Platten)" else "")
            buildString {
                append(base)
                plan.blocked?.let { append("\n   ⛔ ").append(it) }
                plan.warnings.forEach { append("\n   ⚠ ").append(it) }
            }
        }
        is AiCommand.ColorAll -> colored(command, command.color)
        is AiCommand.ColorSide -> colored(command, command.color)
        is AiCommand.ColorLayers -> colored(command, command.color)
        is AiCommand.ColorHeight -> colored(command, command.color)
        else -> command.describe()
    }

    private fun colored(command: AiCommand, color: AiCommand.ColorRef): String {
        val slot = slotOf(color) ?: return command.describe() + "\n   ⛔ " + colorProblem(color)
        val name = AiColors.family(Prefs.getFilamentSlots()[slot - 1].color)
        return command.describe().replace(" in ${color.name}", " in $name (Platz $slot)")
    }

    /** Returns an error text or null on success. */
    fun apply(activity: Activity?, command: AiCommand): String? = when (command) {
        is AiCommand.SetSetting -> {
            val plan = plan(command)
            when {
                plan.blocked != null -> plan.blocked
                plan.changes.isEmpty() -> null
                else -> {
                    for (c in plan.changes) {
                        ProfileSettingsRepository.setPendingValue(c.profileType, c.key, c.profile[c.key], c.newValue)
                    }
                    if (SliceBeam.savePendingProfileSettings()) null else "Speichern fehlgeschlagen"
                }
            }
        }
        is AiCommand.Open -> open(activity, command)
        is AiCommand.SetSlot -> {
            val slots = Prefs.getFilamentSlots().toMutableList()
            if (command.slot > slots.size + 1) "Platz ${command.slot}: es gibt erst ${slots.size} Plätze"
            else {
                val new = FilamentSlot(command.rgb, command.material ?: slots.getOrNull(command.slot - 1)?.type ?: "PLA")
                if (command.slot > slots.size) slots += new else slots[command.slot - 1] = new
                Prefs.setFilamentSlots(slots)
                ru.ytkab0bp.slicebeam.config.SlotFilamentProfiles.followSlotMaterials()
                null
            }
        }
        else -> null
    }

    private fun open(activity: Activity?, command: AiCommand.Open): String? {
        val main = activity as? MainActivity ?: return "Menü nicht erreichbar"
        val nav = main.navigationDelegate as? MobileNavigationDelegate ?: return "Menü nicht erreichbar"
        val (slot, type) = when (command.screen) {
            AiCommand.Screen.PRINTER -> MobileNavigationPolicy.PRINTER_SLOT to ConfigObject.PROFILE_LIST_PRINTER
            AiCommand.Screen.FILAMENT -> MobileNavigationPolicy.FILAMENT_SLOT to ConfigObject.PROFILE_LIST_FILAMENT
            AiCommand.Screen.PRINT -> MobileNavigationPolicy.PRINT_SLOT to ConfigObject.PROFILE_LIST_PRINT
            AiCommand.Screen.APP -> MobileNavigationPolicy.APP_SLOT to -1
            AiCommand.Screen.PREVIEW -> MobileNavigationPolicy.PREVIEW_SLOT to -1
        }
        if (type != -1) {
            runCatching {
                ViewModelProvider(main as ViewModelStoreOwner).get(ProfileSettingsViewModel::class.java)
                    .setSearchQuery(type, command.search.orEmpty())
            }
        }
        nav.switchToSlot(slot)
        return null
    }
}
