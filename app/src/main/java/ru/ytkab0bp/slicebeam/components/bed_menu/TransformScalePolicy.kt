package ru.ytkab0bp.slicebeam.components.bed_menu

import ru.ytkab0bp.slicebeam.utils.Vec3d
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

internal enum class TransformScaleAxis { X, Y, Z }

internal data class TransformScaleRulerValues(val x: Int, val y: Int, val z: Int)

internal data class TransformScaleLinkOffsets(val yFromX: Long, val zFromX: Long)

internal data class TransformScaleRulerDrag(val value: Int, val progress: Float)

/** Pure scale-editor math shared by the Compose ruler and its regression tests. */
internal object TransformScalePolicy {
    const val MIN_PERCENT = 1
    const val PIXELS_PER_PERCENT_DP = 10f

    /**
     * The engine scales along the axes of the model itself. For a model turned in steps of 90 degrees
     * this gives the model axis that lies along each bed axis. Null for every other rotation: then the
     * three values stay those of the model, so that scaling evenly never distorts it.
     */
    internal fun modelAxes(rotation: Vec3d): IntArray? {
        val (sx, cx) = sin(rotation.x) to cos(rotation.x)
        val (sy, cy) = sin(rotation.y) to cos(rotation.y)
        val (sz, cz) = sin(rotation.z) to cos(rotation.z)
        // Rz * Ry * Rx as used by the engine.
        val rows = arrayOf(
            doubleArrayOf(cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx),
            doubleArrayOf(sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx),
            doubleArrayOf(-sy, cy * sx, cy * cx),
        )
        return IntArray(3) { row -> (0..2).firstOrNull { abs(rows[row][it]) > 0.99999 } ?: return null }
    }

    fun toBedAxes(own: Vec3d, rotation: Vec3d): Vec3d {
        val axes = modelAxes(rotation) ?: return Vec3d(own)
        val values = doubleArrayOf(own.x, own.y, own.z)
        return Vec3d(values[axes[0]], values[axes[1]], values[axes[2]])
    }

    fun toModelAxes(shown: Vec3d, rotation: Vec3d): Vec3d {
        val axes = modelAxes(rotation) ?: return Vec3d(shown)
        val values = DoubleArray(3)
        values[axes[0]] = shown.x; values[axes[1]] = shown.y; values[axes[2]] = shown.z
        return Vec3d(values[0], values[1], values[2])
    }

    fun linkOffsets(values: TransformScaleRulerValues) = TransformScaleLinkOffsets(
        yFromX = values.y.toLong() - values.x,
        zFromX = values.z.toLong() - values.x,
    )

    /** Keeps the other axis offsets stable while a linked ruler is dragged. */
    fun moveRuler(
        current: TransformScaleRulerValues,
        axis: TransformScaleAxis,
        newValue: Int,
        linked: Boolean,
        offsets: TransformScaleLinkOffsets,
    ): TransformScaleRulerValues {
        val target = newValue.coerceAtLeast(MIN_PERCENT)
        if (!linked) return when (axis) {
            TransformScaleAxis.X -> current.copy(x = target)
            TransformScaleAxis.Y -> current.copy(y = target)
            TransformScaleAxis.Z -> current.copy(z = target)
        }

        fun bounded(value: Long): Int = value.coerceIn(MIN_PERCENT.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val x: Long
        val y: Long
        val z: Long
        when (axis) {
            TransformScaleAxis.X -> {
                x = target.toLong()
                y = x + offsets.yFromX
                z = x + offsets.zFromX
            }
            TransformScaleAxis.Y -> {
                y = target.toLong()
                x = y - offsets.yFromX
                z = x + offsets.zFromX
            }
            TransformScaleAxis.Z -> {
                z = target.toLong()
                x = z - offsets.zFromX
                y = x + offsets.yFromX
            }
        }
        return TransformScaleRulerValues(bounded(x), bounded(y), bounded(z))
    }

    /** A 10 dp finger movement advances exactly one percentage tick. */
    fun drag(
        currentValue: Int,
        progress: Float,
        dragAmountPx: Float,
        density: Float,
        min: Int = MIN_PERCENT,
        max: Int = Int.MAX_VALUE,
    ): TransformScaleRulerDrag {
        if (min > max) return TransformScaleRulerDrag(currentValue, 0f)
        if (!progress.isFinite() || !dragAmountPx.isFinite() || !density.isFinite() || density <= 0f) {
            return TransformScaleRulerDrag(currentValue.coerceIn(min, max), 0f)
        }
        var value = currentValue.coerceIn(min, max)
        val nextProgress = progress.toDouble() + dragAmountPx / (PIXELS_PER_PERCENT_DP * density)
        val wholeSteps = if (nextProgress >= 0.0) floor(nextProgress) else ceil(nextProgress)
        val boundedSteps = wholeSteps.coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toLong()
        value = (value.toLong() - boundedSteps).coerceIn(min.toLong(), max.toLong()).toInt()
        var remainingProgress = (nextProgress - boundedSteps).toFloat()
        if ((value == min && remainingProgress > 0f) || (value == max && remainingProgress < 0f)) remainingProgress = 0f
        return TransformScaleRulerDrag(value, remainingProgress.coerceIn(-1f, 1f))
    }

    /** Snaps the final partial ruler movement to the nearest percentage tick. */
    fun settle(value: Int, progress: Float, min: Int = MIN_PERCENT, max: Int = Int.MAX_VALUE): Int {
        if (min > max) return value
        return when {
        !progress.isFinite() -> value.coerceIn(min, max)
        progress >= 0.75f -> (value - 1).coerceAtLeast(min)
        progress <= -0.75f -> (value + 1).coerceAtMost(max)
        else -> value.coerceIn(min, max)
        }
    }

    /** Parses percent or millimeter input without accepting zero, infinity, or invalid dimensions. */
    fun scaleFactor(input: String, inMillimeters: Boolean, axisSizeMm: Double): Double? {
        val entered = input.trim().replace(',', '.').toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?: return null
        val factor = if (inMillimeters) {
            if (!axisSizeMm.isFinite() || axisSizeMm <= 0.0) return null
            entered / axisSizeMm
        } else {
            entered / 100.0
        }
        return factor.takeIf { it.isFinite() && it > 0.0 }
    }

    fun roundedPercent(factor: Double): Int = when {
        !factor.isFinite() || factor <= 0.0 -> MIN_PERCENT
        factor * 100.0 >= Int.MAX_VALUE -> Int.MAX_VALUE
        else -> floor(factor * 100.0 + 0.5).toInt().coerceAtLeast(MIN_PERCENT)
    }
}
