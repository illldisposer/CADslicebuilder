package ru.ytkab0bp.slicebeam.slic3r

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportPreviewColorsTest {
    @Test fun `supports stand out from every filament`() {
        for (palette in listOf(intArrayOf(0xFFFFFF), intArrayOf(0x000000), intArrayOf(0x00C040), intArrayOf(0xFF0000, 0x00FF00, 0x0000FF),
            intArrayOf(0x19C8A0), intArrayOf(0x808080, 0xFFFF00, 0xFF00FF, 0x00FFFF))) {
            val (support, contact) = SupportPreviewColors.pick(palette)
            for (color in palette) {
                assertTrue(SupportPreviewColors.distance(color, support) > 130)
                assertTrue(SupportPreviewColors.distance(color, contact) > 130)
            }
            assertTrue(SupportPreviewColors.distance(support, contact) > 130)
        }
    }

    @Test fun `green unless the filament is green`() {
        assertTrue(SupportPreviewColors.pick(intArrayOf(0xFFFFFF))[0] == 0x00FF00)
        assertTrue(SupportPreviewColors.pick(intArrayOf(0x10D020))[0] != 0x00FF00)
    }

    @Test fun `large files keep to one drawing`() {
        val mb = 1024L * 1024
        assertTrue(SupportPreviewPolicy.fits(60 * mb, 3000 * mb))
        assertFalse(SupportPreviewPolicy.fits(300 * mb, 2000 * mb))
        assertFalse(SupportPreviewPolicy.fits(1, 0))
    }
}
