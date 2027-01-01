package ru.ytkab0bp.slicebeam.components.bed_menu

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.ytkab0bp.slicebeam.utils.Prefs

class FilamentPalettePolicyTest {
    @Test
    fun slotsCanBeAddedUpToTheLimit() {
        listOf(0, 1, 4, 15, 16, 17, 24).forEach { count ->
            assertEquals("$count slots", count < Prefs.MAX_FILAMENT_COLORS, FilamentPalettePolicy.canAddSlot(count))
        }
    }
}
