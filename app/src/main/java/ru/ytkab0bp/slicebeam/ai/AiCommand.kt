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

    /** Where a cut-out box sits on one axis of the object's bounding box. */
    enum class Anchor { MIN, CENTER, MAX, FULL }

    /** Removes a box of [sx]×[sy]×[sz] mm; FULL makes it run through the whole object on that axis. */
    data class Cutout(
        val sx: Double, val sy: Double, val sz: Double,
        val ax: Anchor, val ay: Anchor, val az: Anchor,
    ) : AiCommand()

    /** Removes everything above [mm] height measured from the object's bottom. */
    data class CutAbove(val mm: Double) : AiCommand()

    /** Splits horizontally at [atMm] from the bottom (null = middle) and stretches the upper part by [byMm]. */
    data class StretchZ(val atMm: Double?, val byMm: Double) : AiCommand()

    enum class Screen { PRINTER, FILAMENT, PRINT, APP, PREVIEW }
    data class Open(val screen: Screen, val search: String?) : AiCommand()

    enum class Profile { PRINTER, FILAMENT, PRINT }

    /** Changes a profile value; [delta] = relative change of a numeric value, else [value] is absolute. */
    data class SetSetting(
        val profile: Profile,
        val label: String,
        val keys: List<String>,
        val value: String?,
        val delta: Double? = null,
    ) : AiCommand()

    /** Spoken/written answer without any change. */
    data class Say(val text: String) : AiCommand()

    /** Creates a new object instead of editing the selection. */
    val createsObject: Boolean get() = this is Box || this is Cylinder || this is Sphere

    /** Not an edit of the 3D model. */
    val isAppAction: Boolean get() = this is Open || this is SetSetting || this is Say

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
        is Cutout -> "Ausschneiden " + listOf("X" to sx, "Y" to sy, "Z" to sz)
            .filter { it.second < 9999.0 }.joinToString(" × ") { it.first + " " + fmt(it.second) } + " mm " + anchorText(ax, ay, az)
        is CutAbove -> "Alles über ${fmt(mm)} mm Höhe abschneiden"
        is StretchZ -> "Bei " + (atMm?.let { fmt(it) + " mm" } ?: "halber Höhe") + " auftrennen und ${sign(byMm)}${fmt(byMm)} mm strecken"
        is Open -> "Öffnen: " + when (screen) {
            Screen.PRINTER -> "Drucker"
            Screen.FILAMENT -> "Filament"
            Screen.PRINT -> "Druckeinstellungen"
            Screen.APP -> "App-Einstellungen"
            Screen.PREVIEW -> "3D-Ansicht"
        } + (search?.let { " (Suche: $it)" } ?: "")
        is SetSetting -> label + ": " + (delta?.let { sign(it) + fmt(it) } ?: valueText(keys.firstOrNull(), value))
        is Say -> text
    }

    companion object {
        fun axisName(axis: Axis): String = when (axis) {
            Axis.X -> "Breite (X)"
            Axis.Y -> "Länge (Y)"
            Axis.Z -> "Höhe (Z)"
        }

        /** Plain decimal for profile values (dot separator, no trailing zeros). */
        fun fmtPlain(value: Double): String =
            if (value == Math.rint(value)) value.toLong().toString() else value.toBigDecimal().stripTrailingZeros().toPlainString()

        fun fmt(value: Double): String {
            val abs = kotlin.math.abs(value)
            return if (abs == Math.rint(abs)) abs.toLong().toString()
            else String.format(Locale.GERMANY, "%.2f", abs).trimEnd('0').trimEnd(',')
        }

        fun valueText(key: String?, value: String?): String = when {
            key == "brim_type" -> if (value == "no_brim") "aus" else "an (außen)"
            key == "enable_support" -> if (value == "1") "an" else "aus"
            else -> value.orEmpty()
        }

        private fun anchorText(ax: Anchor, ay: Anchor, az: Anchor): String {
            val parts = ArrayList<String>()
            when (ax) { Anchor.MIN -> parts += "links"; Anchor.MAX -> parts += "rechts"; Anchor.FULL -> parts += "quer durch"; else -> Unit }
            when (ay) { Anchor.MIN -> parts += "vorne"; Anchor.MAX -> parts += "hinten"; Anchor.FULL -> parts += "längs durch"; else -> Unit }
            when (az) { Anchor.MIN -> parts += "unten"; Anchor.MAX -> parts += "oben"; Anchor.FULL -> parts += "senkrecht durch"; else -> Unit }
            return if (parts.isEmpty()) "(Mitte)" else "(" + parts.joinToString(", ") + ")"
        }

        private fun sign(value: Double): String = if (value < 0) "−" else "+"
    }
}
