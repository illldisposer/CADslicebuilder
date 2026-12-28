package ru.ytkab0bp.slicebeam.components.bed_menu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GCodeStartTemperaturesTest {
    @Test fun lastTargetsBeforeTheFirstLayerWin() {
        val lines = sequenceOf("; M190 S55", "M104 S140", "M140 S100", "M190 S100 A", "M109 S270", "M106 S255",
            ";LAYER_CHANGE", "M140 S60", "M104 S210")
        assertEquals(GCodeStartTemperatures(100, 270), GCodeStartTemperatures.read(lines))
    }

    @Test fun fileWithoutHeatingHasNoSummary() {
        assertNull(GCodeStartTemperatures.read(sequenceOf("G28", "M140 S0")))
    }
}
