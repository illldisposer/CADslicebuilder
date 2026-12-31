package ru.ytkab0bp.slicebeam.config

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.utils.FilamentSlot
import ru.ytkab0bp.slicebeam.utils.MmuFilamentSync
import ru.ytkab0bp.slicebeam.utils.Prefs

/** What a filament slot shows everywhere: its color, its profile and the temperatures it really prints with. */
data class FilamentSlotInfo(
    val index: Int,
    val color: Int,
    val title: String,
    val empty: Boolean,
    val nozzle: String,
    val bed: String,
)

/** The one place that lists, adds, recolors and removes filament slots. */
object FilamentSlots {
    /** Read in composition, so every view follows a change at once. */
    var revision by mutableIntStateOf(0)
        private set

    fun changed() { revision++ }

    fun infos(): List<FilamentSlotInfo> {
        val config = SliceBeam.CONFIG ?: return emptyList()
        val slots = Prefs.getFilamentSlots()
        val values = runCatching { SliceBeam.buildCurrentConfigObject(slots.size) }.getOrNull()
        val bedKeys = BedSurfaceTemperaturePolicy.keysFor(values?.get("curr_bed_type"))
        val current = SlotFilamentProfiles.currentTitle(config)
        return slots.mapIndexed { index, slot ->
            val material = slot.type.orEmpty()
            val title = if (TemporaryProjectSettings.importsFilamentSettings) material
                else SlotFilamentProfiles.profileForSlot(config, index, current)?.title ?: material
            FilamentSlotInfo(
                index = index,
                color = slot.color,
                title = title,
                empty = material.isBlank(),
                nozzle = range(values?.get("nozzle_temperature_initial_layer"), values?.get("nozzle_temperature"), index),
                bed = range(values?.get(bedKeys.firstLayer), values?.get(bedKeys.otherLayers), index),
            )
        }
    }

    /** "220" or, when the first layer differs, "225/220". */
    internal fun range(first: String?, other: String?, tool: Int): String {
        val a = toolValue(first, tool)
        val b = toolValue(other, tool)
        return if (a == b || b == "?") a else if (a == "?") b else "$a/$b"
    }

    internal fun toolValue(values: String?, tool: Int): String {
        val parts = values.orEmpty().split(',').map(String::trim)
        return (parts.getOrNull(tool) ?: parts.last()).ifBlank { "?" }
    }

    /** Returns the index of the new slot, or null when all sixteen are taken. */
    fun add(): Int? {
        val slots = Prefs.getFilamentSlots()
        if (slots.size >= Prefs.MAX_FILAMENT_COLORS) return null
        slots.add(FilamentSlot(NEW_COLOR, "PLA"))
        Prefs.setFilamentSlots(slots)
        return slots.lastIndex
    }

    fun recolor(index: Int, color: Int) {
        val slots = Prefs.getFilamentSlots()
        val slot = slots.getOrNull(index) ?: return
        slot.color = color
        Prefs.setFilamentSlots(slots)
    }

    fun remove(index: Int): Boolean {
        val slots = Prefs.getFilamentSlots()
        if (slots.size <= 1 || index !in slots.indices) return false
        // The active preset belongs to the selected slot, so another one has to take over first.
        if (index == SlotFilamentProfiles.selectedSlot &&
            !SlotFilamentProfiles.switchTo(if (index > 0) index - 1 else 1)) return false
        MmuFilamentSync.removeSelectedGate(index, slots.size)
        if (TemporaryProjectSettings.active) {
            TemporaryProjectSettings.removeFilament(index)
        } else {
            SlotFilamentProfiles.removeSlot(index, slots.size)
            slots.removeAt(index)
            Prefs.setFilamentSlots(slots)
        }
        return true
    }

    private const val NEW_COLOR = 0xFF1AC5A2.toInt()
}
