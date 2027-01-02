package ru.ytkab0bp.slicebeam.slic3r

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrientationSearchTest {
    private val plate = OrientationSearch.Volume(256.0, 256.0, 256.0)

    private fun box(x: Double, y: Double, z: Double, w: Double, d: Double, h: Double): FloatArray {
        val c = Array(8) { i -> doubleArrayOf(x + w * (i and 1), y + d * (i shr 1 and 1), z + h * (i shr 2 and 1)) }
        val f = intArrayOf(0, 2, 1, 1, 2, 3, 4, 5, 6, 5, 7, 6, 0, 1, 4, 1, 5, 4, 2, 6, 3, 3, 6, 7, 0, 4, 2, 2, 4, 6, 1, 3, 5, 3, 7, 5)
        return FloatArray(108) { c[f[it / 3]][it % 3].toFloat() }
    }

    private fun turn(mesh: FloatArray, r: DoubleArray) = FloatArray(mesh.size) { i ->
        val p = i / 3 * 3
        val row = i % 3 * 3
        (r[row] * mesh[p] + r[row + 1] * mesh[p + 1] + r[row + 2] * mesh[p + 2]).toFloat()
    }

    private fun tilt(a: Double, b: Double) = doubleArrayOf(
        cos(b), sin(a) * sin(b), cos(a) * sin(b), 0.0, cos(a), -sin(a), -sin(b), sin(a) * cos(b), cos(a) * cos(b),
    )

    private fun stl(name: String): FloatArray {
        val file = listOf("src/main/assets/models/$name", "app/src/main/assets/models/$name").map(::File).first(File::isFile)
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(data.getInt(80) * 9) { data.getFloat(84 + it / 9 * 50 + 12 + it % 9 * 4) }
    }

    private fun proper(r: DoubleArray) {
        for (i in 0..2) for (j in 0..2) {
            assertEquals(if (i == j) 1.0 else 0.0, (0..2).sumOf { r[i * 3 + it] * r[j * 3 + it] }, 1e-9)
        }
        assertEquals(1.0, r[0] * (r[4] * r[8] - r[5] * r[7]) - r[1] * (r[3] * r[8] - r[5] * r[6]) + r[2] * (r[3] * r[7] - r[4] * r[6]), 1e-9)
    }

    @Test fun `support below a table top is counted once`() {
        // 40 x 40 top, 5 thick, on a 10 x 10 leg of 20 mm that touches it from below.
        val table = box(0.0, 0.0, 20.0, 40.0, 40.0, 5.0) + box(15.0, 15.0, 0.0, 10.0, 10.0, 20.0)
        val print = OrientationSearch.Print(supportDensity = 0.2)
        val cost = OrientationSearch(table, plate, print).cost(OrientationSearch.upright(doubleArrayOf(0.0, 0.0, -1.0)))
        assertEquals((1600 - 100) * (20 * 0.2 + 0.4), cost.support, 150.0)
    }

    @Test fun `turns a table upside down`() {
        val table = box(0.0, 0.0, 20.0, 40.0, 40.0, 5.0) + box(15.0, 15.0, 0.0, 10.0, 10.0, 20.0)
        val pose = OrientationSearch(table, plate).best()!!
        proper(pose.rotation)
        assertEquals(0.0, pose.cost.support, 0.01)
        assertEquals(-1.0, pose.rotation[8], 1e-6)
    }

    @Test fun `support stands on the object below it`() {
        // A clamp: the upper jaw hangs 10 mm over the lower one.
        val clamp = box(0.0, 0.0, 0.0, 40.0, 20.0, 5.0) + box(0.0, 0.0, 15.0, 40.0, 20.0, 5.0) + box(0.0, 0.0, 5.0, 5.0, 20.0, 10.0)
        val search = OrientationSearch(clamp, plate, OrientationSearch.Print(supportDensity = 0.2))
        assertEquals(700 * 2.4, search.cost(OrientationSearch.upright(doubleArrayOf(0.0, 0.0, -1.0))).support, 120.0)
        assertEquals(0.0, search.best()!!.cost.support, 0.01)
    }

    @Test fun `leaves a good pose alone`() {
        for (mesh in listOf(box(0.0, 0.0, 0.0, 20.0, 20.0, 20.0), box(5.0, 5.0, 3.0, 80.0, 30.0, 10.0))) {
            val pose = OrientationSearch(mesh, plate).best()!!
            assertEquals(3.0, pose.rotation[0] + pose.rotation[4] + pose.rotation[8], 1e-9)
        }
    }

    @Test fun `lays tilted parts flat`() {
        val bar = turn(box(0.0, 0.0, 0.0, 80.0, 30.0, 10.0), tilt(0.7, 0.4))
        val pose = OrientationSearch(bar, plate).best()!!
        proper(pose.rotation)
        assertEquals(10.0, pose.size[2], 0.05)
    }

    @Test fun `a mirrored mesh gives the same pose`() {
        val table = box(0.0, 0.0, 20.0, 40.0, 40.0, 5.0) + box(15.0, 15.0, 0.0, 10.0, 10.0, 20.0)
        val inside = FloatArray(table.size) { table[it / 9 * 9 + (2 - it % 9 / 3) * 3 + it % 3] }
        assertEquals(-1.0, OrientationSearch(inside, plate).best()!!.rotation[8], 1e-6)
    }

    @Test fun `height of the printer rules out standing upright`() {
        // Standing needs no support, but 120 mm do not go into 100 mm.
        val low = OrientationSearch.Volume(200.0, 200.0, 100.0)
        val mushroom = box(0.0, 0.0, 0.0, 30.0, 30.0, 3.0) + box(10.0, 10.0, 3.0, 10.0, 10.0, 117.0)
        val pose = OrientationSearch(mushroom, low).best()!!
        assertTrue(pose.fits)
        assertTrue(pose.size[2] <= 100.001)
    }

    @Test fun `turns a long part into the corner to corner`() {
        val small = OrientationSearch.Volume(180.0, 180.0, 180.0)
        val pose = OrientationSearch(box(0.0, 0.0, 0.0, 230.0, 10.0, 8.0), small).best()!!
        assertTrue(pose.fits)
        proper(pose.rotation)
        assertEquals(8.0, pose.size[2], 0.01)
        assertTrue(pose.size[0] <= 180 && pose.size[1] <= 180)
        // Only through the room diagonal.
        val long = OrientationSearch(box(0.0, 0.0, 0.0, 285.0, 4.0, 4.0), small).best()!!
        assertTrue(long.fits)
        assertTrue(long.size.take(3).all { it <= 180.01 })
    }

    @Test fun `says when nothing fits`() {
        assertFalse(OrientationSearch(box(0.0, 0.0, 0.0, 400.0, 300.0, 300.0), plate).best()!!.fits)
    }

    @Test fun `round plate`() {
        val round = OrientationSearch.Volume(200.0, 200.0, 50.0, round = true)
        assertFalse(OrientationSearch(box(0.0, 0.0, 0.0, 180.0, 180.0, 60.0), round).best()!!.fits)
        assertTrue(OrientationSearch(box(0.0, 0.0, 0.0, 130.0, 130.0, 20.0), round).best()!!.fits)
    }

    @Test fun `a rod lies down`() {
        val rod = FloatArray(24 * 4 * 9) { 0f }.also { out ->
            var at = 0
            fun put(vararg v: Double) = v.forEach { out[at++] = it.toFloat() }
            for (i in 0 until 24) {
                val a = i * Math.PI / 12; val b = (i + 1) * Math.PI / 12
                val ax = 5 * cos(a); val ay = 5 * sin(a); val bx = 5 * cos(b); val by = 5 * sin(b)
                put(0.0, 0.0, 0.0, bx, by, 0.0, ax, ay, 0.0)
                put(0.0, 0.0, 150.0, ax, ay, 150.0, bx, by, 150.0)
                put(ax, ay, 0.0, bx, by, 0.0, bx, by, 150.0)
                put(ax, ay, 0.0, bx, by, 150.0, ax, ay, 150.0)
            }
        }
        assertEquals(10.0, OrientationSearch(rod, plate).best()!!.size[2], 0.2)
    }

    @Test fun `real models`() {
        for (name in listOf("3dbenchy.stl", "Stanford_Bunny.stl", "Voron_Design_Cube_v7.stl", "ksr_fdmtest_v4.stl", "calicat.stl", "cone.stl", "pyramid.stl", "fox.stl")) {
            val mesh = stl(name)
            for (start in listOf(tilt(0.0, 0.0), tilt(1.1, 0.6), tilt(Math.PI, 0.0))) {
                val turned = turn(mesh, start)
                val begin = System.nanoTime()
                val search = OrientationSearch(turned, plate)
                val pose = search.best()!!
                val ms = (System.nanoTime() - begin) / 1_000_000
                proper(pose.rotation)
                // Where the lower side of the original model ended up.
                val up = (0..2).sumOf { pose.rotation[6 + it] * start[it * 3 + 2] }
                val own = search.cost(OrientationSearch.upright(doubleArrayOf(-start[2], -start[5], -start[8])))
                println("ORIENT $name ${ms}ms up=%.2f size=%.0fx%.0fx%.0f best=%.0f (s%.0f b%.0f r%.0f) original=%.0f (s%.0f b%.0f r%.0f)".format(
                    up, pose.size[0], pose.size[1], pose.size[2], pose.cost.total, pose.cost.support, pose.cost.brim, pose.cost.risk, own.total, own.support, own.brim, own.risk))
                assertTrue(name, pose.fits)
                assertTrue(name, pose.cost.total <= own.total * 1.04 + 2)
            }
        }
    }
}
