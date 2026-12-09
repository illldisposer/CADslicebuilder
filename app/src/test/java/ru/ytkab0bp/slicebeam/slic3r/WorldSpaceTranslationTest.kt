package ru.ytkab0bp.slicebeam.slic3r

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldSpaceTranslationTest {
    /**
     * Mirrors Orca's ModelObject: world = instanceLinear * (vertex + volumeOffset) + instanceOffset.
     * moveLocal shifts the volumes and, like ModelObject::translate, shifts a valid cached box by
     * the raw numbers; refreshBounds invalidates the cache.
     */
    private class FakeObject(
        private val linear: Array<DoubleArray>, // rows
        private val instanceOffset: DoubleArray,
        private val canRefresh: Boolean = true,
    ) : WorldSpaceTranslation.Target {
        private val vertices = listOf(
            doubleArrayOf(-10.0, -5.0, 0.0), doubleArrayOf(10.0, 5.0, 20.0),
            doubleArrayOf(-10.0, 5.0, 20.0), doubleArrayOf(10.0, -5.0, 0.0),
        )
        private val volumeOffset = DoubleArray(3)
        private var cache: DoubleArray? = null

        fun trueMin(): DoubleArray {
            val min = DoubleArray(3) { Double.POSITIVE_INFINITY }
            for (v in vertices) {
                val local = DoubleArray(3) { v[it] + volumeOffset[it] }
                for (row in 0..2) {
                    val w = linear[row][0] * local[0] + linear[row][1] * local[1] + linear[row][2] * local[2] + instanceOffset[row]
                    min[row] = minOf(min[row], w)
                }
            }
            return min
        }

        override fun moveLocal(x: Double, y: Double, z: Double) {
            volumeOffset[0] += x; volumeOffset[1] += y; volumeOffset[2] += z
            cache?.let { it[0] += x; it[1] += y; it[2] += z }
        }

        override fun refreshBounds(): Boolean {
            if (canRefresh) cache = null
            return canRefresh
        }

        override fun boundsMin(): DoubleArray = (cache ?: trueMin().also { cache = it }).copyOf()
    }

    private val identity = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))

    private fun assertMovedBy(target: FakeObject, wanted: DoubleArray, action: () -> Unit) {
        val before = target.trueMin()
        action()
        val after = target.trueMin()
        assertArrayEquals(wanted, DoubleArray(3) { after[it] - before[it] }, 1e-9)
        // The cached box the UI reads must agree with the real geometry.
        assertArrayEquals(after, target.boundsMin(), 1e-9)
    }

    @Test fun identityInstanceMovesExactly() {
        val target = FakeObject(identity, doubleArrayOf(100.0, 100.0, 0.0))
        assertMovedBy(target, doubleArrayOf(3.0, -4.0, 5.0)) { WorldSpaceTranslation.translate(target, 3.0, -4.0, 5.0) }
    }

    @Test fun scaledInstanceFromThreeMfMovesByWorldDelta() {
        val scaled = arrayOf(doubleArrayOf(0.6, 0.0, 0.0), doubleArrayOf(0.0, 0.6, 0.0), doubleArrayOf(0.0, 0.0, 0.6))
        val target = FakeObject(scaled, doubleArrayOf(128.0, 128.0, 0.0))
        assertMovedBy(target, doubleArrayOf(0.0, 0.0, 7.5)) { WorldSpaceTranslation.translate(target, 0.0, 0.0, 7.5) }
    }

    @Test fun rotatedInstanceDropsStraightOntoBed() {
        // 90 degrees around X (Y-up export laid on its side in Bambu Studio).
        val rotated = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -1.0), doubleArrayOf(0.0, 1.0, 0.0))
        val target = FakeObject(rotated, doubleArrayOf(50.0, 60.0, 4.0))
        val lift = -target.trueMin()[2]
        assertMovedBy(target, doubleArrayOf(0.0, 0.0, lift)) { WorldSpaceTranslation.translate(target, 0.0, 0.0, lift) }
        assertTrue(kotlin.math.abs(target.trueMin()[2]) < 1e-9)
    }

    @Test fun rotatedAndScaledInstanceCentresInXY() {
        val c = kotlin.math.cos(0.7); val s = kotlin.math.sin(0.7)
        val linear = arrayOf(doubleArrayOf(1.3 * c, -1.3 * s, 0.0), doubleArrayOf(1.3 * s, 1.3 * c, 0.0), doubleArrayOf(0.0, 0.0, 1.3))
        val target = FakeObject(linear, doubleArrayOf(10.0, 20.0, 0.0))
        assertMovedBy(target, doubleArrayOf(-42.0, 17.25, 0.0)) { WorldSpaceTranslation.translate(target, -42.0, 17.25, 0.0) }
    }

    @Test fun objectWithoutPrintablePartKeepsPlainMove() {
        val target = FakeObject(identity, DoubleArray(3), canRefresh = false)
        assertMovedBy(target, doubleArrayOf(1.0, 2.0, 3.0)) { WorldSpaceTranslation.translate(target, 1.0, 2.0, 3.0) }
    }

    @Test fun degenerateTransformIsRejected() {
        val flat = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 0.0))
        assertNull(WorldSpaceTranslation.solve(flat, doubleArrayOf(1.0, 1.0, 1.0)))
    }
}
