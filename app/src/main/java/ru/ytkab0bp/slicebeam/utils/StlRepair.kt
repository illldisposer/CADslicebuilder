package ru.ytkab0bp.slicebeam.utils

import android.util.Log
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * CADslicebuilder: closes small openings in imported STL meshes so boolean tools (drill, cut,
 * union) accept them. Welds duplicate vertices, drops degenerate and duplicate triangles and
 * fills every boundary loop with a triangle fan. The repaired copy keeps the original file name.
 */
object StlRepair {
    class Result(val file: File, val holesFilled: Int, val trianglesRemoved: Int) {
        val changed: Boolean get() = holesFilled > 0 || trianglesRemoved > 0
    }

    /** Above this size the file is loaded unchanged to protect memory on phones. */
    private const val MAX_FILE_BYTES = 120L * 1024 * 1024
    private const val WELD = 1e-3

    fun prepare(source: File, workDir: File): Result {
        if (!source.name.endsWith(".stl", ignoreCase = true) || source.length() > MAX_FILE_BYTES) {
            return Result(source, 0, 0)
        }
        return try {
            repair(source, workDir)
        } catch (e: Throwable) {
            Log.w("StlRepair", "Repair skipped for ${source.name}", e)
            Result(source, 0, 0)
        }
    }

    private fun repair(source: File, workDir: File): Result {
        val raw = readTriangles(source) ?: return Result(source, 0, 0)
        val triCount = raw.size / 9

        // Weld vertices.
        val index = HashMap<Long, Int>(triCount * 2)
        val vx = FloatArrayList(); val vy = FloatArrayList(); val vz = FloatArrayList()
        fun key(x: Float, y: Float, z: Float): Long {
            val qx = Math.round(x / WELD) and 0x1FFFFFL
            val qy = Math.round(y / WELD) and 0x1FFFFFL
            val qz = Math.round(z / WELD) and 0x1FFFFFL
            return (qx shl 42) or (qy shl 21) or qz
        }
        val faces = IntArray(triCount * 3)
        for (t in 0 until triCount) for (c in 0 until 3) {
            val o = t * 9 + c * 3
            val k = key(raw[o], raw[o + 1], raw[o + 2])
            faces[t * 3 + c] = index.getOrPut(k) {
                vx.add(raw[o]); vy.add(raw[o + 1]); vz.add(raw[o + 2]); vx.size - 1
            }
        }

        // Drop degenerate and duplicate triangles.
        val kept = IntArrayList()
        val seen = HashSet<Triple<Int, Int, Int>>(triCount * 2)
        var removed = 0
        for (t in 0 until triCount) {
            val a = faces[t * 3]; val b = faces[t * 3 + 1]; val c = faces[t * 3 + 2]
            if (a == b || b == c || a == c) { removed++; continue }
            val s = intArrayOf(a, b, c).also { it.sort() }
            if (!seen.add(Triple(s[0], s[1], s[2]))) { removed++; continue }
            kept.add(a); kept.add(b); kept.add(c)
        }

        // Boundary edges are used by exactly one triangle.
        val edgeUse = HashMap<Long, Int>(kept.size * 2)
        fun ekey(a: Int, b: Int): Long = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
        for (i in 0 until kept.size step 3) for (e in 0 until 3) {
            val a = kept[i + e]; val b = kept[i + (e + 1) % 3]
            edgeUse[ekey(a, b)] = (edgeUse[ekey(a, b)] ?: 0) + 1
        }
        // Fill direction is the reverse of the boundary half-edge: (b -> a).
        val next = HashMap<Int, ArrayDeque<Int>>()
        var boundary = 0
        for (i in 0 until kept.size step 3) for (e in 0 until 3) {
            val a = kept[i + e]; val b = kept[i + (e + 1) % 3]
            if (edgeUse[ekey(a, b)] == 1) {
                next.getOrPut(b) { ArrayDeque() }.add(a)
                boundary++
            }
        }
        var holes = 0
        if (boundary > 0) {
            while (true) {
                val start = next.entries.firstOrNull { it.value.isNotEmpty() }?.key ?: break
                val loop = ArrayList<Int>()
                var cur = start
                var guard = 0
                while (guard++ <= boundary) {
                    loop.add(cur)
                    val q = next[cur] ?: break
                    if (q.isEmpty()) break
                    cur = q.removeFirst()
                    if (cur == start) break
                }
                if (cur != start || loop.size < 3) continue
                holes++
                if (loop.size == 3) {
                    kept.add(loop[0]); kept.add(loop[1]); kept.add(loop[2])
                } else {
                    var cx = 0.0; var cy = 0.0; var cz = 0.0
                    for (v in loop) { cx += vx[v]; cy += vy[v]; cz += vz[v] }
                    vx.add((cx / loop.size).toFloat()); vy.add((cy / loop.size).toFloat()); vz.add((cz / loop.size).toFloat())
                    val center = vx.size - 1
                    for (j in loop.indices) {
                        kept.add(loop[j]); kept.add(loop[(j + 1) % loop.size]); kept.add(center)
                    }
                }
            }
        }
        if (holes == 0 && removed == 0) return Result(source, 0, 0)

        val dir = File(workDir, "stl_repair").apply { mkdirs() }
        val out = File(dir, source.name)
        writeBinary(out, kept, vx, vy, vz)
        Log.i("StlRepair", "${source.name}: $holes holes filled, $removed triangles removed")
        return Result(out, holes, removed)
    }

    private fun readTriangles(file: File): FloatArray? {
        val size = file.length()
        val header = ByteArray(84)
        DataInputStream(FileInputStream(file)).use { it.readFully(header, 0, minOf(84L, size).toInt()) }
        val count = ByteBuffer.wrap(header, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
        if (size >= 84 && 84 + count * 50 == size) {
            val data = FloatArray((count * 9).toInt())
            DataInputStream(FileInputStream(file).buffered(1 shl 16)).use { input ->
                input.skipBytes(84)
                val rec = ByteArray(50)
                val bb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
                for (t in 0 until count.toInt()) {
                    input.readFully(rec)
                    for (k in 0 until 9) data[t * 9 + k] = bb.getFloat(12 + k * 4)
                }
            }
            return data
        }
        // ASCII STL
        val list = FloatArrayList()
        file.bufferedReader().useLines { lines ->
            for (line in lines) {
                val s = line.trim()
                if (!s.startsWith("vertex", ignoreCase = true)) continue
                val p = s.split(Regex("\\s+"))
                if (p.size < 4) return null
                list.add(p[1].toFloat()); list.add(p[2].toFloat()); list.add(p[3].toFloat())
            }
        }
        if (list.size == 0 || list.size % 9 != 0) return null
        return list.toArray()
    }

    private fun writeBinary(out: File, f: IntArrayList, vx: FloatArrayList, vy: FloatArrayList, vz: FloatArrayList) {
        val tris = f.size / 3
        BufferedOutputStream(FileOutputStream(out), 1 shl 16).use { os ->
            val head = ByteBuffer.allocate(84).order(ByteOrder.LITTLE_ENDIAN)
            head.put("CADslicebuilder repaired STL".toByteArray().copyOf(80))
            head.putInt(tris)
            os.write(head.array())
            val rec = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
            for (t in 0 until tris) {
                val a = f[t * 3]; val b = f[t * 3 + 1]; val c = f[t * 3 + 2]
                val ux = vx[b] - vx[a]; val uy = vy[b] - vy[a]; val uz = vz[b] - vz[a]
                val wx = vx[c] - vx[a]; val wy = vy[c] - vy[a]; val wz = vz[c] - vz[a]
                var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len > 0f) { nx /= len; ny /= len; nz /= len }
                rec.clear()
                rec.putFloat(nx); rec.putFloat(ny); rec.putFloat(nz)
                for (v in intArrayOf(a, b, c)) { rec.putFloat(vx[v]); rec.putFloat(vy[v]); rec.putFloat(vz[v]) }
                rec.putShort(0)
                os.write(rec.array())
            }
        }
    }

    private class FloatArrayList {
        private var data = FloatArray(1024)
        var size = 0; private set
        fun add(v: Float) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
        operator fun get(i: Int) = data[i]
        fun toArray() = data.copyOf(size)
    }

    private class IntArrayList {
        private var data = IntArray(1024)
        var size = 0; private set
        fun add(v: Int) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
        operator fun get(i: Int) = data[i]
    }
}
