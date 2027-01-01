package ru.ytkab0bp.slicebeam.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Points inside the round brush, seen from the viewer. */
internal object PaintBrushSamples {
    class Ray(val origin: DoubleArray, val direction: DoubleArray) {
        /** False for a surface far in front of or behind the painted one, or outside the ball brush. */
        fun reaches(seen: DoubleArray, hit: DoubleArray, radius: Double, ball: Boolean): Boolean {
            val x = seen[0] - hit[0]; val y = seen[1] - hit[1]; val z = seen[2] - hit[2]
            return if (ball) x * x + y * y + z * z < radius * radius
            else abs(x * direction[0] + y * direction[1] + z * direction[2]) <= radius
        }
    }

    private const val AROUND = 8
    private val RINGS = doubleArrayOf(0.9, 0.45)

    fun around(hit: DoubleArray, eye: DoubleArray, radius: Double): List<Ray> {
        val d = DoubleArray(3) { hit[it] - eye[it] }
        val length = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
        if (length < 1e-9) return emptyList()
        for (i in 0..2) d[i] /= length
        // Two directions across the view.
        val axis = if (abs(d[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)
        val u = cross(d, axis)
        val l = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2])
        for (i in 0..2) u[i] /= l
        val v = cross(d, u)
        return RINGS.flatMap { ring ->
            (0 until AROUND).map { step ->
                val angle = 2 * PI * step / AROUND
                val a = cos(angle) * ring * radius
                val b = sin(angle) * ring * radius
                Ray(DoubleArray(3) { eye[it] + u[it] * a + v[it] * b }, d.copyOf())
            }
        }
    }

    private fun cross(a: DoubleArray, b: DoubleArray) =
        doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
}
