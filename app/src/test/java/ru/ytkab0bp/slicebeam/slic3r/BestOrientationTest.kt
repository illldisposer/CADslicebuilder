package ru.ytkab0bp.slicebeam.slic3r

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BestOrientationTest {
    private fun times(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { a[i / 3 * 3 + it] * b[it * 3 + i % 3] } }

    /** The way the engine puts the three angles together. */
    private fun engine(v: DoubleArray): DoubleArray {
        val (x, y, z) = v
        return times(times(
            doubleArrayOf(1.0, 0.0, 0.0, 0.0, cos(x), -sin(x), 0.0, sin(x), cos(x)),
            doubleArrayOf(cos(y), 0.0, sin(y), 0.0, 1.0, 0.0, -sin(y), 0.0, cos(y))),
            doubleArrayOf(cos(z), -sin(z), 0.0, sin(z), cos(z), 0.0, 0.0, 0.0, 1.0))
    }

    @Test fun `angles give the same turn back`() {
        val downs = listOf(
            doubleArrayOf(0.0, 0.0, -1.0), doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(-1.0, 0.0, 0.0),
            doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, -1.0, 0.0), doubleArrayOf(0.6, 0.0, 0.8), doubleArrayOf(-0.48, 0.64, -0.6),
        )
        for (down in downs) {
            val r = OrientationSearch.upright(down)
            assertArrayEquals(doubleArrayOf(0.0, 0.0, -1.0), DoubleArray(3) { row -> (0..2).sumOf { r[row * 3 + it] * down[it] } }, 1e-9)
            assertArrayEquals(r, engine(BestOrientation.angles(r)), 1e-7)
        }
        for (a in -3..3) for (b in -3..3) for (c in -3..3) {
            val r = engine(doubleArrayOf(a * 1.0, b * 0.9, c * 0.8))
            assertArrayEquals(r, engine(BestOrientation.angles(r)), 1e-7)
        }
    }

    @Test fun `placements with scale keep their turn`() {
        val r = engine(doubleArrayOf(0.3, 0.4, 0.5))
        val matrix = Affine(DoubleArray(12) { if (it % 4 == 3) 7.0 else r[it / 4 * 3 + it % 4] * 2.5 })
        assertArrayEquals(r, BestOrientation.rotationOf(matrix)!!, 1e-9)
        assertNull(BestOrientation.rotationOf(Affine(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0))))
    }

    @Test fun `moves only as far as needed`() {
        assertEquals(0.0, BestOrientation.shift(50.0, 100.0, 0.0, 256.0, 5.0, false), 1e-9)
        assertEquals(15.0, BestOrientation.shift(-10.0, 100.0, 0.0, 256.0, 5.0, false), 1e-9)
        assertEquals(-49.0, BestOrientation.shift(200.0, 300.0, 0.0, 256.0, 5.0, false), 1e-9)
        // No room for a brim on both sides: the middle.
        assertEquals(-47.0, BestOrientation.shift(50.0, 300.0, 0.0, 256.0, 5.0, false), 1e-9)
        assertEquals(53.0, BestOrientation.shift(50.0, 100.0, 0.0, 256.0, 5.0, true), 1e-9)
    }
}
