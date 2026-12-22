package ru.ytkab0bp.slicebeam.ai

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Lets Cadi recognise what lies on the plate: measured facts plus a picture from four sides. */
object AiMeshInsight {
    class Facts(
        val size: DoubleArray, val volume: Double, val bodies: Int, val tunnels: Int, val closed: Boolean,
        val shape: String, val bedContact: Double, val overhang: Double, val faces: Map<AiCommand.Face, Double>,
    )

    private val DIR = mapOf(
        AiCommand.Face.TOP to doubleArrayOf(0.0, 0.0, 1.0), AiCommand.Face.BOTTOM to doubleArrayOf(0.0, 0.0, -1.0),
        AiCommand.Face.FRONT to doubleArrayOf(0.0, -1.0, 0.0), AiCommand.Face.BACK to doubleArrayOf(0.0, 1.0, 0.0),
        AiCommand.Face.LEFT to doubleArrayOf(-1.0, 0.0, 0.0), AiCommand.Face.RIGHT to doubleArrayOf(1.0, 0.0, 0.0),
    )

    fun direction(face: AiCommand.Face): DoubleArray = DIR[face] ?: DIR.getValue(AiCommand.Face.FRONT)

    /** The side whose normal points most towards the viewer; [view] is the camera's forward direction. */
    fun facing(view: DoubleArray): AiCommand.Face = DIR.maxByOrNull { (_, n) -> -(n[0] * view[0] + n[1] * view[1] + n[2] * view[2]) }!!.key

    /** Area-weighted normal of triangle [t] (length = 2 × area). */
    private fun normal(v: FloatArray, f: IntArray, t: Int, out: DoubleArray) {
        val a = f[t * 3] * 3; val b = f[t * 3 + 1] * 3; val c = f[t * 3 + 2] * 3
        val ux = (v[b] - v[a]).toDouble(); val uy = (v[b + 1] - v[a + 1]).toDouble(); val uz = (v[b + 2] - v[a + 2]).toDouble()
        val wx = (v[c] - v[a]).toDouble(); val wy = (v[c + 1] - v[a + 1]).toDouble(); val wz = (v[c + 2] - v[a + 2]).toDouble()
        out[0] = uy * wz - uz * wy; out[1] = uz * wx - ux * wz; out[2] = ux * wy - uy * wx
    }

    private fun volumeOf(v: FloatArray, f: IntArray, t: Int): Double {
        val a = f[t * 3] * 3; val b = f[t * 3 + 1] * 3; val c = f[t * 3 + 2] * 3
        return (v[a].toDouble() * (v[b + 1].toDouble() * v[c + 2] - v[b + 2].toDouble() * v[c + 1]) -
            v[a + 1].toDouble() * (v[b].toDouble() * v[c + 2] - v[b + 2].toDouble() * v[c]) +
            v[a + 2].toDouble() * (v[b].toDouble() * v[c + 1] - v[b + 1].toDouble() * v[c])) / 6
    }

    private fun signedVolume(v: FloatArray, f: IntArray): Double {
        var s = 0.0
        for (t in 0 until f.size / 3) s += volumeOf(v, f, t)
        return s
    }

    /** Triangles that look towards [face] (within 45°). */
    fun trianglesFacing(v: FloatArray, f: IntArray, face: AiCommand.Face): IntArray {
        val d = direction(face); val n = DoubleArray(3)
        val sign = if (signedVolume(v, f) < 0) -1.0 else 1.0
        val out = ArrayList<Int>()
        for (t in 0 until f.size / 3) {
            normal(v, f, t, n)
            val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (l > 1e-12 && sign * (n[0] * d[0] + n[1] * d[1] + n[2] * d[2]) / l > 0.70711 + 1e-6) out += t
        }
        return out.toIntArray()
    }

    fun analyze(v: FloatArray, f: IntArray): Facts {
        val b = bounds(v, f)
        val size = doubleArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2])
        // Weld equal points so topology is meaningful for STL triangle soups.
        val ids = HashMap<Triple<Int, Int, Int>, Int>()
        fun q(x: Float) = Math.round(x * 2000f)
        val w = IntArray(v.size / 3) { i -> ids.getOrPut(Triple(q(v[i * 3]), q(v[i * 3 + 1]), q(v[i * 3 + 2]))) { ids.size } }
        val parent = IntArray(ids.size) { it }
        fun root(i: Int): Int { var r = i; while (parent[r] != r) { parent[r] = parent[parent[r]]; r = parent[r] }; return r }
        val edges = HashMap<Long, Int>()
        val seen = BooleanArray(ids.size)
        var triangles = 0
        val area = HashMap<AiCommand.Face, Double>()
        var bed = 0.0; var overhang = 0.0
        val n = DoubleArray(3)
        val signed = signedVolume(v, f); val sign = if (signed < 0) -1.0 else 1.0
        for (t in 0 until f.size / 3) {
            val p = intArrayOf(w[f[t * 3]], w[f[t * 3 + 1]], w[f[t * 3 + 2]])
            if (p[0] == p[1] || p[1] == p[2] || p[0] == p[2]) continue
            triangles++
            for (k in 0..2) {
                val x = p[k]; val y = p[(k + 1) % 3]
                seen[x] = true
                parent[root(x)] = root(y)
                val key = (minOf(x, y).toLong() shl 32) or max(x, y).toLong()
                edges[key] = (edges[key] ?: 0) + 1
            }
            normal(v, f, t, n)
            val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (l < 1e-12) continue
            for ((face, d) in DIR) if (sign * (n[0] * d[0] + n[1] * d[1] + n[2] * d[2]) / l > 0.985) area[face] = (area[face] ?: 0.0) + l / 2
            val nz = sign * n[2] / l
            if (nz < -0.71) {
                val onBed = (0..2).all { v[f[t * 3 + it] * 3 + 2] < b[2] + 0.05 }
                if (onBed) bed += l / 2 else overhang += l / 2
            }
        }
        val verts = seen.count { it }
        val shells = (0 until ids.size).filter { seen[it] }.map { root(it) }.distinct().size
        // An enclosed cavity is a shell too, but not a separate body.
        val shellVolume = HashMap<Int, Double>()
        for (t in 0 until f.size / 3) root(w[f[t * 3]]).let { r -> shellVolume[r] = (shellVolume[r] ?: 0.0) + sign * volumeOf(v, f, t) }
        val bodies = max(1, shellVolume.values.count { it > 0 })
        val closed = edges.values.all { it == 2 }
        val tunnels = if (closed) (2 * shells - (verts - edges.size + triangles)) / 2 else 0
        val vol = abs(signed)
        return Facts(size, vol, bodies, max(0, tunnels), closed, guess(size, vol, tunnels, bodies, closed), bed, overhang, area)
    }

    private fun guess(s: DoubleArray, vol: Double, tunnels: Int, bodies: Int, closed: Boolean): String {
        if (!closed || bodies != 1) return if (bodies > 1) "$bodies getrennte Körper" else "Freiform"
        val fill = vol / (s[0] * s[1] * s[2]).coerceAtLeast(1e-9)
        fun same(a: Double, b: Double) = abs(a - b) < 0.02 * max(a, b)
        val thin = s.minOrNull()!! < 0.12 * s.sorted()[1]
        val sq = same(s[0], s[1])
        return when {
            tunnels == 0 && fill > 0.985 -> if (sq && same(s[1], s[2])) "Würfel" else if (thin) "Platte" else "Quader"
            tunnels == 0 && abs(fill - PI4) < 0.012 && (sq || same(s[0], s[2]) || same(s[1], s[2])) -> "Zylinder"
            tunnels == 0 && abs(fill - 0.5236) < 0.012 && sq && same(s[1], s[2]) -> "Kugel"
            tunnels == 0 && abs(fill - PI4 / 3) < 0.008 && sq -> "Kegel"
            tunnels == 1 && sq && fill < 0.78 -> "ring- oder rohrförmig"
            tunnels > 0 && fill > 0.6 -> (if (thin) "Platte" else "Block") + " mit Löchern"
            fill < 0.35 -> "hohl, dünnwandig oder verzweigt"
            else -> "Freiform"
        }
    }

    private const val PI4 = Math.PI / 4

    fun text(x: Facts): String = buildString {
        fun mm(d: Double) = String.format(Locale.US, "%.1f", d)
        append("Form: ${x.shape}; Volumen ${mm(x.volume / 1000)} cm³")
        if (x.tunnels > 0) append("; durchgehende Öffnungen: ${x.tunnels}")
        if (x.bodies > 1) append("; Einzelkörper: ${x.bodies}")
        if (!x.closed) append("; Netz nicht geschlossen (Bohren/Schneiden kann scheitern, Abhilfe „Massiv machen“)")
        append("; Auflage auf dem Bett ${mm(x.bedContact / 100)} cm²")
        if (x.overhang > 25) append("; Überhänge ohne Stütze ${mm(x.overhang / 100)} cm²")
        if (x.faces.isNotEmpty()) append("; ebene Flächen: " + x.faces.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key.label} ${mm(it.value / 100)} cm²" })
    }

    /** Vertices (equal points shared) and triangles of a binary STL, or null. */
    fun readStl(data: ByteArray): Pair<FloatArray, IntArray>? {
        if (data.size < 84) return null
        val b = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val n = b.getInt(80)
        if (n <= 0 || data.size.toLong() != 84L + 50L * n) return null
        val ids = HashMap<Triple<Float, Float, Float>, Int>()
        val f = IntArray(n * 3)
        for (t in 0 until n) for (k in 0..2) {
            val o = 84 + 50 * t + 12 + 12 * k
            val p = Triple(b.getFloat(o), b.getFloat(o + 4), b.getFloat(o + 8))
            if (!p.first.isFinite() || !p.second.isFinite() || !p.third.isFinite()) return null
            f[t * 3 + k] = ids.getOrPut(p) { ids.size }
        }
        val v = FloatArray(ids.size * 3)
        for ((p, i) in ids) { v[i * 3] = p.first; v[i * 3 + 1] = p.second; v[i * 3 + 2] = p.third }
        return v to f
    }

    fun bounds(v: FloatArray, f: IntArray): DoubleArray {
        val b = doubleArrayOf(1e30, 1e30, 1e30, -1e30, -1e30, -1e30)
        for (i in f) for (k in 0..2) { val x = v[i * 3 + k].toDouble(); if (x < b[k]) b[k] = x; if (x > b[k + 3]) b[k + 3] = x }
        return b
    }

    /** Four views in one square picture: front (top left), right side (top right), from above (bottom left), oblique (bottom right). */
    fun fourViews(v: FloatArray, f: IntArray, size: Int): IntArray {
        val half = size / 2
        val out = IntArray(size * size) { -1 }
        val views = arrayOf(0.0 to 0.0, 90.0 to 0.0, 0.0 to 89.9, 35.0 to 30.0)
        for ((i, view) in views.withIndex()) {
            val tile = render(v, f, half - 2, view.first, view.second)
            val ox = (i % 2) * half + 1; val oy = (i / 2) * half + 1
            for (y in 0 until half - 2) System.arraycopy(tile, y * (half - 2), out, (oy + y) * size + ox, half - 2)
        }
        return out
    }

    /** Orthographic shaded view. [azimuth] 0 = from the front, 90 = from the right; [elevation] 90 = from above. */
    fun render(v: FloatArray, f: IntArray, size: Int, azimuth: Double, elevation: Double): IntArray {
        val px = IntArray(size * size) { 0xFFF2F4F7.toInt() }
        if (f.isEmpty()) return px
        val az = Math.toRadians(azimuth); val el = Math.toRadians(elevation)
        val rx = cos(az); val ry = sin(az)                                   // right
        // forward (towards the viewer)
        val fx = sin(az) * cos(el); val fy = -cos(az) * cos(el); val fz = sin(el)
        // up = forward × right
        val upx = fy * 0.0 - fz * ry; val upy = fz * rx - fx * 0.0; val upz = fx * ry - fy * rx
        val b = bounds(v, f)
        val cx = (b[0] + b[3]) / 2; val cy = (b[1] + b[4]) / 2; val cz = (b[2] + b[5]) / 2
        val nV = v.size / 3
        val sx = FloatArray(nV); val sy = FloatArray(nV); val sz = FloatArray(nV)
        var ext = 1e-6
        for (i in f) {
            val x = v[i * 3] - cx; val y = v[i * 3 + 1] - cy; val z = v[i * 3 + 2] - cz
            sx[i] = (x * rx + y * ry).toFloat(); sy[i] = (x * upx + y * upy + z * upz).toFloat(); sz[i] = (x * fx + y * fy + z * fz).toFloat()
            ext = max(ext, max(abs(sx[i]), abs(sy[i])).toDouble())
        }
        val scale = (size * 0.46 / ext).toFloat(); val mid = size / 2f
        for (i in 0 until nV) { sx[i] = mid + sx[i] * scale; sy[i] = mid - sy[i] * scale }
        val depth = FloatArray(size * size) { -Float.MAX_VALUE }
        val n = DoubleArray(3)
        val sign = if (signedVolume(v, f) < 0) -1.0 else 1.0
        for (t in 0 until f.size / 3) {
            val a = f[t * 3]; val p = f[t * 3 + 1]; val c = f[t * 3 + 2]
            normal(v, f, t, n)
            val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (l < 1e-12) continue
            val facing = sign * (n[0] * fx + n[1] * fy + n[2] * fz) / l
            if (facing <= 0) continue
            val side = sign * (n[0] * rx + n[1] * ry) / l; val up = sign * (n[0] * upx + n[1] * upy + n[2] * upz) / l
            val light = (0.42 + 0.38 * facing + 0.12 * up - 0.10 * side).coerceIn(0.15, 1.0)
            val color = (0xFF shl 24) or ((60 + 140 * light).toInt() shl 16) or ((95 + 135 * light).toInt() shl 8) or (120 + 130 * light).toInt().coerceAtMost(255)
            val det = (sy[p] - sy[c]) * (sx[a] - sx[c]) + (sx[c] - sx[p]) * (sy[a] - sy[c])
            if (abs(det) < 1e-9f) continue
            val x0 = minOf(sx[a], sx[p], sx[c]).toInt().coerceIn(0, size - 1); val x1 = (maxOf(sx[a], sx[p], sx[c]) + 1).toInt().coerceIn(0, size - 1)
            val y0 = minOf(sy[a], sy[p], sy[c]).toInt().coerceIn(0, size - 1); val y1 = (maxOf(sy[a], sy[p], sy[c]) + 1).toInt().coerceIn(0, size - 1)
            for (y in y0..y1) for (x in x0..x1) {
                val dx = x + 0.5f - sx[c]; val dy = y + 0.5f - sy[c]
                val w1 = ((sy[p] - sy[c]) * dx + (sx[c] - sx[p]) * dy) / det
                val w2 = ((sy[c] - sy[a]) * dx + (sx[a] - sx[c]) * dy) / det
                val w3 = 1 - w1 - w2
                if (w1 < -1e-4f || w2 < -1e-4f || w3 < -1e-4f) continue
                val d = w1 * sz[a] + w2 * sz[p] + w3 * sz[c]
                val i = y * size + x
                if (d > depth[i]) { depth[i] = d; px[i] = color }
            }
        }
        // Dark lines where depth jumps, so steps and holes are easy to see.
        val limit = (ext * 0.03).toFloat()
        val src = px.copyOf()
        for (y in 1 until size - 1) for (x in 1 until size - 1) {
            val i = y * size + x; val d = depth[i]
            val h = abs(2.0 * d - depth[i - 1] - depth[i + 1]); val w = abs(2.0 * d - depth[i - size] - depth[i + size])
            if (max(h, w) > limit) px[i] = 0xFF20303C.toInt() else px[i] = src[i]
        }
        return px
    }
}
