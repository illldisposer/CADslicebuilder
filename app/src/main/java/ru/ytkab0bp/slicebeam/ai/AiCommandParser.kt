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
                    Regex("""zylinder|rohr|stab|quader|box|platte|w[üu]rfel|kugel|\bnut\b|rille|schlitz|kerbe|aussparung|ecke|loch""").containsMatchIn(acc.last())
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

        parseAppAction(clause)?.let { return it }
        parseRegionCut(clause)?.let { return it }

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

    private val NUM_RE = Regex(NUM)

    /** "auf 245" -> absolute; "um 5 heisser", "5 grad kälter" -> delta; else first number absolute. */
    private fun valueOrDelta(clause: String): Pair<Double?, Double?>? {
        Regex("""\bauf\s*$NUM""").find(clause)?.let { return num(it.groupValues[1]) to null }
        val n = firstNumber(clause) ?: return null
        val up = Regex("""heisser|wärmer|warmer|mehr|h[öo]her|rauf|erh[öo]h|plus""").containsMatchIn(clause)
        val down = Regex("""k[äa]lter|k[üu]hler|weniger|runter|niedriger|senk|reduzier|minus""").containsMatchIn(clause)
        return when {
            Regex("""\bum\s*$NUM""").containsMatchIn(clause) || up || down ->
                null to (if (down) -n else n)
            else -> n to null
        }
    }

    private fun parseAppAction(clause: String): List<AiCommand>? {
        val first = Regex("""erste[n]? schicht|anfang|start""").containsMatchIn(clause)

        // Menüs öffnen
        if (Regex("""^(?:öffne|oeffne|zeig|geh(?:e)? (?:zu|in)|wo (?:finde|ist|sind|stell)|bring mich|mach .* auf)""").containsMatchIn(clause) ||
            Regex("""(?:öffnen|anzeigen|aufmachen)$""").containsMatchIn(clause)
        ) {
            return when {
                Regex("""drucker|ip|adresse|zugangscode|verbindung|r[üu]ckzug|extruder""").containsMatchIn(clause) ->
                    listOf(AiCommand.Open(AiCommand.Screen.PRINTER, when {
                        Regex("""r[üu]ckzug""").containsMatchIn(clause) -> "Rückzug"
                        Regex("""ip|adresse|verbindung|zugangscode""").containsMatchIn(clause) -> null
                        else -> null
                    }))
                Regex("""filament|material|temperatur|d[üu]se|bett|l[üu]fter|petg|pla|abs|tpu""").containsMatchIn(clause) ->
                    listOf(AiCommand.Open(AiCommand.Screen.FILAMENT, when {
                        Regex("""d[üu]se|temperatur""").containsMatchIn(clause) -> "Düse"
                        Regex("""bett""").containsMatchIn(clause) -> "Platte"
                        Regex("""l[üu]fter""").containsMatchIn(clause) -> "Lüfter"
                        else -> null
                    }))
                Regex("""druck(?:einstellung|profil)|schicht|infill|f[üu]llung|brim|st[üu]tz|w[äa]nde|geschwindigkeit""").containsMatchIn(clause) ->
                    listOf(AiCommand.Open(AiCommand.Screen.PRINT, when {
                        Regex("""brim""").containsMatchIn(clause) -> "Brim"
                        Regex("""st[üu]tz""").containsMatchIn(clause) -> "Stütz"
                        Regex("""infill|f[üu]llung""").containsMatchIn(clause) -> "Füllung"
                        Regex("""schicht""").containsMatchIn(clause) -> "Schichthöhe"
                        else -> null
                    }))
                Regex("""app|einstellung""").containsMatchIn(clause) -> listOf(AiCommand.Open(AiCommand.Screen.APP, null))
                Regex("""3d|vorschau|modell|bett""").containsMatchIn(clause) -> listOf(AiCommand.Open(AiCommand.Screen.PREVIEW, null))
                else -> null
            }
        }

        val tempWord = Regex("""grad|°""").containsMatchIn(clause) && Regex("""heisser|w[äa]rmer|k[äa]lter|k[üu]hler""").containsMatchIn(clause)
        val isSetting = tempWord || Regex("""temperatur|d[üu]se|\bbett|schichth[öo]he|infill|f[üu]llung|brim|st[üu]tz|w[äa]nde|r[üu]ckzug|l[üu]fter""").containsMatchIn(clause)
        if (!isSetting) return null

        if (Regex("""brim""").containsMatchIn(clause)) {
            val off = Regex("""\baus\b|kein|ohne|weg|deaktiv""").containsMatchIn(clause)
            Regex("""(?:breite|breit)\s*(?:auf\s*)?$NUM|$NUM\s*mm""").find(clause)?.let { m ->
                val v = (m.groupValues[1].ifEmpty { m.groupValues[2] })
                if (!off) return listOf(AiCommand.SetSetting(AiCommand.Profile.PRINT, "Brim-Breite", listOf("brim_width"), v))
            }
            return listOf(AiCommand.SetSetting(AiCommand.Profile.PRINT, "Brim", listOf("brim_type"), if (off) "no_brim" else "outer_only"))
        }
        if (Regex("""st[üu]tz""").containsMatchIn(clause)) {
            val off = Regex("""\baus\b|kein|ohne|weg|deaktiv""").containsMatchIn(clause)
            return listOf(AiCommand.SetSetting(AiCommand.Profile.PRINT, "Stützen", listOf("enable_support"), if (off) "0" else "1"))
        }
        val (abs, delta) = valueOrDelta(clause) ?: return null
        fun set(p: AiCommand.Profile, label: String, keys: List<String>, suffix: String = "") =
            listOf(AiCommand.SetSetting(p, label, keys, abs?.let { AiCommand.fmtPlain(it) + suffix }, delta))
        return when {
            Regex("""\bbett|platte""").containsMatchIn(clause) -> {
                val base = listOf("hot_plate_temp", "textured_plate_temp", "eng_plate_temp", "cool_plate_temp", "supertack_plate_temp")
                if (first) set(AiCommand.Profile.FILAMENT, "Bett erste Schicht (°C)", base.map { it + "_initial_layer" })
                else set(AiCommand.Profile.FILAMENT, "Bett (°C)", base)
            }
            Regex("""d[üu]se|temperatur""").containsMatchIn(clause) || tempWord ->
                if (first) set(AiCommand.Profile.FILAMENT, "Düse erste Schicht (°C)", listOf("nozzle_temperature_initial_layer"))
                else set(AiCommand.Profile.FILAMENT, "Düse (°C)", listOf("nozzle_temperature"))
            Regex("""schichth[öo]he""").containsMatchIn(clause) -> set(AiCommand.Profile.PRINT, "Schichthöhe (mm)", listOf("layer_height"))
            Regex("""infill|f[üu]llung""").containsMatchIn(clause) -> set(AiCommand.Profile.PRINT, "Füllung (%)", listOf("sparse_infill_density"), "%")
            Regex("""w[äa]nde""").containsMatchIn(clause) -> set(AiCommand.Profile.PRINT, "Wände (Anzahl)", listOf("wall_loops"))
            Regex("""r[üu]ckzug""").containsMatchIn(clause) -> set(AiCommand.Profile.PRINTER, "Rückzug (mm)", listOf("retraction_length"))
            Regex("""l[üu]fter""").containsMatchIn(clause) -> set(AiCommand.Profile.FILAMENT, "Lüfter max. (%)", listOf("fan_max_speed"))
            else -> null
        }
    }

    private fun parseRegionCut(clause: String): List<AiCommand>? {
        // Strecken
        if (Regex("""streck|auseinanderzieh""").containsMatchIn(clause)) {
            val by = Regex("""\bum\s*$NUM""").find(clause)?.groupValues?.get(1)?.let(::num) ?: firstNumber(clause) ?: return null
            val at = Regex("""(?:bei|an|auf)\s*$NUM""").find(clause)?.groupValues?.get(1)?.let(::num)
            return listOf(AiCommand.StretchZ(at, by))
        }
        // Abschneiden bei Höhe
        Regex("""(?:schneid|kapp|trenn).*?\bbei\s*$NUM""").find(clause)?.let {
            return listOf(AiCommand.CutAbove(num(it.groupValues[1])))
        }
        val cuts = Regex("""ab(?:schneid|kapp)|schneid.*\bab\b|kapp""").containsMatchIn(clause)
        if (cuts) {
            val n = firstNumber(clause) ?: return null
            val big = 10000.0
            return when {
                Regex("""links""").containsMatchIn(clause) -> listOf(AiCommand.Cutout(n, big, big, AiCommand.Anchor.MIN, AiCommand.Anchor.FULL, AiCommand.Anchor.FULL))
                Regex("""rechts""").containsMatchIn(clause) -> listOf(AiCommand.Cutout(n, big, big, AiCommand.Anchor.MAX, AiCommand.Anchor.FULL, AiCommand.Anchor.FULL))
                Regex("""vorne|vorn\b""").containsMatchIn(clause) -> listOf(AiCommand.Cutout(big, n, big, AiCommand.Anchor.FULL, AiCommand.Anchor.MIN, AiCommand.Anchor.FULL))
                Regex("""hinten""").containsMatchIn(clause) -> listOf(AiCommand.Cutout(big, n, big, AiCommand.Anchor.FULL, AiCommand.Anchor.MAX, AiCommand.Anchor.FULL))
                Regex("""unten""").containsMatchIn(clause) -> listOf(AiCommand.Cutout(big, big, n, AiCommand.Anchor.FULL, AiCommand.Anchor.FULL, AiCommand.Anchor.MIN))
                else -> listOf(AiCommand.Cutout(big, big, n, AiCommand.Anchor.FULL, AiCommand.Anchor.FULL, AiCommand.Anchor.MAX))
            }
        }
        // Nut / Rille / Schlitz
        if (Regex("""\bnut\b|rille|schlitz|kerbe""").containsMatchIn(clause)) {
            val w = Regex("""$NUM\s*mm\s*breit|breit\w*\s*$NUM""").find(clause)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.let(::num)
            val d = Regex("""$NUM\s*mm\s*tief|tief\w*\s*$NUM""").find(clause)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.let(::num)
            val nums = allNumbers(clause)
            val width = w ?: nums.getOrNull(0) ?: 2.0
            val depth = d ?: nums.firstOrNull { it != width } ?: 1.0
            val along = Regex("""l[äa]ngs""").containsMatchIn(clause)
            val big = 10000.0
            return listOf(
                when {
                    Regex("""unten""").containsMatchIn(clause) ->
                        if (along) AiCommand.Cutout(width, big, depth, AiCommand.Anchor.CENTER, AiCommand.Anchor.FULL, AiCommand.Anchor.MIN) else AiCommand.Cutout(big, width, depth, AiCommand.Anchor.FULL, AiCommand.Anchor.CENTER, AiCommand.Anchor.MIN)
                    else ->
                        if (along) AiCommand.Cutout(width, big, depth, AiCommand.Anchor.CENTER, AiCommand.Anchor.FULL, AiCommand.Anchor.MAX) else AiCommand.Cutout(big, width, depth, AiCommand.Anchor.FULL, AiCommand.Anchor.CENTER, AiCommand.Anchor.MAX)
                },
            )
        }
        // Box-Aussparung / Ecke / rechteckiges Loch
        val boxSize = Regex("""$NUM\s*(?:mm)?\s*x\s*$NUM(?:\s*(?:mm)?\s*x\s*$NUM)?""").find(clause)
        val wantsCut = Regex("""raus|ausschneid|aussparung|ausfr[äa]s|tasche|rechteckig|eckig\w* loch|wegschneid|aushöhl|entfern""").containsMatchIn(clause) ||
            (Regex("""loch""").containsMatchIn(clause) && boxSize != null)
        if (!wantsCut) return null
        val s = boxSize?.groupValues
        val a = s?.get(1)?.let(::num) ?: firstNumber(clause) ?: return null
        val b = s?.get(2)?.let(::num) ?: a
        val c = s?.get(3)?.takeIf { it.isNotEmpty() }?.let(::num)
        val through = Regex("""durch""").containsMatchIn(clause)
        var ax = when { Regex("""links""").containsMatchIn(clause) -> AiCommand.Anchor.MIN; Regex("""rechts""").containsMatchIn(clause) -> AiCommand.Anchor.MAX; else -> AiCommand.Anchor.CENTER }
        var ay = when { Regex("""vorne|vorn\b""").containsMatchIn(clause) -> AiCommand.Anchor.MIN; Regex("""hinten""").containsMatchIn(clause) -> AiCommand.Anchor.MAX; else -> AiCommand.Anchor.CENTER }
        var az = when { Regex("""unten""").containsMatchIn(clause) -> AiCommand.Anchor.MIN; Regex("""mitte(?!g)""").containsMatchIn(clause) && !Regex("""oben""").containsMatchIn(clause) && c != null -> AiCommand.Anchor.CENTER; else -> AiCommand.Anchor.MAX }
        val big = 10000.0
        // Rechteckiges Loch von vorne/hinten durch: Y läuft durch, sonst von oben durch.
        if (through) {
            return if (Regex("""vorne|hinten|von vorn""").containsMatchIn(clause) && !Regex("""oben""").containsMatchIn(clause)) {
                listOf(AiCommand.Cutout(a, big, b, if (ax == AiCommand.Anchor.CENTER) AiCommand.Anchor.CENTER else ax, AiCommand.Anchor.FULL, AiCommand.Anchor.CENTER))
            } else if (Regex("""links|rechts|seitlich""").containsMatchIn(clause) && !Regex("""oben""").containsMatchIn(clause)) {
                listOf(AiCommand.Cutout(big, a, b, AiCommand.Anchor.FULL, if (ay == AiCommand.Anchor.CENTER) AiCommand.Anchor.CENTER else ay, AiCommand.Anchor.CENTER))
            } else listOf(AiCommand.Cutout(a, b, big, ax, ay, AiCommand.Anchor.FULL))
        }
        return listOf(AiCommand.Cutout(a, b, c ?: a, ax, ay, az))
    }
}
