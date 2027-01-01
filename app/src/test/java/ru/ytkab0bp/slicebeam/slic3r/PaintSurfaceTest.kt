package ru.ytkab0bp.slicebeam.slic3r

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PaintSurfaceTest {
    /** Box 40 x 30 x 80 from 12 triangles: every face is much larger than the brush. */
    private val box: FloatArray = run {
        val x = 40f; val y = 30f; val z = 80f
        fun v(i: Int) = floatArrayOf(if (i and 1 != 0) x else 0f, if (i and 2 != 0) y else 0f, if (i and 4 != 0) z else 0f)
        val faces = arrayOf(
            intArrayOf(0, 1, 5, 4), intArrayOf(3, 2, 6, 7), intArrayOf(2, 0, 4, 6), intArrayOf(1, 3, 7, 5), intArrayOf(2, 3, 1, 0), intArrayOf(4, 5, 7, 6),
        )
        faces.flatMap { f -> listOf(f[0], f[1], f[2], f[0], f[2], f[3]) }.flatMap { v(it).toList() }.toFloatArray()
    }

    private fun corner(facet: Int, k: Int) = DoubleArray(3) { box[facet * 9 + k * 3 + it].toDouble() }
    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun minus(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] - b[it] }

    /** Stands in for the engine: nearest triangle along the ray, in part coordinates. */
    private fun raycast(start: DoubleArray, direction: DoubleArray): DoubleArray? {
        var best: DoubleArray? = null
        var near = Double.MAX_VALUE
        for (facet in 0 until box.size / 9) {
            val a = corner(facet, 0)
            val e1 = minus(corner(facet, 1), a)
            val e2 = minus(corner(facet, 2), a)
            val p = cross(direction, e2)
            val det = dot(e1, p)
            if (abs(det) < 1e-12) continue
            val s = minus(start, a)
            val u = dot(s, p) / det
            val q = cross(s, e1)
            val v = dot(direction, q) / det
            val t = dot(e2, q) / det
            if (u < -1e-9 || v < -1e-9 || u + v > 1 + 1e-9 || t < 0 || t >= near) continue
            near = t
            best = doubleArrayOf(facet.toDouble(), start[0] + direction[0] * t, start[1] + direction[1] * t, start[2] + direction[2] * t)
        }
        return best
    }

    private fun turned(x: Double, y: Double, z: Double, sx: Double = 1.0, sz: Double = 1.0): Affine {
        val a = 0.6; val b = 0.4
        val rz = Affine(doubleArrayOf(cos(a), -sin(a), 0.0, x, sin(a), cos(a), 0.0, y, 0.0, 0.0, 1.0, z))
        val rx = Affine(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, cos(b), -sin(b), 0.0, 0.0, sin(b), cos(b), 0.0))
        return rz * rx * Affine(doubleArrayOf(sx, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, sz, 0.0))
    }

    private fun worldNormal(world: Affine, facet: Int): DoubleArray {
        val p = Array(3) { world.point(corner(facet, it)) }
        val n = cross(minus(p[1], p[0]), minus(p[2], p[0]))
        val l = sqrt(dot(n, n))
        return DoubleArray(3) { n[it] / l }
    }

    private val eye = doubleArrayOf(0.0, -500.0, 200.0)

    @Test fun everySpotOfALargeFaceFindsItsOwnTriangle() {
        for (world in listOf(Affine.IDENTITY, turned(120.0, 90.0, 10.0), turned(5.0, 200.0, 3.0, 2.5, 0.4))) {
            val surface = PaintSurface(listOf(world))
            // Front face, both of its triangles, close to every edge.
            for (ix in 1..39 step 2) for (iz in 1..79 step 3) {
                val local = doubleArrayOf(ix.toDouble(), 0.0, iz.toDouble())
                val facet = if (iz / 80.0 < ix / 40.0) 0 else 1
                val hit = world.point(local)
                val target = surface.find(hit, worldNormal(world, 0), eye, ::raycast)!!
                if (abs(iz / 80.0 - ix / 40.0) > 1e-6) assertEquals("$ix $iz", facet, target.facet)
                assertEquals(hit[0], target.hit[0], 1e-9)
                assertEquals(eye[1], target.camera[1], 1e-6)
            }
        }
    }

    @Test fun nearestCentreIsOftenTheWrongTriangle() {
        // Why the start triangle has to come from the app: next to the upper edge a side face is closer.
        val hit = doubleArrayOf(37.0, 0.0, 78.0)
        val nearest = (0 until 12).minByOrNull { f -> DoubleArray(3) { k -> (0..2).sumOf { corner(f, it)[k] } / 3 - hit[k] }.let { dot(it, it) } }!!
        val right = PaintSurface(listOf(Affine.IDENTITY)).find(hit, doubleArrayOf(0.0, -1.0, 0.0), eye, ::raycast)!!.facet
        assertTrue(right == 0 || right == 1)
        assertFalse(nearest == right)
    }

    @Test fun aCopyPaintsTheSharedPart() {
        val first = turned(10.0, 10.0, 0.0)
        val second = turned(150.0, 60.0, 0.0)
        val surface = PaintSurface(listOf(first, second))
        val local = doubleArrayOf(30.0, 0.0, 12.0)
        val target = surface.find(second.point(local), worldNormal(second, 0), eye, ::raycast)!!
        val expected = first.point(local)
        for (i in 0..2) assertEquals(expected[i], target.hit[i], 1e-6)
        assertEquals(0, target.facet)
    }

    @Test fun anotherPartOfTheGroupIsNotPainted() {
        val surface = PaintSurface(listOf(Affine.IDENTITY))
        assertNull(surface.find(doubleArrayOf(10.0, -4.0, 20.0), doubleArrayOf(0.0, -1.0, 0.0), eye, ::raycast))
    }

    private val config = """<?xml version="1.0"?>
 <object id="1" instances_count="2">
  <metadata type="object" key="name" value="Katze"/>
  <volume firstid="0" lastid="11">
   <metadata type="volume" key="volume_type" value="normal_part"/>
   <metadata type="volume" key="matrix" value="1 0 0 5 0 1 0 6 0 0 1 7 0 0 0 1"/>
  </volume>
  <volume firstid="12" lastid="23">
   <metadata type="volume" key="volume_type" value="negative_part"/>
   <metadata type="volume" key="matrix" value="9 0 0 5 0 9 0 6 0 0 9 7 0 0 0 1"/>
  </volume>
 </object>
 <object id="3" instances_count="1">
  <volume firstid="0" lastid="11">
   <metadata type="volume" key="volume_type" value="normal_part"/>
   <metadata type="volume" key="matrix" value="1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1"/>
  </volume>
 </object>"""

    @Test fun readsThePlacementFromTheProjectExport() {
        val places = PaintExport.places(
            """<vertex x="1" y="2" z="3"/>
              <item objectid="1" transform="0 1 0 -1 0 0 0 0 1 100 50 0" printable="1"/>
              <item objectid="2" transform="1 0 0 0 1 0 0 0 1 10 20 30" printable="1"/>
              <item objectid="3" transform="1 0 0 0 1 0 0 0 1 1 1 1" printable="0"/>""".byteInputStream())
        val export = PaintExport.parse(config.byteInputStream(), places)
        assertEquals(listOf(2, 1), export.objects.map { it.parts.size })
        assertEquals(listOf(2, 1), export.objects.map { it.copies.size })
        assertEquals(listOf(true, false), export.objects[0].parts.map { it.printed })
        // Turned by 90 degrees: x becomes y.
        val p = (export.objects[0].copies[0] * export.objects[0].parts[0].matrix).point(1.0, 0.0, 0.0)
        assertEquals(94.0, p[0], 1e-9); assertEquals(56.0, p[1], 1e-9); assertEquals(7.0, p[2], 1e-9)
        assertEquals(1.0, export.objects[1].copies[0][0, 3], 1e-9)
        assertNull(Affine.fromItem("1 2 3"))
        assertNull(Affine.fromRows("x"))
    }

    @Test fun touchedPartOfAGroupIsFound() {
        // Two boxes side by side, 0.1 mm apart.
        val places = listOf(Affine.IDENTITY, Affine(doubleArrayOf(1.0, 0.0, 0.0, 40.1, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)))
        val parts = places.map { PaintSurface(listOf(it)) }
        fun part(x: Double, y: Double, nx: Double, ny: Double) = PaintSurface.nearest(parts.indices, {
            parts[it].find(doubleArrayOf(x, y, 20.0), doubleArrayOf(nx, ny, 0.0), eye, ::raycast)
        }) { index, target -> index to target.facet }
        assertEquals(0 to 1, part(20.0, 0.0, 0.0, -1.0)?.let { it.first to (if (it.second < 2) 1 else 0) })
        assertEquals(1, part(60.1, 0.0, 0.0, -1.0)?.first)
        // In the gap both sides are within reach; the face under the finger wins.
        assertEquals(0, part(40.0, 15.0, 1.0, 0.0)?.first)
        assertEquals(1, part(40.1, 15.0, -1.0, 0.0)?.first)
        assertNull(part(20.0, -5.0, 0.0, -1.0))
    }

    @Test fun undoKnowsTheChangedParts() {
        val strokes = PaintStrokes(limit = 3)
        strokes.finished(listOf(0, 2))
        strokes.finished(emptyList())
        strokes.finished(listOf(1))
        assertEquals(listOf(1), strokes.next)
        strokes.undo()
        assertEquals(listOf(0, 2), strokes.next)
        assertEquals(listOf(1), strokes.nextRedo)
        strokes.redo()
        assertEquals(listOf(1), strokes.next)
        strokes.undo()
        strokes.finished(listOf(4))
        assertNull(strokes.nextRedo)
        repeat(5) { strokes.finished(listOf(it)) }
        repeat(3) { strokes.undo() }
        assertNull(strokes.next)
    }

    @Test fun fingerprintIgnoresTheOrderButNotTheShape() {
        val turned = box.copyOfRange(9, box.size) + box.copyOfRange(0, 9)
        assertEquals(PaintStrokes.fingerprint(box), PaintStrokes.fingerprint(turned))
        assertFalse(PaintStrokes.fingerprint(box) == PaintStrokes.fingerprint(box.copyOfRange(9, box.size)))
        assertFalse(PaintStrokes.fingerprint(box) == PaintStrokes.fingerprint(box.copyOf().also { it[4] += 0.5f }))
    }

    @Test fun inverseLeadsBack() {
        val world = turned(12.0, -7.0, 3.0, -1.5, 0.3)
        val p = doubleArrayOf(3.0, 4.0, 5.0)
        val back = world.inverse()!!.point(world.point(p))
        for (i in 0..2) assertEquals(p[i], back[i], 1e-9)
        assertNull(Affine(DoubleArray(12)).inverse())
    }

    @Test fun heightBandCoversOnlyItsStrip() {
        val surface = PaintSurface(listOf(Affine.IDENTITY))
        assertTrue(surface.coarseInBand(box, 35.0, 45.0))
        val dabs = surface.band(box, 35.0, 45.0)
        assertEquals((0..7).toList(), dabs.map { it.facet })
        for (dab in dabs) {
            assertEquals(5.0, dab.radius, 1e-6)
            assertEquals(40.0, dab.center[2], 1e-9)
            assertEquals(40.0, dab.camera[2], 1e-9)
        }
        assertEquals(listOf(8, 9), surface.band(box, -1.0, 0.0001).map { it.facet }.filter { it >= 8 })
        assertNotNull(surface.bandInPart(1.0, 2.0))
        assertNull(PaintSurface(listOf(turned(0.0, 0.0, 0.0))).bandInPart(1.0, 2.0))
        val moved = PaintSurface(listOf(Affine(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 2.0, 40.0)))).bandInPart(44.0, 50.0)!!
        assertEquals(2.0, moved.first, 1e-9); assertEquals(5.0, moved.second, 1e-9)
    }
}
