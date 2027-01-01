package ru.ytkab0bp.slicebeam.navigation

/** The main screens. Filament slots are a step of the workspace, their values open from there. */
object MobileNavigationPolicy {
    const val PREVIEW_SLOT = 0
    const val PRINT_SLOT = 2
    const val FILAMENT_SLOT = 3
    const val PRINTER_SLOT = 4
    const val APP_SLOT = 5

    private val destinations = listOf(
        PREVIEW_SLOT,
        PRINT_SLOT,
        PRINTER_SLOT,
        APP_SLOT,
    )

    @JvmStatic
    fun destinations(): List<Int> = destinations

    @JvmStatic
    fun isDestination(slot: Int): Boolean = slot in destinations

    /** A filament slot is opened from the workspace, so that stays highlighted. */
    @JvmStatic
    fun selectedDestination(slot: Int): Int = if (slot == FILAMENT_SLOT) PREVIEW_SLOT else slot
}
