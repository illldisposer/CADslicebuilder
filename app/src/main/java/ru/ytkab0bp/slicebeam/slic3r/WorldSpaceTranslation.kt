package ru.ytkab0bp.slicebeam.slic3r

import kotlin.math.abs
import kotlin.math.max

/**
 * Moves one object by a world-space delta.
 *
 * The native object move shifts the object's volumes in object space. Imported 3MF projects
 * (Bambu Studio, MakerWorld, OrcaSlicer) often keep a rotation or scale on the instance, so the
 * same numbers move the part by a different world vector, and the native bounding-box cache is
 * shifted by the unconverted numbers. Every caller computes its delta from world bounding boxes
 * (centre, drop onto bed, scale, drag, align), so the move is measured and, if needed,
 * corrected to land exactly on the requested world delta. Plain STL objects need no correction.
 */
internal object WorldSpaceTranslation {
    /** Native operations for one object. */
    interface Target {
        /** Native object-space move of all volumes. */
        fun moveLocal(x: Double, y: Double, z: Double)

        /** Recomputes the native bounding box from geometry; false when the object has no printable part. */
        fun refreshBounds(): Boolean

        /** World-space minimum corner (x, y, z) of the object's exact bounding box. */
        fun boundsMin(): DoubleArray
    }

    /** Probe length along each object axis while measuring the instance transform. */
    private const val PROBE_MM = 10.0

    fun translate(target: Target, x: Double, y: Double, z: Double) {
        if (x == 0.0 && y == 0.0 && z == 0.0) return
        if (!target.refreshBounds()) {
            // Nothing measurable: keep the plain native move.
            target.moveLocal(x, y, z)
            return
        }
        val wanted = doubleArrayOf(x, y, z)
        val start = target.boundsMin()
        target.moveLocal(x, y, z)
        target.refreshBounds()
        var current = target.boundsMin()
        if (matches(difference(current, start), wanted)) return

        // columns[axis] = world movement for one millimetre along that object axis.
        val columns = Array(3) { DoubleArray(3) }
        for (axis in 0..2) {
            target.moveLocal(
                if (axis == 0) PROBE_MM else 0.0,
                if (axis == 1) PROBE_MM else 0.0,
                if (axis == 2) PROBE_MM else 0.0,
            )
            target.refreshBounds()
            val next = target.boundsMin()
            for (row in 0..2) columns[axis][row] = (next[row] - current[row]) / PROBE_MM
            current = next
        }
        // Applied so far in object space: the requested numbers plus one probe per axis.
        val local = solve(columns, wanted)
        if (local == null) {
            target.moveLocal(-PROBE_MM, -PROBE_MM, -PROBE_MM)
        } else {
            target.moveLocal(local[0] - x - PROBE_MM, local[1] - y - PROBE_MM, local[2] - z - PROBE_MM)
        }
        target.refreshBounds()
    }

    internal fun matches(actual: DoubleArray, wanted: DoubleArray): Boolean =
        (0..2).all { abs(actual[it] - wanted[it]) <= 1e-6 + 1e-9 * abs(wanted[it]) }

    private fun difference(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])

    /** Solves columns * result = wanted (Cramer's rule); null for a degenerate transform. */
    internal fun solve(columns: Array<DoubleArray>, wanted: DoubleArray): DoubleArray? {
        val (a, b, c) = columns
        val det = determinant(a, b, c)
        val scale = max(norm(a) * norm(b) * norm(c), 1e-300)
        if (!det.isFinite() || abs(det) <= 1e-9 * scale) return null
        val result = doubleArrayOf(
            determinant(wanted, b, c) / det,
            determinant(a, wanted, c) / det,
            determinant(a, b, wanted) / det,
        )
        return result.takeIf { values -> values.all { it.isFinite() } }
    }

    private fun determinant(a: DoubleArray, b: DoubleArray, c: DoubleArray): Double =
        a[0] * (b[1] * c[2] - b[2] * c[1]) -
            b[0] * (a[1] * c[2] - a[2] * c[1]) +
            c[0] * (a[1] * b[2] - a[2] * b[1])

    private fun norm(v: DoubleArray) = kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
}
