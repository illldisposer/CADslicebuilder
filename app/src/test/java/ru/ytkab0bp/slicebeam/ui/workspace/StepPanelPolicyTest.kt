package ru.ytkab0bp.slicebeam.ui.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StepPanelPolicyTest {
    @Test
    fun theModelKeepsRoomAboveThePanel() {
        assertEquals(StepPanelPolicy.HEIGHT_DP, StepPanelPolicy.heightDp(760, 1f))
        for (height in listOf(300, 400, 480, 560)) assertTrue("$height", StepPanelPolicy.heightDp(height, 1.5f) <= maxOf(height / 2, height - 200))
        assertEquals(0, StepPanelPolicy.heightDp(0, 1f))
    }
}
