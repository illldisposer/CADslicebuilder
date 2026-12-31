package ru.ytkab0bp.slicebeam.components.bed_menu

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.ytkab0bp.slicebeam.config.FilamentSlotInfo

class SliceFilamentsTest {
    private val filaments = listOf("ABS", "PETG", "PLA").mapIndexed { i, title -> FilamentSlotInfo(i, 0, title, false, "", "") }

    @Test fun lastFilamentComesFirstUnlessTheModelHasItsOwnSlot() {
        assertEquals(2, SliceFilaments.preselected(filaments, listOf(0), "PLA"))
        assertEquals(1, SliceFilaments.preselected(filaments, listOf(1), "PLA"))
        assertEquals(0, SliceFilaments.preselected(filaments, listOf(0), "TPU"))
        assertEquals(0, SliceFilaments.preselected(filaments, emptyList(), null))
    }
}
