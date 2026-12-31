package ru.ytkab0bp.slicebeam.config

import org.junit.Assert.assertEquals
import org.junit.Test

class FilamentSliceDefaultsTest {
    private val brim = SliceValues("0.2", "100", supports = false, brim = true, brimWidth = "5")

    @Test fun storedValuesSurviveARestart() {
        val values = mapOf("Elegoo PLA" to brim, "ABS \"rot\"" to brim.copy(supports = true, brim = false))
        assertEquals(values, FilamentSliceDefaults.parse(FilamentSliceDefaults.serialize(values)))
        assertEquals(emptyMap<String, SliceValues>(), FilamentSliceDefaults.parse("kaputt"))
    }

    @Test fun brimAndInfillReachTheEngine() {
        assertEquals(mapOf("layer_height" to "0.2", "sparse_infill_density" to "100%", "enable_support" to "0",
            "brim_width" to "5", "brim_type" to "outer_only"), brim.overrides())
        assertEquals("no_brim", brim.copy(brim = false).overrides()["brim_type"])
        assertEquals("0", brim.copy(brim = false).overrides()["brim_width"])
    }

    @Test fun slotTemperaturesShowBothLayersOnlyWhenTheyDiffer() {
        assertEquals("220", FilamentSlots.range("220,270", "220,265", 0))
        assertEquals("270/265", FilamentSlots.range("220,270", "220,265", 1))
        assertEquals("220", FilamentSlots.range("220", null, 3))
    }
}
