package ru.ytkab0bp.slicebeam.ai

import kotlin.math.ceil

/** Layer heights of the active print profile. */
data class LayerInfo(val first: Double, val height: Double) {
    fun count(total: Double): Int = if (total <= first + 1e-6) 1 else 1 + ceil((total - first) / height - 0.01).toInt().coerceAtLeast(1)

    /** Height range (from the object's bottom) of layers [from]..[to]; negative numbers count from the top. Null = does not exist. */
    fun range(from: Int, to: Int, total: Double): Pair<Double, Double>? {
        val n = count(total)
        var a = if (from < 0) n + 1 + from else from
        var b = if (to < 0) n + 1 + to else to
        if (a > b) { val t = a; a = b; b = t }
        if (a < 1 || a > n) return null
        b = b.coerceAtMost(n)
        val z0 = if (a == 1) 0.0 else first + (a - 2) * height
        val z1 = if (b == n) total else first + (b - 1) * height
        return z0 to z1
    }
}

/** Parses the line-based command language the model is asked to produce. */
object AiCommandDsl {
    class Parsed(val commands: List<AiCommand>, val searches: List<String>, val errors: List<String>)

    private val DEFAULT_LAYERS = LayerInfo(0.2, 0.2)
    private val KNOWN = setOf(
        "SAY", "SCALE_TO", "SCALE_BY", "SCALE_PCT", "ROTATE", "MOVE", "MIRROR", "HOLE", "BOX", "CYL", "SPHERE", "CUTOUT", "CUT_ABOVE",
        "STRETCH_Z", "OPEN", "SET", "CENTER", "ORIENT", "SELECT", "DELETE", "DUPLICATE", "UNDO", "COLOR_LAYERS", "COLOR_Z", "COLOR_SIDE",
        "COLOR_ALL", "SLOT", "MODEL", "ADD", "SUB", "END", "SEARCH", "BLENDER", "BLENDER_EDIT", "END_BLENDER",
    )

    fun isCommandLine(line: String): Boolean = line.trim().trimStart('-', '*', '`', ' ').substringBefore(' ').trimEnd(':') in KNOWN

    fun parse(text: String): List<AiCommand> = parseAll(text).commands

    fun parseAll(text: String, layers: LayerInfo = DEFAULT_LAYERS): Parsed {
        val out = ArrayList<AiCommand>(); val searches = ArrayList<String>(); val errors = ArrayList<String>()
        var modelName: String? = null
        var ops = ArrayList<CadOp>()
        fun closeModel() {
            val name = modelName ?: return
            if (ops.none { !it.subtract }) errors += "MODEL $name: keine ADD-Zeile"
            else if (ops.first().subtract) errors += "MODEL $name: die erste Form muss ADD sein"
            else out += AiCommand.Build(name, ops)
            modelName = null; ops = ArrayList()
        }
        val plain = StringBuilder()
        var script: StringBuilder? = null
        var scriptName = ""; var scriptEdit = false
        fun closeScript(complete: Boolean) {
            val body = script?.toString() ?: return
            script = null
            // Models like to wrap code in Markdown fences.
            val code = body.lines().filterNot { it.trim().startsWith("```") }.joinToString("\n").trimIndent().trim()
            if (!complete) errors += "BLENDER $scriptName: END_BLENDER fehlt, das Skript ist abgeschnitten. Schreibe es kürzer"
            else if (code.isEmpty()) errors += "BLENDER $scriptName: das Skript ist leer"
            else out += AiCommand.Script(scriptName, code, scriptEdit)
        }
        for (rawLine in text.lines()) {
            val open = script
            if (rawLine.trim() == "END_BLENDER") { closeScript(true); continue }
            if (open != null) { open.append(rawLine).append('\n'); continue }
            val trimmed = rawLine.trim().trimStart('-', '*', '`', ' ').trimEnd('`')
            if (trimmed.isEmpty()) continue
            val head = trimmed.substringBefore(' ').trimEnd(':')
            val cmd = if (head in KNOWN) head else if (head.uppercase() == "SAY" && trimmed.contains(' ') && head != head.lowercase()) "SAY" else ""
            if (trimmed.equals("NONE", true)) continue
            if (cmd.isEmpty()) { plain.append(trimmed).append(' '); continue }
            val rest = trimmed.substringAfter(' ', "").trim()
            if (cmd == "SAY") { if (rest.isNotEmpty()) out += AiCommand.Say(rest); continue }
            if (cmd == "SEARCH") { if (rest.isNotEmpty()) searches += rest; continue }
            val p = listOf(cmd) + rest.replace(Regex("""(\d),(\d)"""), "$1.$2").replace(Regex("""[;,()=]"""), " ").split(Regex("""\s+""")).filter { it.isNotEmpty() }
            if (cmd == "BLENDER" || cmd == "BLENDER_EDIT") {
                closeModel()
                script = StringBuilder(); scriptEdit = cmd == "BLENDER_EDIT"; scriptName = rest.ifBlank { if (scriptEdit) "Teil" else "Modell" }.take(40)
                continue
            }
            if (cmd == "MODEL") { closeModel(); modelName = rest.ifBlank { "Modell" }.take(40); continue }
            if (cmd == "END") { closeModel(); continue }
            if (cmd == "ADD" || cmd == "SUB") {
                if (modelName == null) modelName = "Modell"
                val op = op(p, cmd == "SUB")
                val problem = op?.let { CadShapes.problem(it) } ?: if (op == null) "nicht lesbar" else null
                if (problem != null) errors += "„$trimmed“: $problem" else ops.add(op!!)
                continue
            }
            closeModel()
            val c = runCatching { command(cmd, p, rest, layers) }.getOrNull()
            if (c != null) out += c else errors += "„$trimmed“: ungültig"
        }
        closeScript(false)
        closeModel()
        if (out.isEmpty() && errors.isEmpty() && searches.isEmpty()) {
            val t = plain.toString().trim()
            if (t.isNotEmpty()) out += AiCommand.Say(t.take(1500))
        } else if (out.none { it is AiCommand.Say } && plain.isNotBlank()) out.add(0, AiCommand.Say(plain.toString().trim().take(1500)))
        return Parsed(out, searches, errors)
    }

    private fun op(p: List<String>, subtract: Boolean): CadOp? {
        val kind = p.getOrNull(1)?.uppercase() ?: return null
        val nums = ArrayList<Double>(); val at = ArrayList<Double>(); val rot = ArrayList<Double>()
        var target = nums
        for (t in p.drop(2)) when (t.uppercase()) {
            "AT" -> target = at
            "ROT" -> target = rot
            else -> target.add(t.toDoubleOrNull() ?: return null)
        }
        if ((at.isNotEmpty() && at.size != 3) || (rot.isNotEmpty() && rot.size != 3)) return null
        fun g(l: List<Double>, i: Int) = l.getOrElse(i) { 0.0 }
        return CadOp(kind, nums, g(at, 0), g(at, 1), g(at, 2), g(rot, 0), g(rot, 1), g(rot, 2), subtract)
    }

    private fun command(cmd: String, p: List<String>, rest: String, layers: LayerInfo): AiCommand? {
        /** Number; a trailing L means layers of the active profile. */
        fun d(i: Int): Double? {
            val t = p.getOrNull(i)?.removeSuffix("mm") ?: return null
            if (t.endsWith("L")) return t.dropLast(1).toDoubleOrNull()?.times(layers.height)
            return t.toDoubleOrNull()?.takeIf { it.isFinite() }
        }
        fun layersOf(i: Int): Double? = p.getOrNull(i)?.takeIf { it.endsWith("L") }?.dropLast(1)?.toDoubleOrNull()
        fun pos(i: Int): Double? = d(i)?.takeIf { it > 0 }
        fun axis(i: Int): AiCommand.Axis? = p.getOrNull(i)?.uppercase()?.let { a -> AiCommand.Axis.values().firstOrNull { it.name == a } }
        fun axisOk(i: Int) = p.getOrNull(i)?.uppercase() in setOf("X", "Y", "Z", "ALL")
        fun face(i: Int) = p.getOrNull(i)?.uppercase()?.let { a -> AiCommand.Face.values().firstOrNull { it.name == a } }
        fun place(i: Int): AiCommand.Pos? {
            val t = p.getOrNull(i)?.uppercase() ?: return AiCommand.Pos()
            fun after(k: Int) = t.substring(k).trimStart('+', ':').let { if (it.isEmpty()) 0.0 else it.toDoubleOrNull() }
            return when {
                t.startsWith("MIN") -> after(3)?.let { AiCommand.Pos(AiCommand.Anchor.MIN, it) }
                t.startsWith("MAX") -> after(3)?.let { AiCommand.Pos(AiCommand.Anchor.MAX, kotlin.math.abs(it)) }
                t.startsWith("CENTER") -> after(6)?.let { AiCommand.Pos(AiCommand.Anchor.CENTER, it) }
                else -> t.toDoubleOrNull()?.let { AiCommand.Pos(AiCommand.Anchor.CENTER, it) }
            }
        }
        return when (cmd) {
            "SCALE_TO" -> if (axisOk(1)) pos(2)?.let { AiCommand.ScaleTo(axis(1), it) } else null
            "SCALE_BY" -> if (axisOk(1)) d(2)?.let { AiCommand.ScaleBy(axis(1), it, layersOf(2)) } else null
            "SCALE_PCT" -> if (axisOk(1)) pos(2)?.let { AiCommand.ScalePercent(axis(1), it) } else null
            "ROTATE" -> AiCommand.Rotate(axis(1)!!, d(2)!!)
            "MOVE" -> AiCommand.Move(d(1)!!, d(2)!!, d(3)!!)
            "MIRROR" -> AiCommand.Mirror(axis(1)!!)
            "HOLE" -> {
                val depth = p.getOrNull(3)?.uppercase()
                val through = depth == null || depth == "THRU" || depth == "MID"
                val dep = if (through) null else pos(3) ?: return null
                val nu = p.getOrNull(6)?.toIntOrNull() ?: 1; val nv = p.getOrNull(8)?.toIntOrNull() ?: 1
                val du = d(7) ?: 0.0; val dv = d(9) ?: 0.0
                if (nu !in 1..40 || nv !in 1..40 || nu * nv > 100 || (nu > 1 && du <= 0) || (nv > 1 && dv <= 0)) return null
                val f = if (p.size > 2) face(2) ?: return null else AiCommand.Face.TOP
                AiCommand.Hole(pos(1)!!, f, dep, place(4)!!, place(5)!!, nu, du, nv, dv)
            }
            "BOX" -> AiCommand.Box(pos(1)!!, pos(2)!!, pos(3)!!)
            "CYL" -> AiCommand.Cylinder(pos(1)!!, pos(2)!!)
            "SPHERE" -> AiCommand.Sphere(pos(1)!!)
            "CUTOUT" -> {
                fun anchor(i: Int) = p.getOrNull(i)?.uppercase()?.let { a -> AiCommand.Anchor.values().first { it.name == a } } ?: AiCommand.Anchor.CENTER
                fun size(i: Int) = if (p.getOrNull(i)?.uppercase() == "FULL") 10000.0 else pos(i)!!
                AiCommand.Cutout(size(1), size(2), size(3), anchor(4), anchor(5), anchor(6), d(7) ?: 0.0, d(8) ?: 0.0, d(9) ?: 0.0)
            }
            "CUT_ABOVE" -> AiCommand.CutAbove(pos(1)!!)
            "STRETCH_Z" -> AiCommand.StretchZ(if (p.getOrNull(1)?.uppercase() == "MID") null else pos(1)!!, pos(2)!!)
            "OPEN" -> AiCommand.Open(AiCommand.Screen.valueOf(p[1].uppercase()), p.drop(2).joinToString(" ").ifBlank { null })
            "SET" -> {
                val key = p[2].takeIf { Regex("[a-z0-9_]+").matches(it) } ?: return null
                AiCommand.SetSetting(AiCommand.Profile.valueOf(p[1].uppercase()), AiKnowledgeLabels.label(key), listOf(key), p.drop(3).joinToString(" ").ifBlank { return null })
            }
            "CENTER" -> AiCommand.Center
            "ORIENT" -> AiCommand.AutoOrient
            "SELECT" -> if (p[1].uppercase() == "ALL") AiCommand.Select(null) else AiCommand.Select(p[1].toInt().takeIf { it > 0 }!!)
            "DELETE" -> AiCommand.Delete
            "DUPLICATE" -> AiCommand.Duplicate((p.getOrNull(1)?.toInt() ?: 1).takeIf { it in 1..50 }!!)
            "UNDO" -> AiCommand.Undo
            "COLOR_LAYERS" -> {
                val a = p[1].toInt(); val b = p[2].toInt()
                if (a == 0 || b == 0) null else AiCommand.ColorLayers(a, b, AiColors.token(p[3])!!)
            }
            "COLOR_Z" -> AiCommand.ColorHeight(d(1)!!.coerceAtLeast(0.0), pos(2)!!, AiColors.token(p[3])!!).takeIf { it.toMm > it.fromMm }
            "COLOR_SIDE" -> AiCommand.ColorSide(face(1)!!, AiColors.token(p[2])!!)
            "COLOR_ALL" -> AiCommand.ColorAll(AiColors.token(p[1])!!)
            "SLOT" -> AiCommand.SetSlot(p[1].toInt().takeIf { it in 1..16 }!!, AiColors.rgbOf(p[2])!!, AiColors.token(p[2])!!.name, p.getOrNull(3)?.uppercase())
            else -> null
        }
    }
}

/** Short German names for the most used profile keys. */
object AiKnowledgeLabels {
    private val L = mapOf(
        "nozzle_temperature" to "Düse (°C)", "nozzle_temperature_initial_layer" to "Düse erste Schicht (°C)", "hot_plate_temp" to "Bett (°C)",
        "textured_plate_temp" to "Bett, strukturierte Platte (°C)", "layer_height" to "Schichthöhe (mm)", "initial_layer_print_height" to "Erste Schichthöhe (mm)",
        "sparse_infill_density" to "Füllung (%)", "sparse_infill_pattern" to "Füllmuster", "wall_loops" to "Wände (Anzahl)", "brim_type" to "Brim",
        "brim_width" to "Brim-Breite (mm)", "enable_support" to "Stützen", "support_type" to "Stützenart", "retraction_length" to "Rückzug (mm)",
        "fan_max_speed" to "Lüfter max. (%)", "fan_min_speed" to "Lüfter min. (%)", "outer_wall_speed" to "Tempo Außenwand (mm/s)",
        "initial_layer_speed" to "Tempo erste Schicht (mm/s)", "top_shell_layers" to "Obere Schichten", "bottom_shell_layers" to "Untere Schichten",
        "filament_flow_ratio" to "Flussrate", "ironing_type" to "Bügeln", "seam_position" to "Naht",
    )
    fun label(key: String) = L[key] ?: key
}
