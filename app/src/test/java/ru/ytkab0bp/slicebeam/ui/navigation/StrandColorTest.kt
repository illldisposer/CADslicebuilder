package ru.ytkab0bp.slicebeam.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrandColorTest {
    private fun light(color: Int) = (color shr 16 and 255) + (color shr 8 and 255) + (color and 255)

    @Test
    fun strongColorsStayAsTheyAre() {
        val orange = 0xFFFF7A29.toInt()
        assertEquals(orange, StrandColor.visible(orange, 0xFF1D2328.toInt()))
        assertEquals(orange, StrandColor.visible(0x00FF7A29, 0xFF1D2328.toInt()))
    }

    @Test
    fun blackAndWhiteFilamentCanBeSeen() {
        assertTrue(light(StrandColor.visible(0xFF0B0D0F.toInt(), 0xFF1D2328.toInt())) > 200)
        assertTrue(light(StrandColor.visible(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())) < 620)
    }
}
