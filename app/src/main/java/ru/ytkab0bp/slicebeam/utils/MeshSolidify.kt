package ru.ytkab0bp.slicebeam.utils

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * CADslicebuilder "Massiv machen": rebuilds any triangle soup (3D scans with holes, flipped or
 * self-intersecting faces) as a closed, manifold solid. Inside/outside is decided per voxel by
 * ray parity along X, Y and Z with a 2-of-3 vote, the voxel set is made well-composed (no
 * edge/corner-only contacts) and its boundary is extracted and Taubin-smoothed.
 */
object MeshSolidify {
    class Mesh(val v: FloatArray, val f: IntArray) {
        val triangleCount get() = f.size / 3
    }

    /** Upper bound of voxels to protect phone memory; the voxel size grows above it. */
    private const val MAX_VOXELS = 24_000_000L

    // ---------------------------------------------------------------- 3MF reading

    private class MeshObj(val v: FloatArray, val f: IntArray)
    private class Comp(val path: String?, val objectId: String, val m: DoubleArray)

    /** Reads every mesh of a 3MF (core + production extension) in world coordinates. */
    fun read3mf(file: File): Mesh? {
        ZipFile(file).use { zip ->
            val meshes = HashMap<String, MeshObj>()           // "path#id"
            val components = HashMap<String, List<Comp>>()   // "path#id"
            val build = ArrayList<Comp>()
            val mainPath = "/3D/3dmodel.model"
            for (entry in zip.entries()) {
                if (entry.isDirectory || !entry.name.endsWith(".model", ignoreCase = true)) continue
                val path = "/" + entry.name.trimStart('/')
                zip.getInputStream(entry).use { input ->
                    val p = Xml.newPullParser()
                    p.setInput(input, null)
                    var objectId: String? = null
                    val verts = FloatList(); val tris = IntList()
                    var comps: ArrayList<Comp>? = null
                    var inBuild = false
                    var ev = p.eventType
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        if (ev == XmlPullParser.START_TAG) {
                            when (p.name) {
                                "object" -> { objectId = p.getAttributeValue(null, "id"); verts.clear(); tris.clear(); comps = null }
                                "vertex" -> {
                                    verts.add(p.getAttributeValue(null, "x").toFloat())
                                    verts.add(p.getAttributeValue(null, "y").toFloat())
                                    verts.add(p.getAttributeValue(null, "z").toFloat())
                                }
                                "triangle" -> {
                                    tris.add(p.getAttributeValue(null, "v1").toInt())
                                    tris.add(p.getAttributeValue(null, "v2").toInt())
                                    tris.add(p.getAttributeValue(null, "v3").toInt())
                                }
                                "components" -> comps = ArrayList()
                                "component" -> comps?.add(Comp(attr(p, "path"), p.getAttributeValue(null, "objectid"), transform(p)))
                                "build" -> inBuild = true
                                "item" -> if (inBuild) build.add(Comp(attr(p, "path"), p.getAttributeValue(null, "objectid"), transform(p)))
                            }
                        } else if (ev == XmlPullParser.END_TAG) {
                            when (p.name) {
                                "object" -> {
                                    val id = objectId
                                    if (id != null) {
                                        if (tris.size > 0) meshes["$path#$id"] = MeshObj(verts.toArray(), tris.toArray())
                                        comps?.let { components["$path#$id"] = it }
                                    }
                                    objectId = null
                                }
                                "build" -> inBuild = false
                            }
                        }
                        ev = p.next()
                    }
                }
            }
            val outV = FloatList(); val outF = IntList()
            fun emit(key: String, m: DoubleArray, depth: Int) {
                if (depth > 8) return
                meshes[key]?.let { mesh ->
                    val base = outV.size / 3
                    for (i in 0 until mesh.v.size / 3) {
                        val x = mesh.v[i * 3].toDouble(); val y = mesh.v[i * 3 + 1].toDouble(); val z = mesh.v[i * 3 + 2].toDouble()
                        outV.add((x * m[0] + y * m[3] + z * m[6] + m[9]).toFloat())
                        outV.add((x * m[1] + y * m[4] + z * m[7] + m[10]).toFloat())
                        outV.add((x * m[2] + y * m[5] + z * m[8] + m[11]).toFloat())
                    }
                    for (idx in mesh.f) outF.add(base + idx)
                }
                val file = key.substringBefore('#')
                components[key]?.forEach { c -> emit("${c.path ?: file}#${c.objectId}", mul(c.m, m), depth + 1) }
            }
            if (build.isEmpty()) meshes.keys.forEach { emit(it, identity(), 0) }
            else build.forEach { emit("${it.path ?: mainPath}#${it.objectId}", it.m, 0) }
            if (outF.size == 0) return null
            return Mesh(outV.toArray(), outF.toArray())
        }
    }

    private fun attr(p: XmlPullParser, local: String): String? {
        for (i in 0 until p.attributeCount) if (p.getAttributeName(i).substringAfter(':') == local) return p.getAttributeValue(i)
        return null
    }

    private fun identity() = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)

    private fun transform(p: XmlPullParser): DoubleArray {
        val t = p.getAttributeValue(null, "transform") ?: return identity()
        val n = t.trim().split(Regex("\\s+")).mapNotNull { it.toDoubleOrNull() }
        return if (n.size == 12) n.toDoubleArray() else identity()
    }

    /** 3MF row-vector matrices: applying a then b equals a * b. */
    private fun mul(a: DoubleArray, b: DoubleArray): DoubleArray {
        val r = DoubleArray(12)
        for (row in 0 until 4) for (col in 0 until 3) {
            var s = if (row == 3) b[9 + col] else 0.0
            for (k in 0 until 3) s += a[row * 3 + k] * b[k * 3 + col]
            r[row * 3 + col] = s
        }
        return r
    }

    // ---------------------------------------------------------------- solidify

    fun solidify(mesh: Mesh, requestedVoxel: Double, progress: (Float) -> Unit): Mesh {
        val v = mesh.v
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until v.size / 3) {
            minX = min(minX, v[i * 3]); maxX = max(maxX, v[i * 3])
            minY = min(minY, v[i * 3 + 1]); maxY = max(maxY, v[i * 3 + 1])
            minZ = min(minZ, v[i * 3 + 2]); maxZ = max(maxZ, v[i * 3 + 2])
        }
        var h = requestedVoxel
        fun dims(h: Double) = longArrayOf(
            ceil((maxX - minX) / h).toLong() + 4, ceil((maxY - minY) / h).toLong() + 4, ceil((maxZ - minZ) / h).toLong() + 4)
        var d = dims(h)
        while (d[0] * d[1] * d[2] > MAX_VOXELS) { h *= 1.1; d = dims(h) }
        val nx = d[0].toInt(); val ny = d[1].toInt(); val nz = d[2].toInt()
        val origin = doubleArrayOf(minX - 2 * h, minY - 2 * h, minZ - 2 * h)
        val n = intArrayOf(nx, ny, nz)
        val votes = ByteArray(nx * ny * nz)
        fun idx(i: Int, j: Int, k: Int) = (i * ny + j) * nz + k

        // Ray parity along each axis c, with columns over the other two axes a, b.
        for (c in 0 until 3) {
            val a = (c + 1) % 3; val b = (c + 2) % 3
            val na = n[a]; val nb = n[b]; val nc = n[c]
            val counts = IntArray(na * nb + 1)
            // Slight irrational offsets keep rays off shared edges and vertices.
            val ja = 0.5 + 0.0137; val jb = 0.5 + 0.0071
            fun forEachHit(fn: (Int, Float) -> Unit) {
                val f = mesh.f
                for (t in 0 until f.size / 3) {
                    val p0 = f[t * 3] * 3; val p1 = f[t * 3 + 1] * 3; val p2 = f[t * 3 + 2] * 3
                    val a0 = (v[p0 + a] - origin[a]) / h; val a1 = (v[p1 + a] - origin[a]) / h; val a2 = (v[p2 + a] - origin[a]) / h
                    val b0 = (v[p0 + b] - origin[b]) / h; val b1 = (v[p1 + b] - origin[b]) / h; val b2 = (v[p2 + b] - origin[b]) / h
                    val den = (b1 - b2) * (a0 - a2) + (a2 - a1) * (b0 - b2)
                    if (kotlin.math.abs(den) < 1e-12) continue
                    val i0 = max(0, ceil(min(a0, min(a1, a2)) - ja).toInt()); val i1 = min(na - 1, floor(max(a0, max(a1, a2)) - ja).toInt())
                    val j0 = max(0, ceil(min(b0, min(b1, b2)) - jb).toInt()); val j1 = min(nb - 1, floor(max(b0, max(b1, b2)) - jb).toInt())
                    for (i in i0..i1) for (j in j0..j1) {
                        val pa = i + ja; val pb = j + jb
                        val w0 = ((b1 - b2) * (pa - a2) + (a2 - a1) * (pb - b2)) / den
                        val w1 = ((b2 - b0) * (pa - a2) + (a0 - a2) * (pb - b2)) / den
                        val w2 = 1 - w0 - w1
                        if (w0 < 0 || w1 < 0 || w2 < 0) continue
                        val zc = (w0 * v[p0 + c] + w1 * v[p1 + c] + w2 * v[p2 + c] - origin[c]) / h
                        fn(i * nb + j, zc.toFloat())
                    }
                }
            }
            forEachHit { col, _ -> counts[col + 1]++ }
            for (i in 1..na * nb) counts[i] += counts[i - 1]
            val hits = FloatArray(counts[na * nb])
            val fill = counts.copyOf()
            forEachHit { col, z -> hits[fill[col]++] = z }
            for (col in 0 until na * nb) {
                val s = counts[col]; val e = counts[col + 1]
                if (e - s < 2) continue
                java.util.Arrays.sort(hits, s, e)
                val i = col / nb; val j = col % nb
                var k = s
                while (k + 1 < e) {
                    val from = max(0, ceil(hits[k] - 0.5).toInt()); val to = min(nc - 1, floor(hits[k + 1] - 0.5).toInt())
                    for (q in from..to) {
                        val g = IntArray(3); g[a] = i; g[b] = j; g[c] = q
                        val id = idx(g[0], g[1], g[2]); votes[id] = (votes[id] + 1).toByte()
                    }
                    k += 2
                }
            }
            progress(0.15f + 0.2f * (c + 1))
        }
        val solid = BooleanArray(votes.size) { votes[it] >= 2 }

        // Make the voxel set well-composed so the boundary is a 2-manifold.
        var changed = true; var passes = 0
        while (changed && passes++ < 20) {
            changed = false
            for (i in 0 until nx - 1) for (j in 0 until ny - 1) for (k in 0 until nz - 1) {
                var mask = 0
                for (q in 0 until 8) if (solid[idx(i + (q and 1), j + ((q shr 1) and 1), k + ((q shr 2) and 1))]) mask = mask or (1 shl q)
                if (mask == 0 || mask == 255) continue
                if (connected(mask) && connected(mask.inv() and 255)) continue
                for (q in 0 until 8) solid[idx(i + (q and 1), j + ((q shr 1) and 1), k + ((q shr 2) and 1))] = true
                changed = true
            }
        }
        progress(0.85f)

        // Boundary faces; corner vertices are shared by grid position.
        val vertexIds = HashMap<Long, Int>()
        val outV = FloatList(); val outF = IntList()
        fun vertex(i: Int, j: Int, k: Int): Int {
            val key = (i.toLong() * (ny + 1) + j) * (nz + 1) + k
            return vertexIds.getOrPut(key) {
                outV.add((origin[0] + i * h).toFloat()); outV.add((origin[1] + j * h).toFloat()); outV.add((origin[2] + k * h).toFloat())
                outV.size / 3 - 1
            }
        }
        val g = IntArray(3); val corner = IntArray(3); val quad = IntArray(4)
        val uv = arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 1))
        val dirs = intArrayOf(1, -1)
        for (i in 0 until nx) for (j in 0 until ny) for (k in 0 until nz) {
            if (!solid[idx(i, j, k)]) continue
            g[0] = i; g[1] = j; g[2] = k
            for (axis in 0 until 3) for (dir in dirs) {
                val ni = g[0] + if (axis == 0) dir else 0
                val nj = g[1] + if (axis == 1) dir else 0
                val nk = g[2] + if (axis == 2) dir else 0
                val outside = ni < 0 || nj < 0 || nk < 0 || ni >= nx || nj >= ny || nk >= nz || !solid[idx(ni, nj, nk)]
                if (!outside) continue
                val u = (axis + 1) % 3; val w = (axis + 2) % 3
                for (q in 0 until 4) {
                    corner[0] = g[0]; corner[1] = g[1]; corner[2] = g[2]
                    if (dir > 0) corner[axis] += 1
                    corner[u] += uv[q][0]; corner[w] += uv[q][1]
                    quad[q] = vertex(corner[0], corner[1], corner[2])
                }
                if (dir > 0) {
                    outF.add(quad[0]); outF.add(quad[1]); outF.add(quad[2])
                    outF.add(quad[0]); outF.add(quad[2]); outF.add(quad[3])
                } else {
                    outF.add(quad[0]); outF.add(quad[2]); outF.add(quad[1])
                    outF.add(quad[0]); outF.add(quad[3]); outF.add(quad[2])
                }
            }
        }
        val pos = outV.toArray(); val faces = outF.toArray()
        taubin(pos, faces, 6)
        progress(1f)
        return Mesh(pos, faces)
    }

    /** True when the set bits of a 2x2x2 block are face-connected inside the block. */
    private fun connected(mask: Int): Boolean {
        val start = Integer.numberOfTrailingZeros(mask)
        var seen = 1 shl start
        var stack = seen
        while (stack != 0) {
            val q = Integer.numberOfTrailingZeros(stack); stack = stack and (1 shl q).inv()
            for (bit in intArrayOf(1, 2, 4)) {
                val nq = q xor bit
                if ((mask shr nq) and 1 == 1 && (seen shr nq) and 1 == 0) { seen = seen or (1 shl nq); stack = stack or (1 shl nq) }
            }
        }
        return seen == mask
    }

    private fun taubin(p: FloatArray, f: IntArray, iterations: Int) {
        val vc = p.size / 3
        val deg = IntArray(vc + 1)
        for (t in 0 until f.size / 3) for (e in 0 until 3) deg[f[t * 3 + e] + 1] += 2
        for (i in 1..vc) deg[i] += deg[i - 1]
        val adj = IntArray(deg[vc]); val fill = deg.copyOf()
        for (t in 0 until f.size / 3) for (e in 0 until 3) {
            val a = f[t * 3 + e]; val b = f[t * 3 + (e + 1) % 3]
            adj[fill[a]++] = b; adj[fill[b]++] = a
        }
        val tmp = FloatArray(p.size)
        for (it in 0 until iterations * 2) {
            val factor = if (it % 2 == 0) 0.5f else -0.53f
            for (vtx in 0 until vc) {
                val s = deg[vtx]; val e = deg[vtx + 1]
                if (e == s) { for (c in 0 until 3) tmp[vtx * 3 + c] = p[vtx * 3 + c]; continue }
                for (c in 0 until 3) {
                    var sum = 0f
                    for (q in s until e) sum += p[adj[q] * 3 + c]
                    val avg = sum / (e - s)
                    tmp[vtx * 3 + c] = p[vtx * 3 + c] + factor * (avg - p[vtx * 3 + c])
                }
            }
            System.arraycopy(tmp, 0, p, 0, p.size)
        }
    }

    fun writeStl(mesh: Mesh, out: File) {
        val v = mesh.v; val f = mesh.f
        BufferedOutputStream(FileOutputStream(out), 1 shl 16).use { os ->
            val head = ByteBuffer.allocate(84).order(ByteOrder.LITTLE_ENDIAN)
            head.put("CADslicebuilder solid".toByteArray().copyOf(80)); head.putInt(f.size / 3)
            os.write(head.array())
            val rec = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
            for (t in 0 until f.size / 3) {
                val a = f[t * 3] * 3; val b = f[t * 3 + 1] * 3; val c = f[t * 3 + 2] * 3
                val ux = v[b] - v[a]; val uy = v[b + 1] - v[a + 1]; val uz = v[b + 2] - v[a + 2]
                val wx = v[c] - v[a]; val wy = v[c + 1] - v[a + 1]; val wz = v[c + 2] - v[a + 2]
                var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
                val len = sqrt(nx * nx + ny * ny + nz * nz); if (len > 0) { nx /= len; ny /= len; nz /= len }
                rec.clear(); rec.putFloat(nx); rec.putFloat(ny); rec.putFloat(nz)
                for (o in intArrayOf(a, b, c)) { rec.putFloat(v[o]); rec.putFloat(v[o + 1]); rec.putFloat(v[o + 2]) }
                rec.putShort(0); os.write(rec.array())
            }
        }
    }

    private class FloatList {
        private var d = FloatArray(4096); var size = 0; private set
        fun add(x: Float) { if (size == d.size) d = d.copyOf(size * 2); d[size++] = x }
        fun clear() { size = 0 }
        fun toArray() = d.copyOf(size)
    }

    private class IntList {
        private var d = IntArray(4096); var size = 0; private set
        fun add(x: Int) { if (size == d.size) d = d.copyOf(size * 2); d[size++] = x }
        fun clear() { size = 0 }
        fun toArray() = d.copyOf(size)
    }
}
