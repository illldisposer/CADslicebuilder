package ru.ytkab0bp.slicebeam.smartslice

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef
import ru.ytkab0bp.slicebeam.slic3r.PrintConfigDef

class SmartSliceEngineTest {
    private val field = PrintConfigDef::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val keys = listOf("layer_height", "wall_loops", "sparse_infill_density", "sparse_infill_pattern",
        "wall_generator", "detect_thin_wall", "extra_perimeters_on_overhangs", "spiral_mode", "top_shell_layers",
        "bottom_shell_layers", "enable_support", "support_type", "support_style", "support_on_build_plate_only",
        "support_interface_top_layers", "seam_position", "outer_wall_speed", "top_surface_speed", "brim_type",
        "bridge_flow", "bridge_speed", "elefant_foot_compensation")

    @Before fun catalog() = field.set(null, PrintConfigDef().apply { keys.forEach { options[it] = ConfigOptionDef() } })
    @After fun reset() = field.set(null, null)

    private fun geometry(x: Double, y: Double, z: Double, count: Int = 1): GeometryAnalysis =
        GeometryAnalysis::class.java.declaredConstructors.first { it.parameterCount == 5 }
            .apply { isAccessible = true }.newInstance(count, x, y, z, 1L) as GeometryAnalysis

    private fun run(purpose: SmartSliceIntent.Purpose, g: GeometryAnalysis = geometry(60.0, 60.0, 30.0),
                    layer: Double? = null, wall: Double? = null, vararg config: Pair<String, String>) =
        SmartSliceEngine.analyze(g, SmartSliceIntent(purpose, SmartSliceIntent.Priority.BALANCED, wall, layer),
            ConfigObject().apply {
                put("nozzle_diameter", "0.4")
                config.forEach { put(it.first, it.second) }
            })

    @Test fun vaseSwitchesOffWhatASpiralCannotPrint() {
        val changes = run(SmartSliceIntent.Purpose.VASE, geometry(40.0, 40.0, 180.0),
            config = arrayOf("enable_support" to "1", "detect_thin_wall" to "1")).changes
        assertEquals("1", changes["spiral_mode"])
        assertEquals("1", changes["wall_loops"])
        assertEquals("0", changes["top_shell_layers"])
        assertEquals("0", changes["enable_support"])
        assertEquals("0", changes["detect_thin_wall"])
    }

    @Test fun normalPrintLeavesVaseMode() =
        assertEquals("0", run(SmartSliceIntent.Purpose.FUNCTIONAL, config = arrayOf("spiral_mode" to "1")).changes["spiral_mode"])

    @Test fun ownBrimStays() {
        assertNull(run(SmartSliceIntent.Purpose.FUNCTIONAL,
            config = arrayOf("brim_type" to "outer_only", "brim_width" to "5")).changes["brim_type"])
        assertEquals("no_brim", run(SmartSliceIntent.Purpose.FUNCTIONAL,
            config = arrayOf("brim_type" to "auto_brim", "brim_width" to "0")).changes["brim_type"])
    }

    @Test fun materialOfTheChosenFilamentDecides() {
        val abs = run(SmartSliceIntent.Purpose.FUNCTIONAL, config = arrayOf("filament_type" to "ABS")).changes
        assertEquals("auto_brim", abs["brim_type"])
        assertEquals("25", abs["bridge_speed"])
        assertEquals("30", run(SmartSliceIntent.Purpose.FUNCTIONAL, config = arrayOf("filament_type" to "PLA")).changes["bridge_speed"])
    }

    @Test fun percentLineWidthIsAShareOfTheNozzle() {
        assertEquals(0.42, SmartSliceEngine.lineWidth("105%", 0.4), 1e-9)
        assertEquals(0.45, SmartSliceEngine.lineWidth("0.45", 0.4), 1e-9)
        assertEquals(0.42, SmartSliceEngine.lineWidth(null, 0.4), 1e-9)
        assertEquals("3", run(SmartSliceIntent.Purpose.FUNCTIONAL, wall = 1.2, config = arrayOf("line_width" to "105%")).changes["wall_loops"])
    }

    @Test fun adjustedLayerHeightIsReported() {
        val high = run(SmartSliceIntent.Purpose.FUNCTIONAL, layer = 0.5)
        assertEquals("0.30", high.changes["layer_height"])
        assertTrue(high.warnings.any { "0.50" in it && "0.30" in it })
        assertTrue(run(SmartSliceIntent.Purpose.FUNCTIONAL, layer = 0.2).warnings.none { "0.20" in it })
    }

    @Test fun unchangedValuesAreNotListed() =
        assertNull(run(SmartSliceIntent.Purpose.FUNCTIONAL, layer = 0.2, config = arrayOf("layer_height" to "0.2")).changes["layer_height"])
}
