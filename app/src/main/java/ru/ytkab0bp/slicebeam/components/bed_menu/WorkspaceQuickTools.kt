package ru.ytkab0bp.slicebeam.components.bed_menu

import androidx.compose.runtime.mutableStateOf
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.fragment.BedFragment

/**
 * CADslicebuilder: actions of the fixed quick toolbar above the build plate.
 *
 * The toolbar owns no editing logic. It reuses the handlers and the selection-dependent
 * enabled state of the existing Model and Edit menus, so both entry points behave the same.
 */
internal class WorkspaceQuickTools(private val fragment: BedFragment) {
    val actions = mutableStateOf<List<BedComposeMenuAction>>(emptyList())
    private val transformItems = createTransformMenuItems(fragment, ::refresh)
    private val modelItems = ModelMenuItems(fragment, ::refresh)

    /** Call when the selection or the object list changed. */
    fun invalidate() {
        transformItems.invalidateSelectionState()
        modelItems.invalidateSelectionState()
        refresh()
    }

    fun refresh() {
        val available = HashMap<Int, BedComposeMenuAction>()
        for (action in transformItems.createItems()) available[action.titleRes] = action
        for (action in modelItems.createItems()) available[action.titleRes] = action
        val next = ArrayList<BedComposeMenuAction>()
        for (titleRes in ORDER) {
            if (titleRes == R.string.PrimitiveMenu) {
                next.add(
                    BedComposeMenuAction(
                        R.string.PrimitiveMenu,
                        R.drawable.deployed_code_24,
                        { showPrimitiveShapeDialog(fragment) },
                    ),
                )
            } else {
                val action = available[titleRes]
                if (action != null) next.add(action)
            }
        }
        actions.value = next
    }

    companion object {
        /** Eight tools fit a 320 dp wide phone without scrolling. */
        private val ORDER = listOf(
            R.string.MenuToolbarMove,
            R.string.MenuToolbarRotate,
            R.string.MenuTransformScale,
            R.string.MenuTransformCut,
            R.string.ModelMenuBoolean,
            R.string.PrimitiveMenu,
            R.string.ModelMenuDrill,
            R.string.ModelUndo,
        )

        /** One-word caption that fits under the icon; the full title stays the accessibility label. */
        fun shortLabel(titleRes: Int): Int = when (titleRes) {
            R.string.MenuToolbarMove -> R.string.QuickToolMove
            R.string.MenuToolbarRotate -> R.string.QuickToolRotate
            R.string.MenuTransformScale -> R.string.QuickToolScale
            R.string.MenuTransformCut -> R.string.QuickToolCut
            R.string.ModelMenuBoolean -> R.string.QuickToolBoolean
            R.string.PrimitiveMenu -> R.string.QuickToolShape
            R.string.ModelMenuDrill -> R.string.QuickToolDrill
            R.string.ModelUndo -> R.string.QuickToolUndo
            else -> titleRes
        }
    }
}
