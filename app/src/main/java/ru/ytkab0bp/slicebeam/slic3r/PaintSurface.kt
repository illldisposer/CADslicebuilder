package ru.ytkab0bp.slicebeam.slic3r

import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.sqrt

/** Row-major 3x4 transform. */
internal class Affine(private val m: DoubleArray) {
    init { require(m.size == 12 && m.all(Double::isFinite)) }

    operator fun get(row: Int, column: Int): Double = m[row * 4 + column]

    fun point(x: Double, y: Double, z: Double) = doubleArrayOf(
        m[0] * x + m[1] * y + m[2] * z + m[3],
        m[4] * x + m[5] * y + m[6] * z + m[7],
        m[8] * x + m[9] * y + m[10] * z + m[11],
    )

    fun point(p: DoubleArray) = point(p[0], p[1], p[2])

    fun direction(x: Double, y: Double, z: Double) = doubleArrayOf(
        m[0] * x + m[1] * y + m[2] * z, m[4] * x + m[5] * y + m[6] * z, m[8] * x + m[9] * y + m[10] * z,
    )

    operator fun times(o: Affine): Affine = Affine(DoubleArray(12) { i ->
        val row = i / 4
        val column = i % 4
        this[row, 0] * o[0, column] + this[row, 1] * o[1, column] + this[row, 2] * o[2, column] + if (column == 3) this[row, 3] else 0.0
    })

    fun inverse(): Affine? {
        val a = this
        fun cof(r1: Int, c1: Int, r2: Int, c2: Int) = a[r1, c1] * a[r2, c2] - a[r1, c2] * a[r2, c1]
        val det = a[0, 0] * cof(1, 1, 2, 2) - a[0, 1] * cof(1, 0, 2, 2) + a[0, 2] * cof(1, 0, 2, 1)
        if (!det.isFinite() || abs(det) < 1e-12) return null
        val i = doubleArrayOf(
            cof(1, 1, 2, 2) / det, -cof(0, 1, 2, 2) / det, cof(0, 1, 1, 2) / det,
            -cof(1, 0, 2, 2) / det, cof(0, 0, 2, 2) / det, -cof(0, 0, 1, 2) / det,
            cof(1, 0, 2, 1) / det, -cof(0, 0, 2, 1) / det, cof(0, 0, 1, 1) / det,
        )
        fun shift(r: Int) = -(i[r * 3] * a[0, 3] + i[r * 3 + 1] * a[1, 3] + i[r * 3 + 2] * a[2, 3])
        return Affine(doubleArrayOf(
            i[0], i[1], i[2], shift(0), i[3], i[4], i[5], shift(1), i[6], i[7], i[8], shift(2),
        ))
    }

    companion object {
        val IDENTITY = Affine(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0))

        private fun numbers(text: String): List<Double>? = text.trim().split(Regex("\\s+")).map { it.toDoubleOrNull() ?: return null }

        /** 3MF build item: the columns one after the other. */
        fun fromItem(text: String): Affine? {
            val v = numbers(text)?.takeIf { it.size == 12 } ?: return null
            return Affine(DoubleArray(12) { v[it % 4 * 3 + it / 4] })
        }

        /** Part matrix: 16 numbers, row by row. */
        fun fromRows(text: String): Affine? {
            val v = numbers(text)?.takeIf { it.size == 16 } ?: return null
            return Affine(DoubleArray(12) { v[it] })
        }
    }
}

/**
 * Finds the triangle under the finger for the paint tools.
 *
 * Without a start triangle the engine takes the one whose centre is closest to the finger. On large
 * flat faces that is usually a different triangle, the brush does not reach it and paints nothing.
 * So a swipe left only dots. The engine reports triangles in the coordinates of the painted part;
 * [placements] leads from there to the build plate, one entry per copy of the object.
 */
internal class PaintSurface(placements: List<Affine>) {
    /** World values belong to the first copy, because the engine paints with its placement. */
    class Target(val facet: Int, val hit: DoubleArray, val camera: DoubleArray, val distance: Double = 0.0)

    /** One brush dab of the height tool. */
    class Dab(val facet: Int, val center: DoubleArray, val camera: DoubleArray, val radius: Double)

    private class Placement(val toWorld: Affine, val toMesh: Affine)

    private val copies = placements.mapNotNull { world -> world.inverse()?.let { Placement(world, it) } }
        .also { require(it.isNotEmpty() && it.size == placements.size) }

    /**
     * [raycast] takes start and direction in part coordinates and returns {facet, x, y, z}.
     * Null when the touched point belongs to another part of the object.
     */
    fun find(hit: DoubleArray, normal: DoubleArray, camera: DoubleArray, raycast: (DoubleArray, DoubleArray) -> DoubleArray?): Target? {
        for (copy in copies) {
            for (nudge in NUDGES) {
                val side = tangent(normal)
                val x = hit[0] + side[0] * nudge
                val y = hit[1] + side[1] * nudge
                val z = hit[2] + side[2] * nudge
                val start = copy.toMesh.point(x + normal[0] * LIFT, y + normal[1] * LIFT, z + normal[2] * LIFT)
                val inward = copy.toMesh.direction(-normal[0], -normal[1], -normal[2])
                val found = raycast(start, inward)?.takeIf { it.size >= 4 && it[0] >= 0 } ?: continue
                val back = copy.toWorld.point(found[1], found[2], found[3])
                val gap = distance(back, hit)
                if (gap > REACH) continue
                val first = copies[0].toWorld * copy.toMesh
                return Target(found[0].toInt(), first.point(hit), first.point(camera), gap)
            }
        }
        return null
    }

    /** Height band in part coordinates, or null when the part lies tilted. */
    fun bandInPart(zMin: Double, zMax: Double): Pair<Double, Double>? {
        val m = copies[0].toWorld
        if (abs(m[2, 0]) > 1e-6 || abs(m[2, 1]) > 1e-6) return null
        val a = (zMin - m[2, 3]) / m[2, 2]
        val b = (zMax - m[2, 3]) / m[2, 2]
        return minOf(a, b) to maxOf(a, b)
    }

    /** True when the band cuts triangles too large to take them as a whole. */
    fun coarseInBand(mesh: FloatArray, zMin: Double, zMax: Double): Boolean {
        val world = copies[0].toWorld
        for (facet in 0 until mesh.size / 9) {
            val p = corners(world, mesh, facet)
            val low = minOf(p[0][2], p[1][2], p[2][2])
            val high = maxOf(p[0][2], p[1][2], p[2][2])
            if (high > zMin && low < zMax && high - low > SMALL && (low < zMin || high > zMax)) return true
        }
        return false
    }

    private fun corners(world: Affine, mesh: FloatArray, facet: Int) = Array(3) {
        world.point(mesh[facet * 9 + it * 3].toDouble(), mesh[facet * 9 + it * 3 + 1].toDouble(), mesh[facet * 9 + it * 3 + 2].toDouble())
    }

    /**
     * Dabs that colour exactly the height band, also across triangles much larger than the band.
     * The round brush is a cylinder along the view direction. Seen along the horizontal line inside
     * a triangle, it covers a straight strip of that triangle. [mesh] holds 9 numbers per triangle
     * in the order of the engine. Level and small triangles get one dab that covers them whole.
     */
    fun band(mesh: FloatArray, zMin: Double, zMax: Double): List<Dab> {
        val world = copies[0].toWorld
        val half = (zMax - zMin) / 2
        val middle = (zMax + zMin) / 2
        val dabs = ArrayList<Dab>()
        for (facet in 0 until mesh.size / 9) {
            val p = corners(world, mesh, facet)
            val low = minOf(p[0][2], p[1][2], p[2][2])
            val high = maxOf(p[0][2], p[1][2], p[2][2])
            if (high <= zMin || low >= zMax) continue
            val n = normal(p) ?: continue
            val flat = sqrt(n[0] * n[0] + n[1] * n[1])
            val cx = (p[0][0] + p[1][0] + p[2][0]) / 3
            val cy = (p[0][1] + p[1][1] + p[2][1]) / 3
            val cz = (p[0][2] + p[1][2] + p[2][2]) / 3
            val middlePoint = doubleArrayOf(cx, cy, cz)
            val reach = p.maxOf { distance(it, middlePoint) }
            if (flat < 0.05 || reach < SMALL) {
                // Level and small triangles belong to the band as a whole or not at all.
                if (cz < zMin || cz > zMax) continue
                dabs += Dab(facet, middlePoint, doubleArrayOf(cx + n[0] * FAR, cy + n[1] * FAR, cz + n[2] * FAR), reach + 0.01)
                continue
            }
            // Point of the triangle's plane at the middle height, straight above or below its centre.
            val up = doubleArrayOf(-n[0] * n[2] / flat, -n[1] * n[2] / flat, flat)
            val t = (middle - cz) / flat
            val center = doubleArrayOf(cx + up[0] * t, cy + up[1] * t, middle)
            val along = doubleArrayOf(-n[1] / flat, n[0] / flat, 0.0)
            dabs += Dab(facet, center, doubleArrayOf(center[0] + along[0] * FAR, center[1] + along[1] * FAR, middle), half / flat)
        }
        return dabs
    }

    companion object {
        private const val LIFT = 0.05
        private const val REACH = 0.15
        private const val FAR = 1_000.0
        private const val SMALL = 1.0
        private val NUDGES = doubleArrayOf(0.0, 0.01, -0.01)

        private fun distance(a: DoubleArray, b: DoubleArray): Double {
            val x = a[0] - b[0]; val y = a[1] - b[1]; val z = a[2] - b[2]
            return sqrt(x * x + y * y + z * z)
        }

        private fun tangent(n: DoubleArray): DoubleArray {
            // Any direction in the surface; the axis furthest from the normal keeps it stable.
            val axis = if (abs(n[0]) <= abs(n[1]) && abs(n[0]) <= abs(n[2])) doubleArrayOf(1.0, 0.0, 0.0)
            else if (abs(n[1]) <= abs(n[2])) doubleArrayOf(0.0, 1.0, 0.0) else doubleArrayOf(0.0, 0.0, 1.0)
            val v = doubleArrayOf(n[1] * axis[2] - n[2] * axis[1], n[2] * axis[0] - n[0] * axis[2], n[0] * axis[1] - n[1] * axis[0])
            val length = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-9)
            return doubleArrayOf(v[0] / length, v[1] / length, v[2] / length)
        }

        private fun normal(p: Array<DoubleArray>): DoubleArray? {
            val a = DoubleArray(3) { p[1][it] - p[0][it] }
            val b = DoubleArray(3) { p[2][it] - p[0][it] }
            val n = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
            val length = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (length < 1e-12) return null
            return DoubleArray(3) { n[it] / length }
        }

        /** The touched part of a group: where several lie against each other, the one closest to the finger. */
        fun <T : Any> nearest(parts: Iterable<Int>, find: (Int) -> Target?, pack: (Int, Target) -> T): T? {
            var best: Pair<Int, Target>? = null
            for (part in parts) {
                val target = find(part) ?: continue
                if (best == null || target.distance < best.second.distance) best = part to target
            }
            return best?.let { pack(it.first, it.second) }
        }
    }
}

/** What the engine's own project export says about the placement of objects and their parts. */
internal class PaintExport(val objects: List<Item>) {
    class Part(val type: String, val matrix: Affine) {
        val printed: Boolean get() = type == "normal_part"
    }

    /** One object with its parts; [copies] are the places where it stands. */
    class Item(val parts: List<Part>, val copies: List<Affine>) {
        fun surface(part: Int = 0): PaintSurface = PaintSurface(copies.map { it * parts[part].matrix })
    }

    companion object {
        private val ID = Regex("\\sid=\"(\\d+)\"")
        private val OBJECT_ID = Regex("objectid=\"(\\d+)\"")
        private val INSTANCES = Regex("instances_count=\"(\\d+)\"")
        private val MATRIX = Regex("key=\"matrix\"\\s+value=\"([^\"]+)\"")
        private val TYPE = Regex("key=\"volume_type\"\\s+value=\"([^\"]+)\"")
        private val TRANSFORM = Regex("transform=\"([^\"]+)\"")

        fun read(file: File): PaintExport = ZipFile(file).use { zip ->
            val places = zip.getInputStream(zip.getEntry("3D/3dmodel.model")).use(::places)
            zip.getInputStream(zip.getEntry("Metadata/Slic3r_PE_model.config")).use { parse(it, places) }
        }

        /** Build items by id. Every copy of an object has an id of its own, counted up from the object's. */
        internal fun places(input: InputStream): Map<Int, Affine> = input.bufferedReader().useLines { lines ->
            lines.filter { it.contains("<item ") }.associate { line ->
                OBJECT_ID.find(line)!!.groupValues[1].toInt() to Affine.fromItem(TRANSFORM.find(line)!!.groupValues[1])!!
            }
        }

        internal fun parse(config: InputStream, places: Map<Int, Affine>): PaintExport {
            val found = java.util.TreeMap<Int, Item>()
            config.bufferedReader().useLines { lines ->
                var id = -1
                var count = 1
                var type = ""
                var parts = ArrayList<Part>()
                for (line in lines) {
                    if (line.contains("<object ")) {
                        id = ID.find(line)!!.groupValues[1].toInt()
                        count = INSTANCES.find(line)?.groupValues?.get(1)?.toInt() ?: 1
                        parts = ArrayList()
                    }
                    TYPE.find(line)?.let { type = it.groupValues[1] }
                    MATRIX.find(line)?.let { parts.add(Part(type, Affine.fromRows(it.groupValues[1])!!)) }
                    if (line.contains("</object>")) found[id] = Item(parts, (id until id + count).map(places::getValue))
                }
            }
            return PaintExport(found.values.toList())
        }
    }
}

/** Gets the data of [PaintSurface] out of the engine. Call on the GL thread. */
internal object PaintSurfaceReader {
    /** The engine only names the placement of a part in its project export. Reads [objectIndex] or all objects. */
    fun read(model: Model, objectIndex: Int? = null): PaintExport? {
        val app = ru.ytkab0bp.slicebeam.SliceBeam.INSTANCE ?: return null
        val file = File(app.cacheDir, "paint_surface.3mf")
        val copy = if (objectIndex == null) null else Model()
        return try {
            copy?.addObject(model, objectIndex!!)
            (copy ?: model).export3mf(ru.ytkab0bp.slicebeam.SliceBeam.getCurrentConfigFile().absolutePath, file.absolutePath)
            PaintExport.read(file)
        } catch (error: Exception) {
            android.util.Log.w("PaintSurface", "Placement of the painted part is unknown", error)
            null
        } finally {
            copy?.release()
            file.delete()
        }
    }

    /** All triangles of the painted part in the order of the engine, 9 numbers each. */
    fun mesh(model: Model, objectIndex: Int, mode: Int): FloatArray? {
        // A cleared second session lists them unsplit; it never writes back to the model.
        val session = Native.paint_begin(model.pointer, objectIndex, mode)
        if (session == 0L) return null
        return try {
            Native.paint_clear(session)
            Native.paint_get_mesh(session, 0).takeIf { it.isNotEmpty() }
        } finally {
            Native.paint_end(session)
        }
    }
}
