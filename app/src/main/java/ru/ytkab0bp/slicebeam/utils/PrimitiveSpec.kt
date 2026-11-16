package ru.ytkab0bp.slicebeam.utils

import java.io.File
import java.util.Locale

/** CADslicebuilder: the basic solids offered by the "Basic shape" dialog. */
enum class PrimitiveShape(val fieldCount: Int) {
    /** a = length X, b = width Y, c = height Z */
    BOX(3),

    /** a = diameter, b = height */
    CYLINDER(2),

    /** a = diameter */
    SPHERE(1),

    /** a = bottom diameter, b = top diameter (0 = point), c = height */
    CONE(3),

    /** a = outer diameter, b = inner diameter, c = height */
    TUBE(3),
}

/** Dimensions of one basic solid in millimetres. Unused values are ignored. */
data class PrimitiveSpec(
    val shape: PrimitiveShape,
    val a: Double,
    val b: Double = 0.0,
    val c: Double = 0.0,
) {
    enum class Problem { RANGE, TUBE_WALL }

    /** Returns what is wrong with the dimensions, or null when the solid can be built. */
    fun problem(): Problem? {
        fun inRange(value: Double): Boolean =
            value.isFinite() && value >= PrimitiveStlWriter.MIN_SIZE_MM && value <= PrimitiveStlWriter.MAX_SIZE_MM
        return when (shape) {
            PrimitiveShape.BOX -> if (inRange(a) && inRange(b) && inRange(c)) null else Problem.RANGE
            PrimitiveShape.CYLINDER -> if (inRange(a) && inRange(b)) null else Problem.RANGE
            PrimitiveShape.SPHERE -> if (inRange(a)) null else Problem.RANGE
            PrimitiveShape.CONE ->
                if (inRange(a) && inRange(c) && b.isFinite() && b >= 0.0 && b <= PrimitiveStlWriter.MAX_SIZE_MM) null
                else Problem.RANGE
            PrimitiveShape.TUBE -> when {
                !(inRange(a) && inRange(b) && inRange(c)) -> Problem.RANGE
                a - b < 2.0 * PrimitiveStlWriter.MIN_SIZE_MM -> Problem.TUBE_WALL
                else -> null
            }
        }
    }

    /** File name stem that becomes the object name on the plate, e.g. "Quader-20x30x10mm". */
    fun fileStem(shapeLabel: String): String {
        val label = shapeLabel.trim().replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").ifBlank { "Shape" }
        val sizes = when (shape) {
            PrimitiveShape.BOX -> listOf(a, b, c)
            PrimitiveShape.CYLINDER -> listOf(a, b)
            PrimitiveShape.SPHERE -> listOf(a)
            PrimitiveShape.CONE -> listOf(a, b, c)
            PrimitiveShape.TUBE -> listOf(a, b, c)
        }
        return label + "-" + sizes.joinToString("x") { formatNumber(it) } + "mm"
    }

    /** Writes the solid as a binary STL. Call only when [problem] returned null. */
    fun write(file: File) {
        when (shape) {
            PrimitiveShape.BOX -> PrimitiveStlWriter.writeBox(file, a, b, c)
            PrimitiveShape.CYLINDER -> PrimitiveStlWriter.writeCylinder(file, a, b)
            PrimitiveShape.SPHERE -> PrimitiveStlWriter.writeSphere(file, a)
            PrimitiveShape.CONE -> PrimitiveStlWriter.writeCone(file, a, b, c)
            PrimitiveShape.TUBE -> PrimitiveStlWriter.writeTube(file, a, b, c)
        }
    }

    companion object {
        /** Accepts both decimal comma and decimal point. */
        fun parseMillimetres(text: String): Double? =
            text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

        fun formatNumber(value: Double): String {
            val rounded = Math.round(value * 100.0) / 100.0
            return if (rounded == Math.floor(rounded)) String.format(Locale.ROOT, "%d", rounded.toLong())
            else String.format(Locale.ROOT, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
    }
}

/** CADslicebuilder: what kind of hole the drill tool cuts. */
enum class DrillKind {
    /** Plain round hole of [DrillSpec.diameterMm]. */
    PLAIN,

    /** Internal metric thread printed directly into the part. */
    THREAD,

    /** Core hole to cut the thread afterwards with a tap. */
    TAP_CORE,

    /** Hole for a brass heat-set insert. */
    INSERT,
}

/**
 * CADslicebuilder: validated size of a drilled hole in millimetres.
 * For [DrillKind.THREAD] the cut diameter follows [threadDiameterMm], [pitchMm] and [clearanceMm].
 */
data class DrillSpec(
    val diameterMm: Double,
    val depthMm: Double,
    val through: Boolean,
    val kind: DrillKind = DrillKind.PLAIN,
    val threadDiameterMm: Double = 0.0,
    val pitchMm: Double = 0.0,
    val clearanceMm: Double = 0.0,
) {
    fun isValid(): Boolean {
        val depthOk = through || (depthMm.isFinite() && depthMm >= MIN_DEPTH_MM && depthMm <= MAX_DEPTH_MM)
        if (!depthOk) return false
        if (kind == DrillKind.THREAD) {
            return threadDiameterMm.isFinite() && threadDiameterMm in 1.0..30.0 &&
                pitchMm.isFinite() && pitchMm in 0.2..4.0 &&
                clearanceMm.isFinite() && clearanceMm in 0.0..1.0 &&
                threadDiameterMm - 1.08 * pitchMm > 0.4
        }
        return diameterMm.isFinite() && diameterMm >= MIN_DIAMETER_MM && diameterMm <= MAX_DIAMETER_MM
    }

    /** Outer radius of the cutting tool, used for placement checks. */
    fun toolRadiusMm(): Double =
        if (kind == DrillKind.THREAD) threadDiameterMm / 2.0 + clearanceMm else diameterMm / 2.0

    /** Object name of the placed tool; also how pending tools are recognised. */
    fun toolName(): String {
        val size = when (kind) {
            DrillKind.THREAD -> "M" + PrimitiveSpec.formatNumber(threadDiameterMm) + "x" + PrimitiveSpec.formatNumber(pitchMm)
            else -> "D" + PrimitiveSpec.formatNumber(diameterMm)
        }
        val type = when (kind) {
            DrillKind.PLAIN -> "Loch"
            DrillKind.THREAD -> "Gewinde"
            DrillKind.TAP_CORE -> "Kernloch"
            DrillKind.INSERT -> "Einsatz"
        }
        val depth = if (through) "durch" else "T" + PrimitiveSpec.formatNumber(depthMm)
        return TOOL_PREFIX + type + "_" + size.replace('.', 'p') + "_" + depth.replace('.', 'p')
    }

    companion object {
        const val MIN_DIAMETER_MM = 0.1
        const val MAX_DIAMETER_MM = 200.0
        const val MIN_DEPTH_MM = 0.1
        const val MAX_DEPTH_MM = 1000.0

        /** The tool starts this far outside the tapped surface so the cut opens cleanly. */
        const val ENTRY_MARGIN_MM = 1.0

        /** Placed but not yet drilled tools carry this name prefix. */
        const val TOOL_PREFIX = "Bohrung_"

        fun isToolName(name: String?): Boolean =
            name != null && name.substringAfterLast('/').substringAfterLast('\\').startsWith(TOOL_PREFIX)

        /** Metric sizes with ISO coarse pitch. */
        val METRIC_SIZES = doubleArrayOf(2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0, 12.0)
        val COARSE_PITCH = doubleArrayOf(0.4, 0.45, 0.5, 0.7, 0.8, 1.0, 1.25, 1.5, 1.75)

        /** Common ISO fine pitch per size (0 where none is common). */
        val FINE_PITCH = doubleArrayOf(0.25, 0.35, 0.35, 0.5, 0.5, 0.75, 1.0, 1.25, 1.5)

        /** Hole for typical brass heat-set inserts (start value, printer dependent). */
        val INSERT_HOLE = doubleArrayOf(3.2, 3.6, 4.0, 5.6, 6.4, 8.0, 9.7, 12.0, 14.0)

        /** Core hole for cutting the thread with a tap: nominal minus pitch. */
        fun tapCore(index: Int): Double = METRIC_SIZES[index] - COARSE_PITCH[index]
    }
}

/** CADslicebuilder: where the drill tool has to sit for a tap on a surface. */
object DrillPlacement {
    /** Tool length for a blind hole of [depthMm], or a hole through a part with the given bounding-box diagonal. */
    fun toolHeight(spec: DrillSpec, targetDiagonalMm: Double): Double =
        (if (spec.through) targetDiagonalMm + DrillSpec.ENTRY_MARGIN_MM else spec.depthMm) + DrillSpec.ENTRY_MARGIN_MM

    /**
     * Centre of a tool of [toolHeightMm] whose outer end sits [DrillSpec.ENTRY_MARGIN_MM] above the tapped
     * point along the unit surface normal and whose body reaches into the part.
     */
    fun toolCenter(
        pointX: Double, pointY: Double, pointZ: Double,
        normalX: Double, normalY: Double, normalZ: Double,
        toolHeightMm: Double,
    ): DoubleArray {
        val offset = DrillSpec.ENTRY_MARGIN_MM - toolHeightMm / 2.0
        return doubleArrayOf(pointX + normalX * offset, pointY + normalY * offset, pointZ + normalZ * offset)
    }
}
