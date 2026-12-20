package ru.ytkab0bp.slicebeam.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Cc2ToolchangePolicyTest {
    private fun run(values: Map<String, String>): Map<String, String> {
        val config = HashMap(values)
        Cc2ToolchangePolicy.apply({ config[it] }, { key, value -> config[key] = value })
        return config
    }

    @Test fun cc2WithEngineDefaultsGetsElegooToolchangeValues() {
        // Values from the G-code that jammed the toolhead.
        val out = run(mapOf(
            "printer_model" to "Elegoo Centauri Carbon 2",
            "enable_filament_ramming" to "1",
            "cooling_tube_retraction" to "91.5",
            "parking_pos_retraction" to "92",
            "retract_length_toolchange" to "10,10",
            "purge_in_prime_tower" to "1",
        ))
        assertEquals("0", out["enable_filament_ramming"])
        assertEquals("90", out["cooling_tube_retraction"])
        assertEquals("90", out["parking_pos_retraction"])
        assertEquals("2,2", out["retract_length_toolchange"])
        assertEquals("0", out["purge_in_prime_tower"])
    }

    @Test fun rammingStaysOffEvenIfAProfileSwitchesItOn() {
        val out = run(mapOf("printer_model" to "Elegoo Centauri Carbon 2", "enable_filament_ramming" to "1"))
        assertEquals("0", out["enable_filament_ramming"])
    }

    @Test fun ownToolchangeRetractionIsKept() {
        val out = run(mapOf("printer_model" to "Elegoo Centauri Carbon 2", "retract_length_toolchange" to "3"))
        assertEquals("3", out["retract_length_toolchange"])
    }

    @Test fun missingValuesAreFilled() {
        val out = run(mapOf("printer_model" to "Elegoo Centauri Carbon 2"))
        assertEquals("2", out["retract_length_toolchange"])
        assertEquals("0", out["purge_in_prime_tower"])
    }

    @Test fun otherPrintersAreUntouched() {
        val out = run(mapOf("printer_model" to "Prusa MK4", "enable_filament_ramming" to "1", "retract_length_toolchange" to "10"))
        assertEquals("1", out["enable_filament_ramming"])
        assertEquals("10", out["retract_length_toolchange"])
        assertNull(out["cooling_tube_retraction"])
    }
}
