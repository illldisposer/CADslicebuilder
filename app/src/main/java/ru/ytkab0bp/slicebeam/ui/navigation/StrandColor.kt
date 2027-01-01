package ru.ytkab0bp.slicebeam.ui.navigation

import kotlin.math.pow
import kotlin.math.roundToInt

/** Keeps a black filament visible on a dark bar and a white one on a light bar. */
internal object StrandColor {
    private const val MIN_CONTRAST = 1.8

    fun visible(color: Int, background: Int): Int {
        val ground = luminance(background)
        val target = if (ground < 0.5) 255 else 0
        for (step in 0..10) {
            val mixed = mix(color, target, step / 10.0)
            val light = luminance(mixed)
            if ((maxOf(light, ground) + 0.05) / (minOf(light, ground) + 0.05) >= MIN_CONTRAST) return mixed
        }
        return mix(color, target, 1.0)
    }

    private fun channel(color: Int, shift: Int) = color shr shift and 255

    private fun mix(color: Int, target: Int, part: Double): Int {
        var result = 0xFF000000.toInt()
        for (shift in listOf(16, 8, 0)) {
            val value = channel(color, shift)
            result = result or ((value + (target - value) * part).roundToInt() shl shift)
        }
        return result
    }

    private fun luminance(color: Int): Double {
        fun linear(shift: Int) = (channel(color, shift) / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }
}
