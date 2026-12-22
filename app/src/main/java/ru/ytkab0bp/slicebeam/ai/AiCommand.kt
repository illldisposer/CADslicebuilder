package ru.ytkab0bp.slicebeam.ai

import java.util.Locale

/** CADslicebuilder: one model edit understood from a text request. Lengths in mm, angles in degrees. */
sealed class AiCommand {
    enum class Axis { X, Y, Z }

    /** Set the size of one axis to [mm], or of all axes when [axis] is null (uniform). */
    data class ScaleTo(val axis: Axis?, val mm: Double) : AiCommand()

    /** Grow (positive) or shrink (negative) one axis by [mm]; uniform when [axis] is null. */
    data class ScaleBy(val axis: Axis?, val mm: Double, val layers: Double? = null) : AiCommand()

    /** Multiply the size by [percent]/100; one axis or uniform when [axis] is null. */
    data class ScalePercent(val axis: Axis?, val percent: Double) : AiCommand()

    data class Rotate(val axis: Axis, val degrees: Double) : AiCommand()
    data class Move(val dx: Double, val dy: Double, val dz: Double) : AiCommand()
    data class Mirror(val axis: Axis) : AiCommand()

    /** A side of the object's bounding box; VIEW = the side facing the user in the 3D view. */
    enum class Face(val label: String) {
        TOP("oben"), BOTTOM("unten"), FRONT("vorne"), BACK("hinten"), LEFT("links"), RIGHT("rechts"), VIEW("die Seite, die du gerade siehst")
    }

    /** Position on one face axis: [mm] from the lower edge (MIN), the upper edge (MAX) or the middle (CENTER). */
    data class Pos(val from: Anchor = Anchor.CENTER, val mm: Double = 0.0) {
        fun resolve(lo: Double, hi: Double): Double = when (from) {
            Anchor.MIN -> lo + mm
            Anchor.MAX -> hi - mm
            else -> (lo + hi) / 2.0 + mm
        }
    }

    /**
     * Round hole(s) drilled into [face]. Face axes: top/bottom u=X v=Y, front/back u=X v=Z, left/right u=Y v=Z.
     * [depth] null = through. [nu]×[nv] holes with spacing [du]/[dv], the pattern is centred on u/v.
     */
    data class Hole(
        val diameter: Double,
        val face: Face = Face.TOP,
        val depth: Double? = null,
        val u: Pos = Pos(), val v: Pos = Pos(),
        val nu: Int = 1, val du: Double = 0.0,
        val nv: Int = 1, val dv: Double = 0.0,
    ) : AiCommand()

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
        /** Distance from the anchored edge (MIN/MAX) or shift from the middle (CENTER). */
        val ox: Double = 0.0, val oy: Double = 0.0, val oz: Double = 0.0,
    ) : AiCommand()

    /** Removes everything above [mm] height measured from the object's bottom. */
    data class CutAbove(val mm: Double) : AiCommand()

    /** Splits horizontally at [atMm] from the bottom (null = middle) and stretches the upper part by [byMm]. */
    data class StretchZ(val atMm: Double?, val byMm: Double) : AiCommand()

    /** Selects object number [index] (1-based), or all objects when null. */
    data class Select(val index: Int?) : AiCommand()
    object Delete : AiCommand()
    data class Duplicate(val copies: Int) : AiCommand()
    object Undo : AiCommand()

    /** Filament colour as the user named it: a slot number or a colour. */
    data class ColorRef(val slot: Int?, val rgb: Int?, val name: String)

    /** Colours whole layers; 1 = first layer, -1 = last layer. */
    data class ColorLayers(val from: Int, val to: Int, val color: ColorRef) : AiCommand()

    /** Colours everything between two heights in mm above the object's bottom. */
    data class ColorHeight(val fromMm: Double, val toMm: Double, val color: ColorRef) : AiCommand()
    data class ColorSide(val face: Face, val color: ColorRef) : AiCommand()
    data class ColorAll(val color: ColorRef) : AiCommand()

    /** Defines which colour (and material) is loaded in a filament slot. */
    data class SetSlot(val slot: Int, val rgb: Int, val name: String, val material: String?) : AiCommand()

    /** A new model made of several solids. [built] is filled before the preview is shown. */
    data class Build(val name: String, val ops: List<CadOp>) : AiCommand() {
        @Volatile var built: BuiltModel? = null
    }

    /**
     * A model made by a Blender script, or with [edit] a changed version of the selected object.
     * [built] is filled before the preview is shown.
     */
    data class Script(val name: String, val code: String, val edit: Boolean) : AiCommand() {
        @Volatile var built: BuiltModel? = null
        /** Object number and state the edited part had when it was sent to Blender. */
        @Volatile var source: String = ""
        /** Where the part's own zero point lies on the plate. */
        @Volatile var origin: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0)
    }

    /** Checked geometry of a designed model, if any. */
    val model: BuiltModel? get() = when (this) { is Build -> built; is Script -> built; else -> null }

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
    val createsObject: Boolean get() = this is Box || this is Cylinder || this is Sphere || this is Build || (this is Script && !edit)

    /** Not an edit of the 3D model. */
    val isAppAction: Boolean get() = this is Open || this is SetSetting || this is Say || this is SetSlot || this is Undo

    val isColor: Boolean get() = this is ColorLayers || this is ColorHeight || this is ColorSide || this is ColorAll

    /** Short German description shown before the user confirms. */
    fun describe(): String = when (this) {
        is ScaleTo -> if (axis == null) "Größe gleichmäßig auf ${fmt(mm)} mm (längste Seite)"
            else "${axisName(axis)} auf ${fmt(mm)} mm"
        is ScaleBy -> if (axis == null) "Gleichmäßig ${sign(mm)}${fmt(mm)} mm"
            else "${axisName(axis)} ${sign(mm)}${fmt(mm)} mm" + (layers?.let { " (${fmt(it)} " + (if (kotlin.math.abs(it) == 1.0) "Schicht)" else "Schichten)") } ?: "")
        is ScalePercent -> if (axis == null) "Größe auf ${fmt(percent)} %"
            else "${axisName(axis)} auf ${fmt(percent)} %"
        is Rotate -> "Drehen ${fmt(degrees)}° um ${axis.name}"
        is Move -> "Verschieben X ${sign(dx)}${fmt(dx)}, Y ${sign(dy)}${fmt(dy)}, Z ${sign(dz)}${fmt(dz)} mm"
        is Mirror -> "Spiegeln an ${axis.name}"
        is Hole -> describeHole(this)
        is Box -> "Neuer Quader ${fmt(x)} × ${fmt(y)} × ${fmt(z)} mm"
        is Cylinder -> "Neuer Zylinder Ø${fmt(diameter)} × ${fmt(height)} mm"
        is Sphere -> "Neue Kugel Ø${fmt(diameter)} mm"
        Center -> "Auf dem Bett zentrieren"
        AutoOrient -> "Automatisch ausrichten"
        is Cutout -> "Ausschneiden " + listOf("X" to sx, "Y" to sy, "Z" to sz)
            .filter { it.second < 9999.0 }.joinToString(" × ") { it.first + " " + fmt(it.second) } + " mm " + anchorText(ax, ay, az) +
            listOf("X" to ox, "Y" to oy, "Z" to oz).filter { it.second != 0.0 }.joinToString("") { ", ${it.first}-Abstand ${if (it.second < 0) "−" else ""}${fmt(it.second)} mm" }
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
        is Select -> if (index == null) "Alle Objekte auswählen" else "Objekt $index auswählen"
        Delete -> "Ausgewähltes Objekt löschen"
        is Duplicate -> if (copies == 1) "Objekt einmal kopieren" else "Objekt $copies-mal kopieren"
        Undo -> "Letzte Änderung rückgängig machen"
        is ColorLayers -> layerText(from, to) + " in ${color.name}"
        is ColorHeight -> "Bereich von ${fmt(fromMm)} bis ${fmt(toMm)} mm Höhe in ${color.name}"
        is ColorSide -> (if (face == Face.VIEW) "Die dir zugewandte Seite" else "Seite ${face.label}") + " in ${color.name}"
        is ColorAll -> "Ganzes Teil in ${color.name}"
        is SetSlot -> "Filamentplatz $slot: $name" + (material?.let { " ($it)" } ?: "")
        is Script -> (if (edit) "Teil in Blender geändert: „$name“" else "Neues Modell aus Blender „$name“") +
            (built?.let { ": ${fmt(it.sx)} × ${fmt(it.sy)} × ${fmt(it.sz)} mm" } ?: "")
        is Build -> "Neues Modell „$name“" + (built?.let { ": ${fmt(it.sx)} × ${fmt(it.sy)} × ${fmt(it.sz)} mm" } ?: "") + " (${ops.size} Formen)"
    }

    companion object {
        fun layerText(from: Int, to: Int): String {
            fun one(n: Int) = when { n == 1 -> "erste"; n == -1 -> "letzte"; n < 0 -> "${-n}.-letzte"; else -> "$n." }
            return if (from == to) one(from).replaceFirstChar { it.uppercase() } + " Schicht"
            else if (from == 1 && to > 0) "Die ersten $to Schichten"
            else if (to == -1 && from < 0) "Die letzten ${-from} Schichten"
            else "Schicht ${if (from < 0) one(from) else "$from"} bis ${if (to < 0) one(to) else "$to"}"
        }

        private fun describeHole(h: Hole): String {
            val vertical = h.face == Face.TOP || h.face == Face.BOTTOM
            val side = h.face == Face.LEFT || h.face == Face.RIGHT
            fun pos(p: Pos, lo: String, hi: String): String? = when {
                p.from == Anchor.MIN -> "${fmt(p.mm)} mm von $lo"
                p.from == Anchor.MAX -> "${fmt(p.mm)} mm von $hi"
                p.mm == 0.0 -> null
                else -> "${fmt(p.mm)} mm aus der Mitte nach " + (if (p.mm < 0) lo else hi)
            }
            val at = listOfNotNull(
                pos(h.u, if (side) "vorne" else "links", if (side) "hinten" else "rechts"),
                pos(h.v, if (vertical) "vorne" else "unten", if (vertical) "hinten" else "oben"),
            )
            val n = h.nu * h.nv
            return (if (n > 1) "$n Löcher" else "Loch") + " Ø${fmt(h.diameter)} mm" +
                (if (h.face == Face.TOP && h.depth == null) "" else " von ${h.face.label}") +
                (h.depth?.let { ", ${fmt(it)} mm tief" } ?: ", durchgehend") +
                (if (at.isEmpty()) ", mittig" else ", " + at.joinToString(", ")) +
                (if (h.nu > 1) ", ${h.nu} × im Abstand ${fmt(h.du)} mm" else "") +
                (if (h.nv > 1) ", ${h.nv} Reihen im Abstand ${fmt(h.dv)} mm" else "")
        }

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
