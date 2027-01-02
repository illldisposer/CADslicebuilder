package ru.ytkab0bp.slicebeam.slic3r

/** Colours for supports and their contact layers that stand out from every filament of the print. */
internal object SupportPreviewColors {
    private val CANDIDATES = intArrayOf(0x00FF00, 0xFF2BD6, 0x00C8FF, 0xFF8A00, 0xFFEB00, 0x7A4DFF)
    private const val CLEARLY_DIFFERENT = 210.0

    /** First the support itself, then its contact layers; 0xRRGGBB. */
    fun pick(filaments: IntArray): IntArray {
        val support = choose(filaments, CANDIDATES.toList())
        return intArrayOf(support, choose(filaments + support, CANDIDATES.filter { it != support }))
    }

    private fun choose(taken: IntArray, from: List<Int>): Int {
        fun gap(color: Int) = taken.minOfOrNull { distance(it, color) } ?: Double.MAX_VALUE
        return from.firstOrNull { gap(it) >= CLEARLY_DIFFERENT } ?: from.maxBy(::gap)
    }

    /** Weighted the way the eye tells colours apart. */
    fun distance(a: Int, b: Int): Double {
        val r1 = a shr 16 and 255; val r2 = b shr 16 and 255
        val red = (r1 + r2) / 2.0
        val dr = (r1 - r2).toDouble()
        val dg = ((a shr 8 and 255) - (b shr 8 and 255)).toDouble()
        val db = ((a and 255) - (b and 255)).toDouble()
        return Math.sqrt((2 + red / 256) * dr * dr + 4 * dg * dg + (2 + (255 - red) / 256) * db * db)
    }
}
