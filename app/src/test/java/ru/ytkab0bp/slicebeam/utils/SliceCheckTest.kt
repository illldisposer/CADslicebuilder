package ru.ytkab0bp.slicebeam.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class SliceCheckTest {
    private val config = "nozzle_temperature = 270,220\nnozzle_temperature_initial_layer = 270,220\nlayer_height = 0.20\nsparse_infill_density = 15%\n"

    @Test fun matchingFileIsSilent() = assertEquals(emptyList<String>(), SliceCheck.compare(config,
        "G1 X1\n; nozzle_temperature = 270,220\n; nozzle_temperature_initial_layer = 270,220\n; layer_height = 0.2\n; sparse_infill_density = 15%\n",
        setOf("layer_height", "sparse_infill_density"), intArrayOf(1)))

    @Test fun wrongTemperatureOfTheUsedToolIsReported() {
        val gcode = "; nozzle_temperature = 270,270\n; nozzle_temperature_initial_layer = 270,220\n; layer_height = 0.3\n"
        assertEquals(2, SliceCheck.compare(config, gcode, setOf("layer_height"), intArrayOf(1)).size)
        assertEquals(0, SliceCheck.compare(config, gcode, emptySet(), intArrayOf(0)).size)
    }

    @Test fun valuesTheEngineDoesNotListAreNotGuessed() =
        assertEquals(emptyList<String>(), SliceCheck.compare(config, "G1 X1\n", setOf("layer_height"), intArrayOf(0)))
}
