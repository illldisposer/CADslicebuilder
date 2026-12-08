package ru.ytkab0bp.slicebeam.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrimeTowerPolicyTest {
    private val cc2 = "Elegoo Centauri Carbon 2"

    @Test
    fun switchedOffStaysOff() {
        assertFalse(PrimeTowerPolicy.enabled("0", null, cc2))
        assertFalse(PrimeTowerPolicy.enabled("false", "1", "Bambu Lab P1S"))
    }

    @Test
    fun switchedOnStaysOn() {
        assertTrue(PrimeTowerPolicy.enabled("1", null, cc2))
        assertTrue(PrimeTowerPolicy.enabled(null, "1", cc2))
    }

    @Test
    fun missingSwitchDependsOnPrinter() {
        assertFalse(PrimeTowerPolicy.enabled(null, null, cc2))
        assertTrue(PrimeTowerPolicy.enabled(null, null, "Anycubic Kobra 3"))
    }

    @Test
    fun applyAlwaysWritesTheSwitch() {
        val config = mutableMapOf("printer_model" to cc2)
        PrimeTowerPolicy.apply({ config[it] }, { k, v -> config[k] = v })
        assertEquals("0", config["enable_prime_tower"])
        config["enable_prime_tower"] = "1"
        PrimeTowerPolicy.apply({ config[it] }, { k, v -> config[k] = v })
        assertEquals("1", config["enable_prime_tower"])
    }
}
