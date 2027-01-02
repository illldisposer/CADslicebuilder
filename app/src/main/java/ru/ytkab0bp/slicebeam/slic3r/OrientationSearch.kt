package ru.ytkab0bp.slicebeam.slic3r

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Looks for the pose of an object that needs the least filament, supports and brim included, and that
 * fits into the print volume. The model itself always weighs the same, so only what is printed on top
 * of it is compared. Works on plain triangles, 9 numbers each, and never scales.
 */
internal class OrientationSearch(private val triangles: FloatArray, private val volume: Volume, private val print: Print = Print()) {
    class Volume(val width: Double, val depth: Double, val height: Double, val round: Boolean = false)

    /** What the print settings say about supports and brim. */
    class Print(
        /** Surfaces flatter than this need support, measured from the horizontal. */
        val supportAngle: Double = 30.0,
        /** Share of the space below an overhang that is really filled. */
        val supportDensity: Double = 0.18,
        val brimWidth: Double = 5.0,
    )

    class Cost(val support: Double, val brim: Double, val risk: Double, val height: Double) {
        /** Cubic millimetres of plastic. [risk] stands for a wobbly stand that would call for more. */
        val total: Double get() = support + brim + risk + height * 0.3
    }

    /** [rotation] is row by row and turns the object as it stands now. */
    class Pose(val rotation: DoubleArray, val cost: Cost, val size: DoubleArray, val fits: Boolean)

    private val count = triangles.size / 9
    private val modelVolume: Double
    private val outward: Double
    private val weight: DoubleArray
    private val corners: List<DoubleArray>
    private val minSin = cos(Math.toRadians(print.supportAngle.coerceIn(1.0, 89.0)))

    init {
        var signed = 0.0
        val moment = DoubleArray(3)
        for (t in 0 until count) {
            val i = t * 9
            val ax = triangles[i].toDouble(); val ay = triangles[i + 1].toDouble(); val az = triangles[i + 2].toDouble()
            val bx = triangles[i + 3].toDouble(); val by = triangles[i + 4].toDouble(); val bz = triangles[i + 5].toDouble()
            val cx = triangles[i + 6].toDouble(); val cy = triangles[i + 7].toDouble(); val cz = triangles[i + 8].toDouble()
            val part = ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx)
            signed += part
            moment[0] += part * (ax + bx + cx) / 4; moment[1] += part * (ay + by + cy) / 4; moment[2] += part * (az + bz + cz) / 4
        }
        modelVolume = abs(signed) / 6
        // A mirrored part lists its triangles the other way round.
        outward = if (signed < 0) -1.0 else 1.0
        corners = outerPoints(sphere(400))
        // The centre of gravity; an open mesh can give nonsense, then the middle has to do.
        weight = DoubleArray(3) { axis ->
            val low = corners.minOfOrNull { it[axis] } ?: 0.0
            val high = corners.maxOfOrNull { it[axis] } ?: 0.0
            (moment[axis] / signed).takeIf { it in low..high } ?: ((low + high) / 2)
        }
    }

    /** The best pose, or null for an object without surface. Stops early at [deadline] (System.nanoTime). */
    fun best(deadline: Long = Long.MAX_VALUE): Pose? {
        if (count == 0 || corners.isEmpty()) return null
        val downs = candidates()
        var tries = fitting(downs, print.brimWidth).ifEmpty { fitting(downs, 0.0) }
        // Long parts sometimes only go in at a slant.
        if (tries.isEmpty()) tries = fitting(sphere(1500), 0.0)
        val fits = tries.isNotEmpty()
        if (!fits) {
            val closest = downs.map { upright(it) }.minBy(::excess)
            return Pose(closest, cost(closest), extent(closest), false)
        }
        val order = tries.sortedBy { if (isIdentity(it)) -1.0 else estimate(it) }
        var best: Pose? = null
        var bestTotal = Double.MAX_VALUE
        for ((n, rotation) in order.withIndex()) {
            if (n >= MAX_EXACT || n > 2 && System.nanoTime() > deadline) break
            val cost = cost(rotation)
            // Turning an object needs a reason: a tie leaves it as it stands.
            val total = if (isIdentity(rotation)) cost.total * 0.97 - 1 else cost.total
            if (total < bestTotal) {
                bestTotal = total
                best = Pose(rotation, cost, extent(rotation), true)
            }
        }
        return best
    }

    /** Directions of the object that may point down. */
    private fun candidates(): List<DoubleArray> {
        val found = ArrayList<DoubleArray>()
        fun add(d: DoubleArray) {
            if (found.none { it[0] * d[0] + it[1] * d[1] + it[2] * d[2] > 0.9995 }) found += d
        }
        add(doubleArrayOf(0.0, 0.0, -1.0))
        add(doubleArrayOf(0.0, 0.0, 1.0))
        add(doubleArrayOf(1.0, 0.0, 0.0)); add(doubleArrayOf(-1.0, 0.0, 0.0))
        add(doubleArrayOf(0.0, 1.0, 0.0)); add(doubleArrayOf(0.0, -1.0, 0.0))
        largeFaces(30).forEach(::add)
        restingFaces(30).forEach(::add)
        sphere(160).forEach(::add)
        return found
    }

    private fun fitting(downs: List<DoubleArray>, margin: Double): List<DoubleArray> = downs.mapNotNull { down ->
        val upright = upright(down)
        val size = extent(upright)
        if (size[2] > volume.height + EPS) return@mapNotNull null
        if (room(upright, margin) >= -EPS) return@mapNotNull upright
        // Turning on the spot costs nothing, take the angle with the most room around the object.
        (1 until 36).map { turned(upright, Math.toRadians(it * 5.0)) }.maxBy { room(it, margin) }.takeIf { room(it, margin) >= -EPS }
    }

    /** Space left at the tightest side of the plate, negative when it sticks out. */
    private fun room(rotation: DoubleArray, margin: Double): Double {
        val size = extent(rotation)
        if (!volume.round) return min(volume.width - size[0], volume.depth - size[1]) - 2 * margin
        var far = 0.0
        for (p in corners) {
            val x = rotation[0] * p[0] + rotation[1] * p[1] + rotation[2] * p[2] - size[3]
            val y = rotation[3] * p[0] + rotation[4] * p[1] + rotation[5] * p[2] - size[4]
            far = max(far, sqrt(x * x + y * y))
        }
        return min(volume.width, volume.depth) - 2 * far - 2 * margin
    }

    private fun excess(rotation: DoubleArray): Double =
        max(0.0, -room(rotation, 0.0)) + max(0.0, extent(rotation)[2] - volume.height)

    /** Width, depth, height and the middle in x and y. */
    private fun extent(r: DoubleArray): DoubleArray {
        val low = DoubleArray(3) { Double.MAX_VALUE }
        val high = DoubleArray(3) { -Double.MAX_VALUE }
        for (p in corners) for (axis in 0..2) {
            val v = r[axis * 3] * p[0] + r[axis * 3 + 1] * p[1] + r[axis * 3 + 2] * p[2]
            if (v < low[axis]) low[axis] = v
            if (v > high[axis]) high[axis] = v
        }
        return doubleArrayOf(high[0] - low[0], high[1] - low[1], high[2] - low[2], (high[0] + low[0]) / 2, (high[1] + low[1]) / 2)
    }

    /** Quick guess from a part of the triangles; only sorts the poses for the exact look. */
    private fun estimate(r: DoubleArray): Double {
        val floor = corners.minOf { r[6] * it[0] + r[7] * it[1] + r[8] * it[2] }
        val step = max(1, count / 12_000)
        var support = 0.0
        var contact = 0.0
        for (t in 0 until count step step) {
            val i = t * 9
            val n = normal(i)
            val down = -(r[6] * n[0] + r[7] * n[1] + r[8] * n[2]) * outward
            val length = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (length <= 0 || down < minSin * length) continue
            val z = (height(r, i) + height(r, i + 3) + height(r, i + 6)) / 3 - floor
            if (z < CONTACT) contact += down / 2 else support += down / 2 * (z * print.supportDensity + INTERFACE)
        }
        return support * step + loose(contact * step)
    }

    /** What it stands on, compared with its own size. */
    private fun hold(contact: Double) = contact / max(Math.cbrt(modelVolume * modelVolume), 1e-6)

    /** Price of a small first layer that comes off the plate easily. */
    private fun loose(contact: Double) = modelVolume * 0.1 * (1 - hold(contact) / 0.25).coerceIn(0.0, 1.0)

    private fun height(r: DoubleArray, i: Int) = r[6] * triangles[i] + r[7] * triangles[i + 1] + r[8] * triangles[i + 2]

    /** Cross product of two sides: direction of the surface, twice its area long. */
    private fun normal(i: Int): DoubleArray {
        val ux = (triangles[i + 3] - triangles[i]).toDouble(); val uy = (triangles[i + 4] - triangles[i + 1]).toDouble(); val uz = (triangles[i + 5] - triangles[i + 2]).toDouble()
        val vx = (triangles[i + 6] - triangles[i]).toDouble(); val vy = (triangles[i + 7] - triangles[i + 1]).toDouble(); val vz = (triangles[i + 8] - triangles[i + 2]).toDouble()
        return doubleArrayOf(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx)
    }

    /**
     * Looks straight through the object on a fine grid. Every ray lists where it enters and leaves the
     * material, so supports that stand on the object itself count only down to there.
     */
    fun cost(r: DoubleArray): Cost {
        val size = extent(r)
        val cell = max(max(size[0], size[1]) / GRID, 0.3)
        val columns = (size[0] / cell).toInt() + 1
        val rows = (size[1] / cell).toInt() + 1
        val left = size[3] - size[0] / 2
        val front = size[4] - size[1] / 2
        val floor = corners.minOf { r[6] * it[0] + r[7] * it[1] + r[8] * it[2] }
        var hits = LongArray(4096)
        var used = 0
        for (t in 0 until count) {
            val i = t * 9
            val ax = r[0] * triangles[i] + r[1] * triangles[i + 1] + r[2] * triangles[i + 2] - left
            val bx = r[0] * triangles[i + 3] + r[1] * triangles[i + 4] + r[2] * triangles[i + 5] - left
            val cx = r[0] * triangles[i + 6] + r[1] * triangles[i + 7] + r[2] * triangles[i + 8] - left
            val firstColumn = max(0, Math.ceil(min(ax, min(bx, cx)) / cell - 0.5).toInt())
            val lastColumn = min(columns - 1, Math.floor(max(ax, max(bx, cx)) / cell - 0.5).toInt())
            if (firstColumn > lastColumn) continue
            val ay = r[3] * triangles[i] + r[4] * triangles[i + 1] + r[5] * triangles[i + 2] - front
            val by = r[3] * triangles[i + 3] + r[4] * triangles[i + 4] + r[5] * triangles[i + 5] - front
            val cy = r[3] * triangles[i + 6] + r[4] * triangles[i + 7] + r[5] * triangles[i + 8] - front
            val firstRow = max(0, Math.ceil(min(ay, min(by, cy)) / cell - 0.5).toInt())
            val lastRow = min(rows - 1, Math.floor(max(ay, max(by, cy)) / cell - 0.5).toInt())
            if (firstRow > lastRow) continue
            val turn = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay)
            if (abs(turn) < 1e-12) continue
            val az = height(r, i) - floor; val bz = height(r, i + 3) - floor; val cz = height(r, i + 6) - floor
            val enters = turn * outward < 0
            val slopeX = ((bz - az) * (cy - ay) - (cz - az) * (by - ay)) / turn
            val slopeY = ((bx - ax) * (cz - az) - (cx - ax) * (bz - az)) / turn
            val steep = 1 / sqrt(1 + slopeX * slopeX + slopeY * slopeY) < minSin
            for (row in firstRow..lastRow) {
                val y = (row + 0.5) * cell
                for (column in firstColumn..lastColumn) {
                    val x = (column + 0.5) * cell
                    val inA = side(bx, by, cx, cy, x, y, turn)
                    val inB = side(cx, cy, ax, ay, x, y, turn)
                    val inC = side(ax, ay, bx, by, x, y, turn)
                    if (!(inA && inB && inC)) continue
                    val z = az + slopeX * (x - ax) + slopeY * (y - ay)
                    if (used == hits.size) hits = hits.copyOf(used * 2)
                    val fine = (z * 1000).toLong().coerceIn(0, 0x3FFFFFFF)
                    // Leaving sorts before entering at the same height, so touching parts leave no gap.
                    hits[used++] = ((row.toLong() * columns + column) shl 34) or (fine shl 2) or (if (enters) 2L else 0L) or (if (enters && !steep) 1L else 0L)
                }
            }
        }
        hits.sort(0, used)
        var support = 0.0
        val standing = BooleanArray(rows * columns)
        var contact = 0
        var at = 0
        while (at < used) {
            val ray = hits[at] ushr 34
            var depth = 0
            var ground = 0.0
            while (at < used && hits[at] ushr 34 == ray) {
                val hit = hits[at++]
                val z = (hit ushr 2 and 0xFFFFFFFFL) / 1000.0
                if (hit and 2L != 0L) {
                    if (depth++ == 0) {
                        if (z < CONTACT) { standing[ray.toInt()] = true; contact++ }
                        else if (hit and 1L != 0L && z - ground > MIN_GAP) support += (z - ground) * print.supportDensity + INTERFACE
                    }
                } else if (depth > 0 && --depth == 0) ground = z
            }
        }
        val area = cell * cell
        var edge = 0
        for (row in 0 until rows) for (column in 0 until columns) if (standing[row * columns + column]) {
            if (row == 0 || !standing[(row - 1) * columns + column]) edge++
            if (row == rows - 1 || !standing[(row + 1) * columns + column]) edge++
            if (column == 0 || !standing[row * columns + column - 1]) edge++
            if (column == columns - 1 || !standing[row * columns + column + 1]) edge++
        }
        // How far the centre of gravity is from the nearest side it could fall over, seen from its height.
        val middleX = r[0] * weight[0] + r[1] * weight[1] + r[2] * weight[2] - left
        val middleY = r[3] * weight[0] + r[4] * weight[1] + r[5] * weight[2] - front
        val middleZ = r[6] * weight[0] + r[7] * weight[1] + r[8] * weight[2] - floor
        val reach = DoubleArray(FALLS.size) { -Double.MAX_VALUE }
        for (row in 0 until rows) for (column in 0 until columns) if (standing[row * columns + column]) {
            val x = (column + 0.5) * cell - middleX
            val y = (row + 0.5) * cell - middleY
            for ((k, d) in FALLS.withIndex()) reach[k] = max(reach[k], x * d[0] + y * d[1])
        }
        val lever = middleZ / max(reach.min() + cell / 2, 0.5)
        return Cost(
            support = support * area,
            brim = if (lever > 3 || hold(contact * area) < 0.1) edge * cell * print.brimWidth * 0.2 else 0.0,
            // A part that falls over or comes loose costs all of its filament.
            risk = modelVolume * (0.1 * (lever - 2.5) / 2.5).coerceIn(0.0, 1.0) + loose(contact * area),
            height = size[2],
        )
    }

    /** A point on a shared edge belongs to exactly one of the two triangles. */
    private fun side(x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double, turn: Double): Boolean {
        val value = ((x2 - x1) * (y - y1) - (x - x1) * (y2 - y1)) * (if (turn > 0) 1 else -1)
        if (value != 0.0) return value > 0
        val dx = (x2 - x1) * (if (turn > 0) 1 else -1)
        val dy = (y2 - y1) * (if (turn > 0) 1 else -1)
        return dy < 0 || dy == 0.0 && dx > 0
    }

    /** Directions with the most surface, where flat faces show up. */
    private fun largeFaces(limit: Int): List<DoubleArray> {
        val groups = HashMap<Int, DoubleArray>()
        for (t in 0 until count) {
            val n = normal(t * 9)
            val length = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (length < 1e-9) continue
            fun part(v: Double) = Math.round(v / length * outward * 20).toInt() + 20
            val sum = groups.getOrPut(part(n[0]) * 1681 + part(n[1]) * 41 + part(n[2])) { DoubleArray(4) }
            for (axis in 0..2) sum[axis] += n[axis] * outward
            sum[3] += length
        }
        return groups.values.sortedByDescending { it[3] }.take(limit).mapNotNull(::unit)
    }

    /** Sides of the convex hull: there the object rests by itself, also on separate feet. */
    private fun restingFaces(limit: Int): List<DoubleArray> {
        val p = corners
        if (p.size < 4) return emptyList()
        class Face(val a: Int, val b: Int, val c: Int, val n: DoubleArray, val d: Double)
        fun face(a: Int, b: Int, c: Int): Face {
            val u = DoubleArray(3) { p[b][it] - p[a][it] }
            val v = DoubleArray(3) { p[c][it] - p[a][it] }
            val n = doubleArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
            return Face(a, b, c, n, n[0] * p[a][0] + n[1] * p[a][1] + n[2] * p[a][2])
        }
        fun above(f: Face, q: DoubleArray) = f.n[0] * q[0] + f.n[1] * q[1] + f.n[2] * q[2] - f.d
        fun length(n: DoubleArray) = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
        val b = p.indices.maxBy { i -> (0..2).sumOf { (p[i][it] - p[0][it]) * (p[i][it] - p[0][it]) } }
        val c = p.indices.maxBy { length(face(0, b, it).n) }
        val base = face(0, b, c)
        if (length(base.n) < 1e-9) return emptyList()
        val d = p.indices.maxBy { abs(above(base, p[it])) }
        if (abs(above(base, p[d])) < 1e-6 * length(base.n)) return emptyList()
        var faces = if (above(base, p[d]) < 0) listOf(base, face(0, d, b), face(b, d, c), face(c, d, 0))
        else listOf(face(0, c, b), face(0, b, d), face(b, c, d), face(c, 0, d))
        for (q in p.indices) {
            val (seen, kept) = faces.partition { above(it, p[q]) > 1e-7 * (1 + length(it.n)) }
            if (seen.isEmpty()) continue
            val edges = LinkedHashSet<Pair<Int, Int>>()
            for (f in seen) for (e in listOf(f.a to f.b, f.b to f.c, f.c to f.a)) if (!edges.remove(e.second to e.first)) edges += e
            faces = kept + edges.map { face(it.first, it.second, q) }
        }
        val groups = ArrayList<DoubleArray>()
        for (f in faces) {
            val size = length(f.n)
            if (size < 1e-9) continue
            val same = groups.firstOrNull { g -> (0..2).sumOf { g[it] * f.n[it] } > 0.999 * length(g) * size }
            if (same == null) groups += doubleArrayOf(f.n[0], f.n[1], f.n[2], size)
            else { for (axis in 0..2) same[axis] += f.n[axis]; same[3] += size }
        }
        return groups.sortedByDescending { it[3] }.take(limit).mapNotNull(::unit)
    }

    /** The outermost points; they decide the size in every pose. */
    private fun outerPoints(directions: List<DoubleArray>): List<DoubleArray> {
        if (count == 0) return emptyList()
        // Points that are outermost somewhere stay; a coarse first look sorts out most of a large mesh.
        val best = DoubleArray(directions.size) { -Double.MAX_VALUE }
        val index = IntArray(directions.size)
        val axes = directions.take(0) + listOf(
            doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(-1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0),
            doubleArrayOf(0.0, -1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.0, 0.0, -1.0),
        )
        val axisBest = DoubleArray(6) { -Double.MAX_VALUE }
        val axisIndex = IntArray(6)
        val few = count * 3 <= 20_000
        // Farthest point of every small box seen from the middle: an outermost point is always among them.
        val picked: IntArray
        for (v in 0 until count * 3) for ((k, d) in axes.withIndex()) {
            val value = dot(d, v)
            if (value > axisBest[k]) { axisBest[k] = value; axisIndex[k] = v }
        }
        if (few) picked = IntArray(count * 3) { it } else {
            val middle = DoubleArray(3) { (axisBest[it * 2] - axisBest[it * 2 + 1]) / 2 }
            val cells = 48
            val farthest = IntArray(6 * cells * cells) { -1 }
            val distance = DoubleArray(farthest.size)
            for (v in 0 until count * 3) {
                val x = triangles[v * 3] - middle[0]; val y = triangles[v * 3 + 1] - middle[1]; val z = triangles[v * 3 + 2] - middle[2]
                val ax = abs(x); val ay = abs(y); val az = abs(z)
                val m = max(ax, max(ay, az))
                if (m <= 0) continue
                val side: Int; val s: Double; val t: Double
                if (m == ax) { side = if (x > 0) 0 else 1; s = y / m; t = z / m }
                else if (m == ay) { side = if (y > 0) 2 else 3; s = x / m; t = z / m }
                else { side = if (z > 0) 4 else 5; s = x / m; t = y / m }
                val key = (side * cells + min(cells - 1, ((s + 1) / 2 * cells).toInt())) * cells + min(cells - 1, ((t + 1) / 2 * cells).toInt())
                val far = x * x + y * y + z * z
                if (far > distance[key]) { distance[key] = far; farthest[key] = v }
            }
            picked = farthest.filter { it >= 0 }.toIntArray()
        }
        for (v in picked) for ((k, d) in directions.withIndex()) {
            val value = dot(d, v)
            if (value > best[k]) { best[k] = value; index[k] = v }
        }
        val seen = HashSet<Triple<Float, Float, Float>>()
        return (axisIndex.toList() + index.toList()).mapNotNull { v ->
            val x = triangles[v * 3]; val y = triangles[v * 3 + 1]; val z = triangles[v * 3 + 2]
            if (seen.add(Triple(x, y, z))) doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble()) else null
        }
    }

    private fun dot(d: DoubleArray, v: Int) = d[0] * triangles[v * 3] + d[1] * triangles[v * 3 + 1] + d[2] * triangles[v * 3 + 2]

    companion object {
        private const val EPS = 1e-3
        private const val GRID = 110.0
        private val FALLS = List(16) { doubleArrayOf(cos(it * Math.PI / 8), sin(it * Math.PI / 8)) }
        private const val MAX_EXACT = 60
        /** First layer. */
        private const val CONTACT = 0.2
        private const val MIN_GAP = 0.3
        /** Dense layers between support and object. */
        private const val INTERFACE = 0.4

        private fun isIdentity(r: DoubleArray) = abs(r[0] - 1) + abs(r[4] - 1) + abs(r[8] - 1) < 1e-9

        private fun unit(v: DoubleArray): DoubleArray? {
            val length = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            return if (length < 1e-12) null else doubleArrayOf(v[0] / length, v[1] / length, v[2] / length)
        }

        /** Evenly spread directions. */
        private fun sphere(number: Int): List<DoubleArray> = List(number) { i ->
            val z = 1 - 2 * (i + 0.5) / number
            val ring = sqrt(1 - z * z)
            val angle = i * 2.399963229728653
            doubleArrayOf(ring * cos(angle), ring * sin(angle), z)
        }

        /** The shortest turn that makes [down] point to the plate. */
        fun upright(down: DoubleArray): DoubleArray {
            val c = -down[2]
            if (c < -1 + 1e-9) return doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0)
            // Axis = down x (0, 0, -1)
            val x = -down[1]
            val y = down[0]
            val k = 1 / (1 + c)
            return doubleArrayOf(c + x * x * k, x * y * k, y, x * y * k, c + y * y * k, -x, -y, x, c)
        }

        private fun turned(r: DoubleArray, angle: Double): DoubleArray {
            val c = cos(angle); val s = sin(angle)
            return doubleArrayOf(
                c * r[0] - s * r[3], c * r[1] - s * r[4], c * r[2] - s * r[5],
                s * r[0] + c * r[3], s * r[1] + c * r[4], s * r[2] + c * r[5],
                r[6], r[7], r[8],
            )
        }
    }
}
