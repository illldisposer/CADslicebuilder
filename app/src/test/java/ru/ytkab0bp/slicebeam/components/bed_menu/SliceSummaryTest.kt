package ru.ytkab0bp.slicebeam.components.bed_menu

import org.junit.Assert.assertEquals
import org.junit.Test

class SliceSummaryTest {
    @Test
    fun timeIsShort() {
        assertEquals("0 min", SliceSummary.duration(Float.NaN))
        assertEquals("1 min", SliceSummary.duration(5f))
        assertEquals("59 min", SliceSummary.duration(59 * 60f))
        assertEquals("2 h 10 min", SliceSummary.duration(2 * 3600 + 9 * 60 + 30f))
    }

    @Test
    fun weightIsRounded() {
        assertEquals("38 g", SliceSummary.weight(37.6))
        assertEquals("3.4 g", SliceSummary.weight(3.44).replace(',', '.'))
    }
}
