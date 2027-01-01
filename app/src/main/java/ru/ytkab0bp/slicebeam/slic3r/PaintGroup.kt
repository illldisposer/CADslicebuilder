package ru.ytkab0bp.slicebeam.slic3r

import android.util.Log
import ru.ytkab0bp.slicebeam.utils.Vec3d

/** Which parts each stroke changed, so that undo and redo work across all parts of a group. */
internal class PaintStrokes(private val limit: Int = 16) {
    private val done = ArrayDeque<List<Int>>()
    private val undone = ArrayDeque<List<Int>>()

    val next: List<Int>? get() = done.lastOrNull()
    val nextRedo: List<Int>? get() = undone.lastOrNull()

    fun finished(parts: List<Int>) {
        if (parts.isEmpty()) return
        done.addLast(parts)
        while (done.size > limit) done.removeFirst()
        undone.clear()
    }

    fun undo() { done.removeLastOrNull()?.let(undone::addLast) }
    fun redo() { undone.removeLastOrNull()?.let(done::addLast) }

    fun clear() {
        done.clear()
        undone.clear()
    }

    companion object {
        /** Independent of the order of the triangles, which the engine changes while it splits and joins them. */
        fun fingerprint(facets: FloatArray): Long {
            var sum = facets.size.toLong()
            for (facet in 0 until facets.size / 9) {
                var hash = 1125899906842597L
                for (i in 0 until 9) hash = hash * 31 + facets[facet * 9 + i].toRawBits()
                sum += hash xor (hash ushr 29)
            }
            return sum
        }
    }
}

/**
 * Everything that is painted in one go. The engine can only paint the first part of an object. A
 * group is therefore taken apart in a copy, where every part is an object with its own session, and
 * put together again when painting is finished. GL thread only.
 */
internal class PaintGroup private constructor(
    private val mode: Int,
    /** The taken-apart copy, null when the object is painted in place. */
    private val parts: Model?,
    private val source: Model,
    private val sourceIndex: Int,
    private val sessions: List<PaintSession>,
    private val surfaces: List<PaintSurface>?,
    /** True when a group could not be taken apart, so only its first part takes paint. */
    val firstPartOnly: Boolean,
) {
    class Touch(val part: Int, val facet: Int, val hit: DoubleArray, val camera: DoubleArray)

    val size: Int get() = sessions.size
    val grouped: Boolean get() = parts != null
    private val strokes = PaintStrokes()
    private val before = HashMap<Int, Long>()
    private var strokeFilament = 0
    private var changed = false
    private val meshes = HashMap<Int, FloatArray>()
    private val bounds: List<DoubleArray> = if (parts == null) emptyList() else sessions.indices.map { boundsOf(parts, it) }

    fun session(part: Int): PaintSession = sessions[part]
    fun surface(part: Int): PaintSurface? = surfaces?.get(part)

    /** Triangles of one part in the order of the engine. */
    fun mesh(part: Int): FloatArray? = meshes[part]
        ?: (if (parts == null) PaintSurfaceReader.mesh(source, sourceIndex, mode) else PaintSurfaceReader.mesh(parts, part, mode))?.also { meshes[part] = it }

    fun reachesHeight(part: Int, zMin: Double, zMax: Double): Boolean =
        bounds.getOrNull(part)?.let { it[2] < zMax && it[5] > zMin } ?: true

    /** Parts whose box comes closer than [reach] to the point. */
    fun partsNear(x: Double, y: Double, z: Double, reach: Double): List<Int> =
        if (parts == null) listOf(0)
        else bounds.indices.filter { i ->
            val b = bounds[i]
            x >= b[0] - reach && x <= b[3] + reach && y >= b[1] - reach && y <= b[4] + reach && z >= b[2] - reach && z <= b[5] + reach
        }

    fun find(hit: DoubleArray, normal: DoubleArray, camera: DoubleArray, among: List<Int> = partsNear(hit[0], hit[1], hit[2], 0.2)): Touch? {
        val all = surfaces ?: return null
        return PaintSurface.nearest(among, { part ->
            all[part].find(hit, normal, camera) { start, direction -> sessions[part].raycast(start, direction) }
        }) { part, target -> Touch(part, target.facet, target.hit, target.camera) }
    }

    fun beginStroke(filament: Int) {
        strokeFilament = filament
        before.clear()
        if (parts == null) sessions[0].beginStroke()
    }

    /** Call before a part is changed within a stroke. */
    fun touch(part: Int) {
        if (parts == null || part in before) return
        before[part] = PaintStrokes.fingerprint(sessions[part].facets(strokeFilament))
        sessions[part].beginStroke()
    }

    fun endStroke() {
        if (parts == null) {
            sessions[0].endStroke()
            return
        }
        val done = before.keys.sorted().filter { part ->
            sessions[part].endStroke()
            PaintStrokes.fingerprint(sessions[part].facets(strokeFilament)) != before[part]
        }
        before.clear()
        if (done.isNotEmpty()) changed = true
        strokes.finished(done)
    }

    fun canUndo(): Boolean = if (parts == null) sessions[0].canUndoStroke()
    else strokes.next?.all { sessions[it].canUndoStroke() } == true

    fun canRedo(): Boolean = if (parts == null) sessions[0].canRedoStroke()
    else strokes.nextRedo?.all { sessions[it].canRedoStroke() } == true

    /** Returns the parts to draw again. */
    fun undo(): List<Int> {
        if (!canUndo()) return emptyList()
        val touched = if (parts == null) listOf(0) else strokes.next.orEmpty()
        touched.forEach { sessions[it].undoStroke() }
        strokes.undo()
        return touched
    }

    fun redo(): List<Int> {
        if (!canRedo()) return emptyList()
        val touched = if (parts == null) listOf(0) else strokes.nextRedo.orEmpty()
        touched.forEach { sessions[it].redoStroke() }
        strokes.redo()
        return touched
    }

    /** Removes all paint as one stroke. */
    fun clear() {
        // State 0 are the unpainted facets, they change exactly when there was paint.
        beginStroke(0)
        for (part in sessions.indices) {
            touch(part)
            sessions[part].clear()
        }
        endStroke()
    }

    /** One filament for everything replaces all paint and cannot be undone stroke by stroke. */
    fun startOver() {
        sessions.forEach { it.clear(); it.resetHistory() }
        strokes.clear()
        changed = true
    }

    fun setUniformFilament(filament: Int) {
        val apart = parts
        if (apart == null) source.setUniformFilament(sourceIndex, filament)
        else {
            sessions.indices.forEach { apart.setUniformFilament(it, filament) }
            changed = true
        }
    }

    /** Writes the paint into the model. Returns the new index of the object, or -1 when that failed. */
    fun commit(): Int {
        val apart = parts
        if (apart == null) {
            sessions[0].commit()
            source.markStateChanged()
            return sourceIndex
        }
        if (!changed) return sourceIndex
        sessions.forEach(PaintSession::commit)
        val joined = apart.combineObjectsAsParts(sessions.indices.toList().toIntArray())
        if (joined < 0) return -1
        val count = source.objectsCount
        source.addObject(apart, joined)
        if (source.objectsCount != count + 1) return -1
        // The old object only goes when the new one stands in exactly the same place.
        if (differs(boundsOf(source, sourceIndex), boundsOf(source, count)) || source.getObjectPartCount(count) != sessions.size) {
            source.deleteObject(count)
            return -1
        }
        source.deleteObject(sourceIndex)
        source.markStateChanged()
        return count - 1
    }

    fun end() {
        sessions.forEach(PaintSession::end)
        parts?.release()
    }

    companion object {
        private const val MAX_PARTS = 200

        fun start(model: Model, index: Int, mode: Int): PaintGroup? {
            val placed = PaintSurfaceReader.read(model, index)?.objects?.singleOrNull()
            val count = model.getObjectPartCount(index)
            // Cut-outs, modifiers and linked copies would get lost when the group is taken apart.
            if (count in 2..MAX_PARTS && placed != null && placed.copies.size == 1 &&
                placed.parts.size == count && placed.parts.all { it.printed }) {
                try {
                    takeApart(model, index, mode, count)?.let { return it }
                } catch (error: Exception) {
                    Log.w("PaintGroup", "The group could not be taken apart", error)
                }
            }
            val session = PaintSession(model, index, mode)
            if (!session.isValid()) return null
            val surfaces = runCatching { placed?.surface()?.let(::listOf) }.getOrNull()
            return PaintGroup(mode, null, model, index, listOf(session), surfaces, firstPartOnly = count > 1)
        }

        private fun takeApart(model: Model, index: Int, mode: Int, count: Int): PaintGroup? {
            val apart = Model()
            val sessions = ArrayList<PaintSession>()
            var finished = false
            try {
                apart.addObject(model, index)
                if (apart.split(0) != count || apart.objectsCount != count) return null
                val placed = PaintSurfaceReader.read(apart)?.objects ?: return null
                if (placed.size != count || placed.any { it.parts.size != 1 || it.copies.size != 1 }) return null
                val whole = boundsOf(model, index)
                val sum = (0 until count).map { boundsOf(apart, it) }.reduce { a, b ->
                    DoubleArray(6) { if (it < 3) minOf(a[it], b[it]) else maxOf(a[it], b[it]) }
                }
                if (differs(whole, sum)) return null
                for (part in 0 until count) {
                    val session = PaintSession(apart, part, mode)
                    sessions += session
                    if (!session.isValid()) return null
                }
                val group = PaintGroup(mode, apart, model, index, sessions, placed.map { it.surface() }, firstPartOnly = false)
                finished = true
                return group
            } finally {
                if (!finished) {
                    sessions.forEach(PaintSession::end)
                    apart.release()
                }
            }
        }

        private fun differs(a: DoubleArray, b: DoubleArray) = a.indices.any { kotlin.math.abs(a[it] - b[it]) > 0.01 }

        private fun boundsOf(model: Model, index: Int): DoubleArray {
            val min = Vec3d()
            val max = Vec3d()
            model.getBoundingBoxExact(index, min, max)
            return doubleArrayOf(min.x, min.y, min.z, max.x, max.y, max.z)
        }
    }
}
