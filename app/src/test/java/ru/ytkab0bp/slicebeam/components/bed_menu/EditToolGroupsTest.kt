package ru.ytkab0bp.slicebeam.components.bed_menu

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ytkab0bp.slicebeam.R

class EditToolGroupsTest {
    private val shown = EditToolGroups.groups().flatMap { it.entries }.map { it.titleRes }

    @Test
    fun noToolHasTwoPlaces() {
        assertEquals(shown.size, shown.toSet().size)
        assertTrue((shown.toSet() intersect (EditToolGroups.alternatives.values.toSet() + EditToolGroups.elsewhere)).isEmpty())
    }

    /** A tool that is added to the builders must get a place, or nobody would find it. */
    @Test
    fun everyToolHasAPlace() {
        val root = File("src/main/java/ru/ytkab0bp/slicebeam/components/bed_menu")
        val titles = listOf("ModelMenuItems.kt", "TransformMenuItems.kt").flatMap { name ->
            Regex("(?:BedComposeMenuAction|selectionAction|paintAction)\\(\\s*R\\.string\\.(\\w+)").findAll(File(root, name).readText())
                .map { it.groupValues[1] }.toList()
        }
        assertTrue("found ${titles.size}", titles.size >= 38)
        val placed = (shown + EditToolGroups.alternatives.values + EditToolGroups.elsewhere).toSet()
        val missing = titles.filter { R.string::class.java.getField(it).getInt(null) !in placed }
        assertEquals(emptyList<String>(), missing)
    }
}
