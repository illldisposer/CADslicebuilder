package ru.ytkab0bp.slicebeam.ai

import java.util.Locale

/** CADslicebuilder: one model edit understood from a text request. Lengths in mm, angles in degrees. */
sealed class AiCommand {
    enum class Axis { X, Y, Z }

    /** Set the size of one axis to [mm], or of all axes when [axis] is null (uniform). */
    data class ScaleTo(val axis: Axis?, val mm: Double) : AiCommand()

    /** Grow (positive) or shrink (negative) one axis by [mm]; uniform when [axis] is null. */
    data class ScaleBy(val axis: Axis?, val mm: Double) : AiCommand()

    /** Multiply the size by [percent]/100; one axis or uniform when [axis] is null. */
    data class ScalePercent(val axis: Axis?, val percent: Double) : AiCommand()

    data class Rotate(val axis: Axis, val degrees: Double) : AiCommand()
    data class Move(val dx: Double, val dy: Double, val dz: Double) : AiCommand()
    data class Mirror(val axis: Axis) : AiCommand()

    /** Through hole along Z in the middle of the selected object. */
    data class Hole(val diameter: Double) : AiCommand()

    data class Box(val x: Double, val y: Double, val z: Double) : AiCommand()
    data class Cylinder(val diameter: Double, val height: Double) : AiCommand()
    data class Sphere(val diameter: Double) : AiCommand()

    object Center : AiCommand()
    object AutoOrient : AiCommand()

    /** Creates a new object instead of editing the selection. */
    val createsObject: Boolean get() = this is Box || this is Cylinder || this is Sphere

    /** Short German description shown before the user confirms. */
    fun describe(): String = when (this) {
        is ScaleTo -> if (axis == null) "Größe gleichmäßig auf ${fmt(mm)} mm (längste Seite)"
            else "${axisName(axis)} auf ${fmt(mm)} mm"
        is ScaleBy -> if (axis == null) "Gleichmäßig ${sign(mm)}${fmt(mm)} mm"
            else "${axisName(axis)} ${sign(mm)}${fmt(mm)} mm"
        is ScalePercent -> if (axis == null) "Größe auf ${fmt(percent)} %"
            else "${axisName(axis)} auf ${fmt(percent)} %"
        is Rotate -> "Drehen ${fmt(degrees)}° um ${axis.name}"
        is Move -> "Verschieben X ${sign(dx)}${fmt(dx)}, Y ${sign(dy)}${fmt(dy)}, Z ${sign(dz)}${fmt(dz)} mm"
        is Mirror -> "Spiegeln an ${axis.name}"
        is Hole -> "Loch Ø${fmt(diameter)} mm mittig durchbohren"
        is Box -> "Neuer Quader ${fmt(x)} × ${fmt(y)} × ${fmt(z)} mm"
        is Cylinder -> "Neuer Zylinder Ø${fmt(diameter)} × ${fmt(height)} mm"
        is Sphere -> "Neue Kugel Ø${fmt(diameter)} mm"
        Center -> "Auf dem Bett zentrieren"
        AutoOrient -> "Automatisch ausrichten"
    }

    companion object {
        fun axisName(axis: Axis): String = when (axis) {
            Axis.X -> "Breite (X)"
            Axis.Y -> "Länge (Y)"
            Axis.Z -> "Höhe (Z)"
        }

        fun fmt(value: Double): String {
            val abs = kotlin.math.abs(value)
            return if (abs == Math.rint(abs)) abs.toLong().toString()
            else String.format(Locale.GERMANY, "%.2f", abs).trimEnd('0').trimEnd(',')
        }

        private fun sign(value: Double): String = if (value < 0) "−" else "+"
    }
}
