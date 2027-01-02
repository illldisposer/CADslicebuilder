package ru.ytkab0bp.slicebeam.slic3r

import android.util.Log
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.max
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.utils.tr
import ru.ytkab0bp.slicebeam.utils.Vec3d

/** Puts an object into the pose found by [OrientationSearch], on the plate and inside its edges. */
internal object BestOrientation {
    /** Result for all turned objects; [needsSupport] when one has overhangs but supports are switched off. */
    class Report(val count: Int, val tooLarge: Int, val onlyPlaced: Int, val needsSupport: Boolean) {
        fun message(): String = when {
            tooLarge > 0 && count == 1 -> tr("Das Modell ist in jeder Lage zu groß für den Druckraum.")
            tooLarge > 0 -> tr("{0} von {1} Modellen sind in jeder Lage zu groß für den Druckraum.", tooLarge, count)
            onlyPlaced > 0 -> tr("Das Modell steht auf der Platte, ließ sich aber nicht drehen.")
            needsSupport -> tr("Beste Lage gefunden. Sie braucht Stützen, die sind gerade ausgeschaltet.")
            else -> tr("Beste Lage gefunden.")
        }
    }

    private const val MAX_TRIANGLES = 1_500_000
    /** Cubic millimetres; less is a few rough lines and not worth a hint. */
    private const val NOTABLE_SUPPORT = 60.0

    fun applyAll(model: Model, indices: List<Int>, bedMin: Vec3d, bedMax: Vec3d, seconds: Double): Report {
        val config = runCatching { SliceBeam.buildCurrentConfigObjectOrNull() }.getOrNull()
        val print = printSettings(config)
        val volume = OrientationSearch.Volume(bedMax.x - bedMin.x, bedMax.y - bedMin.y, bedMax.z - bedMin.z, isRound(config))
        var tooLarge = 0
        var placed = 0
        var support = false
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        for ((n, index) in indices.withIndex()) {
            val now = System.nanoTime()
            val deadline = now + max(0L, end - now) / (indices.size - n)
            val pose = runCatching { turn(model, index, volume, print, deadline) }
                .onFailure { Log.w("BestOrientation", "Object $index stays as it is", it) }.getOrNull()
            place(model, index, bedMin, bedMax, print.brimWidth, volume.round)
            if (pose == null) placed++ else if (pose.cost.support > NOTABLE_SUPPORT) support = true
            if (!inside(model, index, bedMin, bedMax)) tooLarge++
        }
        return Report(indices.size, tooLarge, placed, support && config?.get("enable_support") != "1")
    }

    private fun turn(model: Model, index: Int, volume: OrientationSearch.Volume, print: OrientationSearch.Print, deadline: Long): OrientationSearch.Pose? {
        if (model.getTriangleCount(index).toLong() > MAX_TRIANGLES) return null
        val item = PaintSurfaceReader.read(model, index)?.objects?.singleOrNull() ?: return null
        val view = item.copies.firstOrNull()?.let(::rotationOf) ?: return null
        val parts = model.getObjectPartCount(index)
        // The engine turns every part around itself. Cut-outs and modifiers cannot be moved along afterwards.
        val centred = item.parts.all { part -> (0..2).all { abs(part.matrix[it, 3] - item.parts[0].matrix[it, 3]) < 0.01 } }
        if (!centred && (item.parts.size != parts || item.parts.any { !it.printed })) return null
        val mesh = mesh(model, index, item, parts) ?: return null
        val pose = OrientationSearch(mesh, volume, print).best(deadline) ?: return null
        // The pose is meant as seen on the plate, the engine turns in the frame of the object.
        val own = multiply(transpose(view), multiply(pose.rotation, view))
        val angles = angles(own)
        if (angles.all { abs(it) < 1e-9 }) return pose
        model.rotate(index, angles[0], angles[1], angles[2])
        if (!centred) for (part in 0 until parts) {
            val at = DoubleArray(3) { item.parts[part].matrix[it, 3] }
            val to = DoubleArray(3) { row -> (0..2).sumOf { own[row * 3 + it] * at[it] } }
            model.transformObjectPart(index, part, to[0] - at[0], to[1] - at[1], to[2] - at[2])
        }
        model.resetBoundingBox()
        return pose
    }

    /** All printed surfaces as they stand on the plate. */
    private fun mesh(model: Model, index: Int, item: PaintExport.Item, parts: Int): FloatArray? {
        if (parts <= 1) {
            val own = PaintSurfaceReader.mesh(model, index, 0) ?: return null
            val part = item.parts.firstOrNull()?.takeIf { it.printed } ?: return null
            return placed(own, item.copies[0] * part.matrix)
        }
        val apart = Model()
        try {
            apart.addObject(model, index)
            if (apart.split(0) != parts || apart.objectsCount != parts) return null
            val standing = PaintSurfaceReader.read(apart)?.objects?.takeIf { it.size == parts } ?: return null
            val meshes = standing.mapIndexed { i, one ->
                placed(PaintSurfaceReader.mesh(apart, i, 0) ?: return null, one.copies[0] * one.parts[0].matrix)
            }
            val all = FloatArray(meshes.sumOf { it.size })
            var at = 0
            for (one in meshes) { one.copyInto(all, at); at += one.size }
            return all
        } finally {
            apart.release()
        }
    }

    private fun placed(mesh: FloatArray, to: Affine): FloatArray {
        for (i in mesh.indices step 3) {
            val p = to.point(mesh[i].toDouble(), mesh[i + 1].toDouble(), mesh[i + 2].toDouble())
            for (axis in 0..2) mesh[i + axis] = p[axis].toFloat()
        }
        return mesh
    }

    /** Stands on the plate; the middle stays where it was unless a side would stick out. */
    private fun place(model: Model, index: Int, bedMin: Vec3d, bedMax: Vec3d, brim: Double, round: Boolean) {
        val low = Vec3d(); val high = Vec3d()
        model.getBoundingBoxExact(index, low, high)
        model.translate(
            index,
            shift(low.x, high.x, bedMin.x, bedMax.x, brim, round),
            shift(low.y, high.y, bedMin.y, bedMax.y, brim, round),
            bedMin.z - low.z,
        )
    }

    internal fun shift(low: Double, high: Double, bedLow: Double, bedHigh: Double, brim: Double, centre: Boolean): Double {
        val free = (bedHigh - bedLow) - (high - low)
        val middle = (bedLow + bedHigh) / 2 - (low + high) / 2
        if (centre || free <= 0) return middle
        val edge = minOf(brim, free / 2)
        return if (low < bedLow + edge) bedLow + edge - low else if (high > bedHigh - edge) bedHigh - edge - high else 0.0
    }

    private fun inside(model: Model, index: Int, bedMin: Vec3d, bedMax: Vec3d): Boolean {
        val low = Vec3d(); val high = Vec3d()
        model.getBoundingBoxExact(index, low, high)
        return low.x >= bedMin.x - 0.05 && low.y >= bedMin.y - 0.05 && high.x <= bedMax.x + 0.05 && high.y <= bedMax.y + 0.05 && high.z <= bedMax.z + 0.05
    }

    private fun printSettings(config: ConfigObject?): OrientationSearch.Print {
        fun number(key: String) = config?.get(key)?.trim()?.trimEnd('%')?.toDoubleOrNull()
        val tree = config?.get("support_type")?.contains("tree") == true
        return OrientationSearch.Print(
            supportAngle = number("support_threshold_angle")?.takeIf { it > 0 } ?: 30.0,
            supportDensity = if (tree) 0.1 else 0.18,
            brimWidth = if (config?.get("brim_type") == "no_brim") 0.0 else (number("brim_width") ?: 5.0).coerceIn(0.0, 20.0),
        )
    }

    private fun isRound(config: ConfigObject?): Boolean =
        ((config?.get("bed_shape") ?: config?.get("printable_area"))?.split(',')?.size ?: 0) > 8

    /** The pure turn of a placement, null when it also distorts the object. */
    internal fun rotationOf(a: Affine): DoubleArray? {
        val scale = Math.cbrt(
            a[0, 0] * (a[1, 1] * a[2, 2] - a[1, 2] * a[2, 1]) - a[0, 1] * (a[1, 0] * a[2, 2] - a[1, 2] * a[2, 0]) + a[0, 2] * (a[1, 0] * a[2, 1] - a[1, 1] * a[2, 0]),
        )
        if (scale <= 1e-9) return null
        val r = DoubleArray(9) { a[it / 3, it % 3] / scale }
        for (i in 0..2) for (j in 0..2) {
            if (abs((0..2).sumOf { r[i * 3 + it] * r[j * 3 + it] } - if (i == j) 1.0 else 0.0) > 1e-4) return null
        }
        return r
    }

    /** Angles for [Model.rotate], which turns by X * Y * Z. */
    internal fun angles(r: DoubleArray): DoubleArray {
        val y = asin(r[2].coerceIn(-1.0, 1.0))
        if (abs(r[2]) > 1 - 1e-12) return doubleArrayOf(atan2(r[7], r[4]), y, 0.0)
        return doubleArrayOf(atan2(-r[5], r[8]), y, atan2(-r[1], r[0]))
    }

    private fun transpose(a: DoubleArray) = DoubleArray(9) { a[it % 3 * 3 + it / 3] }
    private fun multiply(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { a[i / 3 * 3 + it] * b[it * 3 + i % 3] } }
}
