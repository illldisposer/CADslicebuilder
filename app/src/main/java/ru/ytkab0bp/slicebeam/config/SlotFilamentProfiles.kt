package ru.ytkab0bp.slicebeam.config

import org.json.JSONArray
import ru.ytkab0bp.slicebeam.slic3r.PrintConfigDef
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper
import ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.MmuFilamentSync
import ru.ytkab0bp.slicebeam.utils.FilamentSlot

/** A saved Orca filament preset for each T-index in the user's own palette. */
object SlotFilamentProfiles {
    private const val KEY = "filament_slot_profiles"
    private const val KEY_SELECTED = "filament_selected_slot"

    /**
     * The slot whose profile is the active filament preset. Stored, because the preset itself survives
     * a restart: without it the filament screen showed T0 above the profile of another slot.
     */
    val selectedSlot: Int
        get() {
            val prefs = Prefs.getPrefs() ?: return 0
            if (!prefs.contains(KEY_SELECTED)) {
                val config = ru.ytkab0bp.slicebeam.SliceBeam.CONFIG ?: return 0
                val title = config.presets?.get("filament") ?: return 0
                val slots = Prefs.getStoredFilamentSlots()
                select(inferSelectedSlot(slots, slots.indices.map { titleFor(it, null) }, title,
                    materialOf(config.findFilament(title))))
            }
            return prefs.getInt(KEY_SELECTED, 0)
        }

    fun select(slot: Int) {
        Prefs.getPrefs()?.edit()?.putInt(KEY_SELECTED, slot.coerceIn(0, 15))?.apply()
    }

    internal fun inferSelectedSlot(slots: List<FilamentSlot>, titles: List<String?>, currentTitle: String,
                                   currentMaterial: String?): Int {
        val matching = slots.indices.filter { it >= 0 && slots[it].type.equals(currentMaterial, ignoreCase = true) }
        return matching.firstOrNull { titles.getOrNull(it) == currentTitle } ?: matching.firstOrNull() ?: 0
    }

    internal fun materialOf(profile: ConfigObject?): String? =
        profile?.get("filament_type")?.substringBefore(';')?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * The profile that prints with [slot]: for the selected slot always the one shown on the filament
     * screen, for the others the assigned one, or the first of the slot's material.
     */
    fun profileForSlot(config: Slic3rConfigWrapper, slot: Int, currentTitle: String?): ConfigObject? {
        val synced = Prefs.isMmuSyncedPrinter(config.presets?.get("printer").orEmpty())
        val selected = slot == selectedSlot
        return resolveProfile(config.filamentConfigs, if (selected) currentTitle else titleFor(slot, null),
            currentTitle, Prefs.getStoredFilamentSlots().getOrNull(slot)?.type, visible = selected && !synced)
    }

    internal fun resolveProfile(profiles: List<ConfigObject>, assignedTitle: String?, currentTitle: String?,
                                material: String?, visible: Boolean): ConfigObject? {
        val assigned = profiles.firstOrNull { it.title == assignedTitle }
        if (visible && assigned != null) return assigned
        return OwnFilamentTemperatureProfiles.choose(profiles, assignedTitle, currentTitle, material)
            ?: assigned ?: profiles.firstOrNull { it.title == currentTitle }
    }

    /** Choosing a profile for the selected slot also names the slot's material after it. */
    fun bindSelected(title: String, material: String?) {
        assign(selectedSlot, title)
        val slots = Prefs.getStoredFilamentSlots()
        val slot = slots.getOrNull(selectedSlot) ?: return
        if (material == null || material.equals(slot.type, ignoreCase = true)) return
        slot.type = material
        Prefs.setStoredFilamentSlots(slots)
    }

    /** After a slot's material was changed in the palette, its profile has to follow. */
    fun followSlotMaterials() {
        val config = ru.ytkab0bp.slicebeam.SliceBeam.CONFIG ?: return
        val currentTitle = config.presets?.get("filament")
        for ((index, slot) in Prefs.getStoredFilamentSlots().withIndex()) {
            val selected = index == selectedSlot
            val title = if (selected) currentTitle else titleFor(index, null)
            if (slot.type.equals(materialOf(config.findFilament(title)), ignoreCase = true)) continue
            val match = OwnFilamentTemperatureProfiles.choose(config.filamentConfigs, title, currentTitle, slot.type)
                ?.title ?: continue
            if (selected) ru.ytkab0bp.slicebeam.SliceBeam.applyProfileSelection(filament = match) else assign(index, match)
        }
    }

    fun titleFor(slot: Int, fallback: String?): String? {
        val raw = Prefs.getPrefs()?.getString(KEY, null) ?: return fallback
        return runCatching { JSONArray(raw).optString(slot).ifBlank { fallback } }.getOrNull() ?: fallback
    }

    fun assign(slot: Int, title: String) {
        val prefs = Prefs.getPrefs() ?: return
        val titles = runCatching { JSONArray(prefs.getString(KEY, null) ?: "[]") }.getOrElse { JSONArray() }
        while (titles.length() <= slot) titles.put("")
        titles.put(slot, title)
        prefs.edit().putString(KEY, titles.toString()).apply()
    }

    fun rename(oldTitle: String?, newTitle: String) {
        val prefs = Prefs.getPrefs() ?: return
        val titles = runCatching { JSONArray(prefs.getString(KEY, null) ?: "[]") }.getOrElse { return }
        var changed = false
        for (index in 0 until titles.length()) if (titles.optString(index) == oldTitle) {
            titles.put(index, newTitle)
            changed = true
        }
        if (changed) prefs.edit().putString(KEY, titles.toString()).apply()
    }

    fun remove(title: String?) {
        val prefs = Prefs.getPrefs() ?: return
        val titles = runCatching { JSONArray(prefs.getString(KEY, null) ?: "[]") }.getOrElse { return }
        var changed = false
        for (index in 0 until titles.length()) if (titles.optString(index) == title) {
            titles.put(index, "")
            changed = true
        }
        if (changed) prefs.edit().putString(KEY, titles.toString()).apply()
    }

    fun removeSlot(slot: Int) {
        val prefs = Prefs.getPrefs() ?: return
        val titles = runCatching { JSONArray(prefs.getString(KEY, null) ?: "[]") }.getOrElse { return }
        if (slot !in 0 until titles.length()) return
        val shifted = JSONArray()
        for (index in 0 until titles.length()) if (index != slot) shifted.put(titles.optString(index))
        prefs.edit().putString(KEY, shifted.toString()).apply()
        if (selectedSlot > slot || selectedSlot >= shifted.length()) select((selectedSlot - 1).coerceAtLeast(0))
    }

    /** Only native per-filament vector options can differ by tool. */
    fun applyTo(target: ConfigObject, config: Slic3rConfigWrapper, currentTitle: String?, requestedCount: Int,
                usedTools: IntArray? = null) {
        if (requestedCount <= 1 && usedTools?.size != 1) return
        val count = requestedCount.coerceAtLeast(1)
        val pending = ProfileSettingsRepository.pendingEntries(ConfigObject.PROFILE_LIST_FILAMENT)
        val slots = Prefs.getStoredFilamentSlots()
        val printerTitle = config.presets?.get("printer").orEmpty()
        val gates = if (Prefs.isMmuSyncedPrinter(printerTitle))
            MmuFilamentSync.getSelectedGates(printerTitle, count) else null
        val paletteGates = if (gates != null) MmuFilamentSync.paletteGates(printerTitle, slots.size) else null
        val profileSlots = (0 until count).map { profileSlotForTool(it, gates, slots.size, paletteGates) }
        // A one-material print takes every tool's values from that one slot. The start G-code then
        // cannot pick up bed or nozzle temperatures of a slot the model does not use.
        val onlyTool = usedTools?.singleOrNull()?.takeIf { it in 0 until count }
        val profiles = (0 until count).map { tool ->
            val profile = profileForSlot(config, profileSlots[onlyTool ?: tool], currentTitle)
            if (profile != null && profile.title == currentTitle && pending.isNotEmpty())
                ConfigObject(profile).apply { values.putAll(pending) } else profile
        }
        applyProfileVectors(target, profiles, PrintConfigDef.getInstance().options)
        if (slots.isNotEmpty()) {
            target.put("filament_colour", ProfileStringVectorCodec.serialize(profileSlots.map { colorText(slots.getOrElse(it) { slots.last() }.color) }))
            target.put("filament_type", ProfileStringVectorCodec.serialize(profileSlots.indices.map { tool ->
                materialOf(profiles[tool]) ?: slots.getOrElse(profileSlots[tool]) { slots.last() }.type ?: "PLA"
            }))
        }
    }

    /** Translate physical ACE gate to its index in the compact saved palette. */
    internal fun profileSlotForTool(tool: Int, gates: IntArray?, storedSlotCount: Int,
                                    paletteGates: IntArray? = null): Int {
        val gate = gates?.getOrNull(tool) ?: return tool
        if (paletteGates != null) return paletteGates.indexOf(gate).takeIf { it >= 0 } ?: tool
        if (gates.any { it !in 0 until storedSlotCount }) return tool
        return gate.takeIf { it in 0 until storedSlotCount } ?: tool
    }

    /** An imported 3MF is temporary; the selected own slot owns heat and pressure compensation. */
    fun applyOwnFilamentSettingsTo(target: ConfigObject, config: Slic3rConfigWrapper, count: Int) {
        if (count <= 0) return
        val slots = Prefs.getStoredFilamentSlots()
        val printerTitle = config.presets?.get("printer").orEmpty()
        val gates = if (Prefs.isMmuSyncedPrinter(printerTitle))
            MmuFilamentSync.getSelectedGates(printerTitle, count) else null
        val paletteGates = if (gates != null) MmuFilamentSync.paletteGates(printerTitle, slots.size) else null
        val profiles = ownProfilesForTools(config.filamentConfigs, slots, gates,
            config.presets?.get("filament"), count, paletteGates) { slot -> titleFor(slot, null) }
        applyProfileVectors(target, profiles, PrintConfigDef.getInstance().options, ownValuesOnly = true)
    }

    /** An obsolete slot title must not supply another material's heat or pressure values. */
    internal fun ownProfilesForTools(allProfiles: List<ConfigObject>, slots: List<FilamentSlot>,
                                     gates: IntArray?, currentTitle: String?, count: Int,
                                     paletteGates: IntArray? = null,
                                     assignedTitleForSlot: (Int) -> String?): List<ConfigObject?> =
        (0 until count).map { tool ->
            val slot = profileSlotForTool(tool, gates, slots.size, paletteGates)
            OwnFilamentTemperatureProfiles.choose(allProfiles, assignedTitleForSlot(slot), currentTitle,
                slots.getOrNull(slot)?.type)
        }

    internal fun applyProfileVectors(target: ConfigObject, profiles: List<ConfigObject?>,
                                     definitions: Map<String, ConfigOptionDef>, ownValuesOnly: Boolean = false) {
        for ((key, definition) in definitions) {
            if (ownValuesOnly && !OwnFilamentTemperatureProfiles.isOwnFilamentOverrideKey(key)) continue
            if (!definition.type.list || profiles.none { it?.has(key) == true }) continue
            val fallback = TemporaryProjectSettings.splitValue(target[key].orEmpty(), definition.type)
            val values = profiles.mapIndexed { index, profile ->
                val raw = profile?.get(key)
                val source = raw?.let { TemporaryProjectSettings.splitValue(it, definition.type) }
                source?.firstOrNull() ?: fallback.getOrNull(index) ?: fallback.lastOrNull().orEmpty()
            }
            target.put(key, if (definition.type == ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef.ConfigOptionType.STRINGS)
                ProfileStringVectorCodec.serialize(values) else values.joinToString(","))
        }
    }

    private fun colorText(color: Int): String = "#%06X".format(java.util.Locale.ROOT, color and 0xFFFFFF)
}
