package ru.ytkab0bp.slicebeam.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ytkab0bp.slicebeam.ui.navigation.WorkspaceDestination

class CadiSwitchTest {
    @Test
    fun offByDefaultAndAfterAReinstallWithRestoredSettings() {
        assertFalse(CadiSwitch.isOn(storedInstall = 0L, currentInstall = 1000L))
        assertFalse(CadiSwitch.isOn(storedInstall = 1000L, currentInstall = 2000L))
        assertFalse(CadiSwitch.isOn(storedInstall = 0L, currentInstall = 0L))
        assertTrue(CadiSwitch.isOn(storedInstall = 1000L, currentInstall = 1000L))
    }

    @Test
    fun theWorkspaceLeadsFromTheModelToThePrint() {
        assertEquals(
            listOf("PROJECT", "FILAMENT", "EDIT", "SLICE", "PRINTER"),
            WorkspaceDestination.visibleNavigationDestinations.map { it.name },
        )
    }
}
