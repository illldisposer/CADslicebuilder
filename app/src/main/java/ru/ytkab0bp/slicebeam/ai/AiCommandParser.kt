package ru.ytkab0bp.slicebeam.ai

import ru.ytkab0bp.slicebeam.ai.AiCommand.Axis

/**
 * CADslicebuilder: fast offline rule parser for German edit requests.
 * Handles the common, clear cases instantly; anything it cannot read is handed to the local LLM.
 */
object AiCommandParser {
    private const val NUM = """(\d+(?:\.\d+)?)"""

    /** Returns the understood commands, or an empty list when a clause was not understood. */
    fun parse(input: String): List<AiCommand> {
        val text = normalize(input)
        if (text.isBlank()) return emptyList()
        val clauses = text.split(Regex("""\s*(?:,|;|\bund dann\b|\bdann\b|\bdanach\b|\bund\b|\bsowie\b)\s*"""))
            .map { it.trim() }.filter { it.isNotEmpty() }
            .fold(ArrayList<String>()) { acc, c ->
                // "Zylinder Ø15, 30 mm hoch": Massangaben gehören zum vorherigen Körper.
                if (acc.isNotEmpty() && c.first().isDigit() &&
                    Regex("""zylinder|rohr|stab|quader|box|platte|w[üu]rfel|kugel""").containsMatchIn(acc.last())
                ) acc[acc.size - 1] = acc.last() + " " + c else acc += c
                acc
            }
        val result = ArrayList<AiCommand>()
        for (clause in clauses) {
            val parsed = parseClause(clause) ?: return emptyList()
            result += parsed
        }
        return result
    }

    internal fun normalize(input: String): String =
        input.lowercase()
            .replace(Regex("""(\d),(\d)"""), "$1.$2")
            .replace("ß", "ss")
            .replace("×", "x")
            .replace(Regex("""(\d)\s*(?:mm|millimeter)\b"""), "$1 mm")
            .replace(Regex("""(\d)\s*cm\b""")) { m -> m.groupValues[1] + "0 mm" }
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun num(s: String): Double = s.toDouble()

    private fun firstNumber(clause: String): Double? = Regex(NUM).find(clause)?.groupValues?.get(1)?.let(::num)

    private fun allNumbers(clause: String): List<Double> = Regex(NUM).findAll(clause).map { num(it.groupValues[1]) }.toList()

    private fun axisLetter(clause: String): Axis? {
        Regex("""\b([xyz])(?:-?achse)?\b""").find(clause)?.let {
            return Axis.valueOf(it.groupValues[1].uppercase())
        }
        return null
    }

    private fun sizeAxis(clause: String): Axis? = when {
        Regex("""h[öo]he|h[öo]her|hoch\b|niedriger|flacher|dicke|dicker|d[üu]nner""").containsMatchIn(clause) -> Axis.Z
        Regex("""breite|breiter|breit\b|schmaler""").containsMatchIn(clause) -> Axis.X
        Regex("""l[äa]nge|l[äa]nger|lang\b|k[üu]rzer|tiefe|tiefer|tief\b""").containsMatchIn(clause) -> Axis.Y
        else -> null
    }

    private fun shrinks(clause: String): Boolean =
        Regex("""schmaler|k[üu]rzer|niedriger|flacher|kleiner|d[üu]nner|weniger|verkleiner|reduzier|minus""").containsMatchIn(clause)

    private fun parseClause(raw: String): List<AiCommand>? {
        val clause = raw.removePrefix("bitte ").replace(Regex("""\bbitte\b"""), "").trim()

        // Loch / bohren
        if (Regex("""loch|bohr""").containsMatchIn(clause)) {
            val d = Regex("""(?:ø|durchmesser|d\s*=?)\s*$NUM""").find(clause)?.groupValues?.get(1)?.let(::num)
                ?: firstNumber(clause) ?: 5.0
            return listOf(AiCommand.Hole(d))
        }

        // Neue Grundkörper
        if (Regex("""w[üu]rfel""").containsMatchIn(clause)) {
            val a = firstNumber(clause) ?: 20.0
            return listOf(AiCommand.Box(a, a, a))
        }
        if (Regex("""quader|box|kasten|platte""").containsMatchIn(clause)) {
            val n = allNumbers(clause)
            return when (n.size) {
                0 -> listOf(AiCommand.Box(20.0, 20.0, 20.0))
                1 -> listOf(AiCommand.Box(n[0], n[0], n[0]))
                2 -> listOf(AiCommand.Box(n[0], n[1], 2.0))
                else -> listOf(AiCommand.Box(n[0], n[1], n[2]))
            }
        }
        if (Regex("""zylinder|rohr|stab""").containsMatchIn(clause)) {
            val d = Regex("""(?:ø|durchmesser)\s*$NUM""").find(clause)?.groupValues?.get(1)?.let(::num)
                ?: Regex("""$NUM\s*mm\s*(?:durchmesser|breit|dick)""").find(clause)?.groupValues?.get(1)?.let(::num)
            val h = Regex("""$NUM\s*mm\s*(?:hoch|lang|h[öo]he)""").find(clause)?.groupValues?.get(1)?.let(::num)
                ?: Regex("""(?:h[öo]he|hoch|lang)\s*$NUM""").find(clause)?.groupValues?.get(1)?.let(::num)
            val n = allNumbers(clause)
            val diameter = d ?: n.firstOrNull { it != h } ?: 20.0
            val height = h ?: n.firstOrNull { it != diameter } ?: diameter
            return listOf(AiCommand.Cylinder(diameter, height))
        }
        if (Regex("""kugel|ball""").containsMatchIn(clause)) {
            return listOf(AiCommand.Sphere(firstNumber(clause) ?: 20.0))
        }

        // Spiegeln
        if (Regex("""spiegel""").containsMatchIn(clause)) {
            val axis = axisLetter(clause) ?: when {
                Regex("""links|rechts|seitlich|horizontal""").containsMatchIn(clause) -> Axis.X
                Regex("""vorne|hinten""").containsMatchIn(clause) -> Axis.Y
                Regex("""oben|unten|vertikal|kopf""").containsMatchIn(clause) -> Axis.Z
                else -> Axis.X
            }
            return listOf(AiCommand.Mirror(axis))
        }

        // Drehen
        if (Regex("""dreh|rotier|kipp""").containsMatchIn(clause)) {
            val deg = Regex("""$NUM\s*(?:°|grad)""").find(clause)?.groupValues?.get(1)?.let(::num)
                ?: firstNumber(clause) ?: 90.0
            val axis = axisLetter(clause) ?: if (Regex("""kipp""").containsMatchIn(clause)) Axis.X else Axis.Z
            val negative = Regex("""gegen den uhrzeiger|links ?herum|nach links|minus""").containsMatchIn(clause)
            return listOf(AiCommand.Rotate(axis, if (negative) -deg else deg))
        }

        // Verschieben
        if (Regex("""verschieb|schieb|beweg|r[üu]ck|versetz""").containsMatchIn(clause)) {
            val d = firstNumber(clause) ?: 10.0
            val axisFromLetter = axisLetter(clause)
            val neg = Regex("""minus|zur[üu]ck|-\s*\d""").containsMatchIn(clause)
            return when {
                Regex("""links""").containsMatchIn(clause) -> listOf(AiCommand.Move(-d, 0.0, 0.0))
                Regex("""rechts""").containsMatchIn(clause) -> listOf(AiCommand.Move(d, 0.0, 0.0))
                Regex("""vorne|vorn\b|nach vor""").containsMatchIn(clause) -> listOf(AiCommand.Move(0.0, -d, 0.0))
                Regex("""hinten""").containsMatchIn(clause) -> listOf(AiCommand.Move(0.0, d, 0.0))
                Regex("""oben|hoch""").containsMatchIn(clause) -> listOf(AiCommand.Move(0.0, 0.0, d))
                Regex("""unten|runter""").containsMatchIn(clause) -> listOf(AiCommand.Move(0.0, 0.0, -d))
                axisFromLetter != null -> {
                    val v = if (neg) -d else d
                    listOf(when (axisFromLetter) {
                        Axis.X -> AiCommand.Move(v, 0.0, 0.0)
                        Axis.Y -> AiCommand.Move(0.0, v, 0.0)
                        Axis.Z -> AiCommand.Move(0.0, 0.0, v)
                    })
                }
                else -> null
            }
        }

        if (Regex("""zentrier|in die mitte|mittig""").containsMatchIn(clause)) return listOf(AiCommand.Center)
        if (Regex("""ausricht|orientier""").containsMatchIn(clause)) return listOf(AiCommand.AutoOrient)

        // Grösse
        val axis = sizeAxis(clause)
        val uniformWord = Regex("""gr[öo]sser|gr[öo]sse|gr[öo]ss\b|kleiner|skalier|vergr[öo]sser|verkleiner""").containsMatchIn(clause)
        if (axis == null && !uniformWord) return null
        val shrink = shrinks(clause)

        Regex("""doppelt so""").find(clause)?.let { return listOf(AiCommand.ScalePercent(axis, 200.0)) }
        Regex("""halb so""").find(clause)?.let { return listOf(AiCommand.ScalePercent(axis, 50.0)) }
        Regex("""$NUM\s*(?:mal|fach)""").find(clause)?.let { m ->
            return listOf(AiCommand.ScalePercent(axis, num(m.groupValues[1]) * 100.0))
        }
        Regex("""$NUM\s*(?:%|prozent)""").find(clause)?.let { m ->
            val p = num(m.groupValues[1])
            val absolute = Regex("""\bauf\s*$NUM""").containsMatchIn(clause)
            val percent = when {
                absolute -> p
                shrink -> 100.0 - p
                else -> 100.0 + p
            }
            return if (percent > 0) listOf(AiCommand.ScalePercent(axis, percent)) else null
        }
        val mm = firstNumber(clause) ?: return null
        val absolute = Regex("""\bauf\s*$NUM""").containsMatchIn(clause) ||
            (!Regex("""\bum\b""").containsMatchIn(clause) &&
                !Regex("""gr[öo]sser|kleiner|h[öo]her|breiter|l[äa]nger|schmaler|k[üu]rzer|niedriger|flacher|dicker|d[üu]nner|tiefer""").containsMatchIn(clause))
        return if (absolute) listOf(AiCommand.ScaleTo(axis, mm))
        else listOf(AiCommand.ScaleBy(axis, if (shrink) -mm else mm))
    }
}
