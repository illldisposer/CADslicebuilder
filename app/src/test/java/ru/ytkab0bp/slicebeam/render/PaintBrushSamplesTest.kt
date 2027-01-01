package ru.ytkab0bp.slicebeam.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class PaintBrushSamplesTest {
    private val hit = doubleArrayOf(10.0, 0.0, 30.0)

    @Test fun raysStayInsideTheBrush() {
        for (eye in listOf(doubleArrayOf(10.0, -500.0, 30.0), doubleArrayOf(200.0, -300.0, 400.0), doubleArrayOf(10.0, 0.0, 900.0))) {
            val rays = PaintBrushSamples.around(hit, eye, 5.0)
            assertEquals(16, rays.size)
            for (ray in rays) {
                // Distance of the brush centre from the ray.
                val w = DoubleArray(3) { hit[it] - ray.origin[it] }
                val along = (0..2).sumOf { w[it] * ray.direction[it] }
                val off = sqrt((0..2).sumOf { val d = w[it] - ray.direction[it] * along; d * d })
                assertTrue("$off", off < 5.0 && off > 2.0)
            }
        }
        assertTrue(PaintBrushSamples.around(hit, hit, 5.0).isEmpty())
    }

    @Test fun surfacesFarBehindAreLeftAlone() {
        val ray = PaintBrushSamples.around(hit, doubleArrayOf(10.0, -500.0, 30.0), 5.0).first()
        assertTrue(ray.reaches(doubleArrayOf(13.0, 2.0, 30.0), hit, 5.0, ball = false))
        assertFalse(ray.reaches(doubleArrayOf(13.0, 9.0, 30.0), hit, 5.0, ball = false))
        assertTrue(ray.reaches(doubleArrayOf(14.0, 2.0, 30.0), hit, 5.0, ball = true))
        assertFalse(ray.reaches(doubleArrayOf(14.0, 4.0, 30.0), hit, 5.0, ball = true))
    }
}
