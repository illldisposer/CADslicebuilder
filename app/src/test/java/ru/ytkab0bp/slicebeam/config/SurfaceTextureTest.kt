package ru.ytkab0bp.slicebeam.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SurfaceTextureTest {
    private val engine = File("src/main/jni/libslic3r/PrintConfig.cpp").readText()

    @Test fun engineKnowsEveryValue() {
        for (texture in SurfaceTexture.entries) for ((key, value) in texture.values(0.2, 120.0)) {
            assertTrue(key, "this->add(\"$key\"" in engine)
            if (key == "fuzzy_skin_noise_type" || key == "fuzzy_skin_mode") assertTrue(value, "push_back(\"$value\")" in engine)
        }
    }

    @Test fun paintedTextureIsNotSwitchedOff() {
        // "disabled_fuzzy" is the default of the engine; painted areas stay smooth with it.
        for (before in listOf(null, "", "disabled_fuzzy")) {
            val config = ConfigObject()
            if (before != null) config.put("fuzzy_skin", before)
            SurfaceTexture.apply(SurfaceTexture.WOOL, config, 100.0)
            assertEquals("none", config["fuzzy_skin"])
            assertEquals("billow", config["fuzzy_skin_noise_type"])
        }
        val own = ConfigObject().apply { put("fuzzy_skin", "external") }
        SurfaceTexture.apply(SurfaceTexture.STONE, own, 100.0)
        assertEquals("external", own["fuzzy_skin"])
    }

    @Test fun stitchesKeepTheirSize() {
        val small = SurfaceTexture.KNIT.values(0.2, 100.0)
        val large = SurfaceTexture.KNIT.values(0.28, 400.0)
        assertEquals("50", small["fuzzy_skin_ripples_per_layer"])
        assertEquals("200", large["fuzzy_skin_ripples_per_layer"])
        assertEquals("4", small["fuzzy_skin_layers_between_ripple_offset"])
        assertEquals("3", large["fuzzy_skin_layers_between_ripple_offset"])
        assertFalse(SurfaceTexture.WOOL.values(0.2, 100.0).keys.any { "ripple" in it })
    }
}
