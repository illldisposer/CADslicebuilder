package ru.ytkab0bp.slicebeam.ai

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** One solid of a model Cadi designs. It stands on z=0 centred on x/y, is rotated (X, Y, Z order), then moved to x/y/z. */
data class CadOp(
    val kind: String,
    val p: List<Double>,
    val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0,
    val rx: Double = 0.0, val ry: Double = 0.0, val rz: Double = 0.0,
    val subtract: Boolean = false,
) {
    fun text(): String = (if (subtract) "SUB " else "ADD ") + kind + p.joinToString("") { " " + AiCommand.fmtPlain(it) }
}

/** Finished, checked model ready to be placed on the plate. */
class BuiltModel(
    val file: File,
    /** Lowest corner in the model's own coordinates. */
    val min: DoubleArray,
    val sx: Double, val sy: Double, val sz: Double,
    /** ARGB pixels of a square picture. */
    val picture: IntArray, val pictureSize: Int,
)

class CadError(message: String) : Exception(message)

/** Closed triangle mesh, counter-clockwise seen from outside. */
class CadMesh {
    private var data = DoubleArray(900)
    private var used = 0
    val triangles get() = used / 9

    fun tri(a: DoubleArray, b: DoubleArray, c: DoubleArray) {
        if (a.contentEquals(b) || b.contentEquals(c) || a.contentEquals(c)) return
        if (used + 9 > data.size) data = data.copyOf(data.size * 2)
        for (v in arrayOf(a, b, c)) for (k in 0..2) data[used++] = v[k]
    }

    fun quad(a: DoubleArray, b: DoubleArray, c: DoubleArray, d: DoubleArray) { tri(a, b, c); tri(a, c, d) }

    fun volume(): Double {
        var s = 0.0
        for (i in 0 until used step 9) {
            val d = data
            s += d[i] * (d[i + 4] * d[i + 8] - d[i + 5] * d[i + 7]) - d[i + 1] * (d[i + 3] * d[i + 8] - d[i + 5] * d[i + 6]) +
                d[i + 2] * (d[i + 3] * d[i + 7] - d[i + 4] * d[i + 6])
        }
        return s / 6.0
    }

    fun flip() {
        for (i in 0 until used step 9) for (k in 0..2) { val t = data[i + 3 + k]; data[i + 3 + k] = data[i + 6 + k]; data[i + 6 + k] = t }
    }

    fun transform(op: CadOp) {
        val ax = Math.toRadians(op.rx); val ay = Math.toRadians(op.ry); val az = Math.toRadians(op.rz)
        for (i in 0 until used step 3) {
            var x = data[i]; var y = data[i + 1]; var z = data[i + 2]
            if (ax != 0.0) { val t = y * cos(ax) - z * sin(ax); z = y * sin(ax) + z * cos(ax); y = t }
            if (ay != 0.0) { val t = x * cos(ay) + z * sin(ay); z = -x * sin(ay) + z * cos(ay); x = t }
            if (az != 0.0) { val t = x * cos(az) - y * sin(az); y = x * sin(az) + y * cos(az); x = t }
            data[i] = x + op.x; data[i + 1] = y + op.y; data[i + 2] = z + op.z
        }
    }

    /** min x,y,z, max x,y,z */
    fun bounds(): DoubleArray {
        val b = doubleArrayOf(1e30, 1e30, 1e30, -1e30, -1e30, -1e30)
        for (i in 0 until used) { val k = i % 3; if (data[i] < b[k]) b[k] = data[i]; if (data[i] > b[k + 3]) b[k + 3] = data[i] }
        return b
    }

    fun vertices(): FloatArray = FloatArray(used) { data[it].toFloat() }
    fun indices(): IntArray = IntArray(used / 3) { it }

    fun write(file: File) {
        BufferedOutputStream(FileOutputStream(file)).use { out ->
            out.write(ByteArray(80))
            val b = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
            b.putInt(triangles); out.write(b.array(), 0, 4)
            for (i in 0 until used step 9) {
                b.clear(); repeat(3) { b.putFloat(0f) }
                for (k in 0..8) b.putFloat(data[i + k].toFloat())
                b.putShort(0); out.write(b.array(), 0, 50)
            }
        }
    }
}

object CadShapes {
    const val HELP = "BOX x y z | RBOX x y z r | CYL d h | CONE dUnten dOben h | TUBE dAussen dInnen h | SPHERE d | PRISM ecken d h | WEDGE x y z | POLY h x1 y1 x2 y2 … | LATHE r1 z1 r2 z2 …"
    private val COUNT = mapOf("BOX" to 3, "RBOX" to 4, "CYL" to 2, "CONE" to 3, "TUBE" to 3, "SPHERE" to 1, "PRISM" to 3, "WEDGE" to 3)

    /** What is wrong with an operation, or null. */
    fun problem(op: CadOp): String? {
        val p = op.p
        if ((p + listOf(op.x, op.y, op.z, op.rx, op.ry, op.rz)).any { !it.isFinite() || abs(it) > 2000 }) return "Zahl außerhalb des Bereichs"
        when (op.kind) {
            "POLY" -> {
                if (p.size < 7 || p.size % 2 == 0) return "POLY braucht: Höhe und mindestens 3 Punkte x y"
                if (p[0] <= 0) return "POLY-Höhe muss über 0 sein"
                return outlineProblem(points(p.drop(1)))
            }
            "LATHE" -> {
                if (p.size < 6 || p.size % 2 != 0) return "LATHE braucht mindestens 3 Punkte r z"
                if (points(p).any { it[0] < 0 }) return "LATHE-Radius darf nicht negativ sein"
                return outlineProblem(points(p))
            }
        }
        val n = COUNT[op.kind] ?: return "unbekannte Form ${op.kind}"
        if (p.size != n) return "${op.kind} braucht $n Maße, bekommen: ${p.size}"
        when (op.kind) {
            "RBOX" -> if (p.take(3).any { it <= 0 } || p[3] < 0 || p[3] * 2 >= minOf(p[0], p[1])) return "RBOX-Radius muss kleiner als die halbe kurze Seite sein"
            "CONE" -> if (p[0] < 0 || p[1] < 0 || p[2] <= 0 || p[0] + p[1] <= 0) return "CONE-Maße ungültig"
            "TUBE" -> if (p[1] <= 0 || p[0] <= p[1] || p[2] <= 0) return "TUBE: Außendurchmesser muss größer als innen sein"
            "PRISM" -> if (p[0] < 3 || p[0] > 64 || p[1] <= 0 || p[2] <= 0) return "PRISM: 3–64 Ecken und positive Maße"
            else -> if (p.any { it <= 0 }) return "${op.kind}: Maße müssen über 0 sein"
        }
        return null
    }

    private fun points(p: List<Double>) = p.chunked(2).map { doubleArrayOf(it[0], it[1]) }

    private fun cross(a: DoubleArray, b: DoubleArray, c: DoubleArray) = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])

    private fun outlineProblem(pts: List<DoubleArray>): String? {
        val n = pts.size
        for (i in 0 until n) if (pts[i].contentEquals(pts[(i + 1) % n])) return "Umriss hat doppelte Punkte (nicht am Ende wiederholen)"
        if (abs(area(pts)) < 1e-6) return "Umriss hat keine Fläche"
        for (i in 0 until n) for (j in i + 1 until n) {
            if (j == i + 1 || (i == 0 && j == n - 1)) continue
            val a = pts[i]; val b = pts[(i + 1) % n]; val c = pts[j]; val d = pts[(j + 1) % n]
            if (cross(a, b, c) * cross(a, b, d) <= 0 && cross(c, d, a) * cross(c, d, b) <= 0 &&
                max(minOf(a[0], b[0]), minOf(c[0], d[0])) <= minOf(max(a[0], b[0]), max(c[0], d[0])) &&
                max(minOf(a[1], b[1]), minOf(c[1], d[1])) <= minOf(max(a[1], b[1]), max(c[1], d[1]))
            ) return "Umriss überschneidet oder berührt sich selbst"
        }
        return null
    }

    private fun area(p: List<DoubleArray>): Double {
        var s = 0.0
        for (i in p.indices) { val q = p[(i + 1) % p.size]; s += p[i][0] * q[1] - q[0] * p[i][1] }
        return s / 2
    }

    private fun segments(r: Double) = Math.ceil(2 * PI * r / 0.6).toInt().coerceIn(32, 160).let { it + it % 2 }

    private fun circle(r: Double, n: Int = segments(r)) = List(n) { doubleArrayOf(r * cos(2 * PI * it / n), r * sin(2 * PI * it / n)) }

    fun mesh(op: CadOp): CadMesh {
        problem(op)?.let { throw CadError(it) }
        val p = op.p
        val m = when (op.kind) {
            "BOX" -> extrude(rect(p[0], p[1]), p[2])
            "RBOX" -> extrude(roundRect(p[0], p[1], p[3]), p[2])
            "CYL" -> extrude(circle(p[0] / 2), p[1])
            "PRISM" -> extrude(circle(p[1] / 2, p[0].toInt()), p[2])
            "CONE" -> lathe(listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(p[0] / 2, 0.0), doubleArrayOf(p[1] / 2, p[2]), doubleArrayOf(0.0, p[2])).distinctBy { it.toList() })
            "TUBE" -> lathe(listOf(doubleArrayOf(p[1] / 2, 0.0), doubleArrayOf(p[0] / 2, 0.0), doubleArrayOf(p[0] / 2, p[2]), doubleArrayOf(p[1] / 2, p[2])))
            "SPHERE" -> {
                val r = p[0] / 2; val n = segments(r) / 2
                lathe(List(n + 1) { i -> doubleArrayOf(if (i == 0 || i == n) 0.0 else r * sin(PI * i / n), r - r * cos(PI * i / n)) })
            }
            // Ramp: rises from front (y min) to full height at the back.
            "WEDGE" -> wedge(p[0], p[1], p[2])
            "POLY" -> extrude(points(p.drop(1)), p[0])
            else -> lathe(points(p))
        }
        if (m.volume() < 0) m.flip()
        m.transform(op)
        return m
    }

    private fun rect(x: Double, y: Double) = listOf(doubleArrayOf(-x / 2, -y / 2), doubleArrayOf(x / 2, -y / 2), doubleArrayOf(x / 2, y / 2), doubleArrayOf(-x / 2, y / 2))

    private fun roundRect(x: Double, y: Double, r: Double): List<DoubleArray> {
        if (r <= 0) return rect(x, y)
        val n = (segments(r) / 4).coerceIn(4, 24)
        val out = ArrayList<DoubleArray>()
        val c = listOf(1 to 1, -1 to 1, -1 to -1, 1 to -1)
        for ((q, s) in c.withIndex()) for (i in 0..n) {
            val a = PI / 2 * (q + i.toDouble() / n)
            out += doubleArrayOf(s.first * (x / 2 - r) + r * cos(a), s.second * (y / 2 - r) + r * sin(a))
        }
        return out
    }

    private fun wedge(x: Double, y: Double, z: Double): CadMesh {
        val m = CadMesh()
        fun v(a: Double, b: Double, c: Double) = doubleArrayOf(a, b, c)
        val l = -x / 2; val r = x / 2; val f = -y / 2; val b = y / 2
        m.quad(v(l, f, 0.0), v(l, b, 0.0), v(r, b, 0.0), v(r, f, 0.0))
        m.quad(v(l, f, 0.0), v(r, f, 0.0), v(r, b, z), v(l, b, z))
        m.quad(v(l, b, 0.0), v(l, b, z), v(r, b, z), v(r, b, 0.0))
        m.tri(v(l, f, 0.0), v(l, b, z), v(l, b, 0.0))
        m.tri(v(r, f, 0.0), v(r, b, 0.0), v(r, b, z))
        return m
    }

    private fun extrude(outline: List<DoubleArray>, h: Double): CadMesh {
        val pts = if (area(outline) < 0) outline.reversed() else outline
        val m = CadMesh()
        fun at(q: DoubleArray, z: Double) = doubleArrayOf(q[0], q[1], z)
        for (i in pts.indices) { val a = pts[i]; val b = pts[(i + 1) % pts.size]; m.quad(at(a, 0.0), at(b, 0.0), at(b, h), at(a, h)) }
        for (t in triangulate(pts)) {
            m.tri(at(pts[t[0]], h), at(pts[t[1]], h), at(pts[t[2]], h))
            m.tri(at(pts[t[0]], 0.0), at(pts[t[2]], 0.0), at(pts[t[1]], 0.0))
        }
        return m
    }

    /** Ear clipping for a simple counter-clockwise outline. */
    private fun triangulate(p: List<DoubleArray>): List<IntArray> {
        val idx = p.indices.toMutableList()
        val out = ArrayList<IntArray>()
        while (idx.size > 3) {
            var best = -1; var bestQuality = -1.0
            for (k in idx.indices) {
                val a = p[idx[(k + idx.size - 1) % idx.size]]; val b = p[idx[k]]; val c = p[idx[(k + 1) % idx.size]]
                val cr = cross(a, b, c)
                if (cr <= 1e-12) continue
                val blocked = idx.any { j ->
                    val q = p[j]
                    q !== a && q !== b && q !== c && cross(a, b, q) >= -1e-12 && cross(b, c, q) >= -1e-12 && cross(c, a, q) >= -1e-12
                }
                if (blocked) continue
                val longest = max(d2(a, b), max(d2(b, c), d2(c, a)))
                if (cr / longest > bestQuality) { bestQuality = cr / longest; best = k }
            }
            if (best < 0) {
                // Only straight (collinear) corners left: they cannot be cut off without gaps.
                throw CadError("Umriss lässt sich nicht füllen – Punkte auf einer geraden Linie weglassen")
            }
            out += intArrayOf(idx[(best + idx.size - 1) % idx.size], idx[best], idx[(best + 1) % idx.size])
            idx.removeAt(best)
        }
        out += idx.toIntArray()
        return out
    }

    private fun d2(a: DoubleArray, b: DoubleArray) = (a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1])

    /** Revolves a closed r/z outline around the z axis. */
    private fun lathe(outline: List<DoubleArray>): CadMesh {
        val n = segments(outline.maxOf { it[0] })
        val m = CadMesh()
        fun at(q: DoubleArray, k: Int): DoubleArray {
            if (q[0] == 0.0) return doubleArrayOf(0.0, 0.0, q[1])
            val a = 2 * PI * (k % n) / n
            return doubleArrayOf(q[0] * cos(a), q[0] * sin(a), q[1])
        }
        for (i in outline.indices) {
            val a = outline[i]; val b = outline[(i + 1) % outline.size]
            if (a[0] == 0.0 && b[0] == 0.0) continue
            for (k in 0 until n) m.quad(at(a, k), at(a, k + 1), at(b, k + 1), at(b, k))
        }
        return m
    }

}
