package ru.ytkab0bp.slicebeam.slic3r

/** Drawing the supports apart loads the sliced file a second time. */
internal object SupportPreviewPolicy {
    private const val RESERVE = 400L * 1024 * 1024
    private const val MEMORY_PER_GCODE_BYTE = 8

    fun fits(gcodeBytes: Long, availableBytes: Long): Boolean =
        availableBytes - RESERVE > gcodeBytes.coerceAtLeast(0) * MEMORY_PER_GCODE_BYTE
}
