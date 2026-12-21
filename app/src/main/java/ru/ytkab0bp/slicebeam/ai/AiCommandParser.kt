package ru.ytkab0bp.slicebeam.ai

import ru.ytkab0bp.slicebeam.ai.AiCommand.Axis

/**
 * CADslicebuilder: fast offline rule parser for German edit requests.
 * Handles the common, clear cases instantly; anything it cannot read is handed to the local LLM.
 */
object AiCommandParser {
    private const val NUM = """(\d+(?:\.\d+)?)"""

    private val NUMBER_WORDS = listOf("eine", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn")
    private val ORDINALS = listOf("erste", "zweite", "dritte", "vierte", "fünfte", "sechste", "siebte", "achte", "neunte", "zehnte")

    /** Words the rules fully account for; any other word means the sentence needs the language model. */
    private val PLAIN = Regex(
        """(?:bitte|mal|mach|mache|macht|das|es|den|die|der|dem|teil|bauteil|modell|objekt|um|auf|ein|eine|einen|einem|und|dann|danach|mir|in|mm|cm|zentimeter|""" +
            """grad|prozent|h[öo]her|h[öo]he|niedriger|flacher|breiter|breite|schmaler|l[äa]nger|l[äa]nge|k[üu]rzer|gr[öo]sser|kleiner|gleichm[äa]ssig|""" +
            """doppelt|halb|so|gross|hoch|breit|lang|schicht|schichten|dreh|drehe|kipp|kippe|spiegel|spiegle|nach|links|rechts|vorne|hinten|oben|unten|verschieb|verschiebe|schieb|schiebe|""" +
            """zentrier|zentriere|zentrieren|mitte|mittig|x|y|z|achse|d[üu]se|bett|temperatur|erste|ersten|heisser|w[äa]rmer|k[äa]lter|k[üu]hler|brim|an|aus|f[üu]llung|infill|""" +
            """st[üu]tzen|öffne|zeig|zeige|druckereinstellungen|filament|w[üu]rfel|quader|zylinder|kugel|erstelle|bau|baue|neuen|neuer|durchmesser|r[üu]ckg[äa]ngig|undo|loch|bohr|bohre|durch|""" +
            """f[äa]rb|f[äa]rbe|letzte|letzten|oberste|unterste|farbe|diese|seite|ganze|komplett|alles|[\d.x%°ø/+-]+)""")

    /** True when every word of a short sentence is covered by the rules, so the result can be trusted without the AI. */
    fun isClear(input: String): Boolean {
        val words = normalize(input).replace(Regex("""[,;:!?]|\.(?!\d)"""), " ").split(' ').filter { it.isNotEmpty() }
        return words.size <= 12 && words.all { PLAIN.matches(it) || AiColors.rgbOf(it) != null || it in ORDINALS || it.removeSuffix("n") in ORDINALS || it in NUMBER_WORDS }
    }

    /** Colours for layers, sides or the whole part; also undo and "3 Schichten kleiner". */
    private fun parseWhole(text: String): List<AiCommand>? {
        if (Regex("""^(?:bitte )?(?:mach(?:e)? )?(?:das |es |alles )?(?:wieder )?(?:r[üu]ckg[äa]ngig|undo|zur[üu]cknehmen)(?: machen| bitte)?[.!]?$""").matches(text)) return listOf(AiCommand.Undo)

        Regex("""platz (\d+)(?: ist| mit| auf|:)? (.+)""").find(text)?.let { m ->
            val c = AiColors.find(m.groupValues[2])
            if (c?.rgb != null && !text.contains("schicht") && !text.contains("seite") && m.groupValues[1].toInt() in 1..16 && Regex("""\bist\b|liegt|eingelegt|geladen""").containsMatchIn(text))
                return listOf(AiCommand.SetSlot(m.groupValues[1].toInt(), c.rgb, c.name, Regex("""(?<!\p{L})(?:petg|pla|abs|asa|tpu)(?!\p{L})""").find(text)?.value?.uppercase()))
        }

        val slot = Regex("""(?:platz|slot|filament|farbe)\s*(?:nr\.?|nummer)?\s*(\d+)""").find(text)
        val named = AiColors.find(text)
        val wants = Regex("""f[äa]rb|farbe|farbig""").containsMatchIn(text) || (named != null && Regex("""schicht|seite|komplett|ganz""").containsMatchIn(text))
        if (!wants || Regex("""loch|bohr|w[üu]rfel|zylinder|kugel|quader|schneid|temperatur|gr[öo]sser|kleiner|h[öo]her""").containsMatchIn(text)) return null
        val color = slot?.let { AiCommand.ColorRef(it.groupValues[1].toInt().takeIf { n -> n in 1..16 } ?: return null, null, "Filament " + it.groupValues[1]) } ?: named
            ?: return listOf(AiCommand.Say("Mach ich gern! In welcher Farbe denn? Sag mir die Farbe oder den Filamentplatz."))
        val body = slot?.let { text.removeRange(it.range) } ?: text
        val number = (NUMBER_WORDS.drop(1).withIndex().associate { it.value to it.index + 2 } + ("eine" to 1))
        fun count(w: String) = w.toIntOrNull() ?: number[w]
        if (Regex("""schicht""").containsMatchIn(body)) {
            Regex("""(ersten|untersten|letzten|obersten) (\d+|\p{L}+) schichten""").find(body)?.let { m ->
                val n = count(m.groupValues[2])
                if (n != null) return listOf(if (m.groupValues[1].startsWith("e") || m.groupValues[1].startsWith("u")) AiCommand.ColorLayers(1, n, color) else AiCommand.ColorLayers(-n, -1, color))
            }
            Regex("""(\d+)\.?\s*(?:bis|-)\s*(?:zur\s*)?(\d+)""").find(body)?.let { m ->
                val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
                if (a > 0 && b >= a) return listOf(AiCommand.ColorLayers(a, b, color))
            }
            val layers = sortedSetOf<Int>()
            for ((i, o) in ORDINALS.withIndex()) if (Regex("""(?<!\p{L})${o}n?(?!\p{L})""").containsMatchIn(body)) layers += i + 1
            Regex("""(?<![\d.])(\d+)(?![\d]|\.\d)""").findAll(body).forEach { m -> m.groupValues[1].toInt().takeIf { it > 0 }?.let { layers += it } }
            if (Regex("""unterste""").containsMatchIn(body)) layers += 1
            if (Regex("""letzte|oberste|ganz oben""").containsMatchIn(body)) layers += -1
            if (layers.isEmpty()) return null
            val out = ArrayList<AiCommand>()
            var from: Int? = null; var last = 0
            for (n in layers) {
                if (from != null && n == last + 1 && n > 1) { last = n; continue }
                from?.let { out += AiCommand.ColorLayers(it, last, color) }
                from = n; last = n
            }
            from?.let { out += AiCommand.ColorLayers(it, last, color) }
            return out
        }
        if (Regex("""ganz oben""").containsMatchIn(body)) return listOf(AiCommand.ColorLayers(-1, -1, color))
        val face = when {
            Regex("""(?:diese|die) (?:eine |einzelne )?seite(?! (?:oben|unten|links|rechts|vorn|hinten))""").containsMatchIn(body) && !Regex("""link|recht|vorder|vorn|hint|r[üu]ck|ober|unter|oben|unten""").containsMatchIn(body) -> AiCommand.Face.VIEW
            Regex("""link""").containsMatchIn(body) -> AiCommand.Face.LEFT
            Regex("""recht""").containsMatchIn(body) -> AiCommand.Face.RIGHT
            Regex("""vorder|vorn""").containsMatchIn(body) -> AiCommand.Face.FRONT
            Regex("""hint|r[üu]ckseite""").containsMatchIn(body) -> AiCommand.Face.BACK
            Regex("""ober|oben""").containsMatchIn(body) -> AiCommand.Face.TOP
            Regex("""unter|unten""").containsMatchIn(body) -> AiCommand.Face.BOTTOM
            else -> null
        }
        if (face != null) return listOf(AiCommand.ColorSide(face, color))
        return listOf(AiCommand.ColorAll(color))
    }

    /** Returns the understood commands, or an empty list when a clause was not understood. */
    fun parse(input: String, layers: LayerInfo = LayerInfo(0.2, 0.2)): List<AiCommand> {
        val text = normalize(input)
        if (text.isBlank()) return emptyList()
        parseWhole(text)?.let { return it }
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
            val parsed = parseLayers(clause, layers) ?: parseClause(clause) ?: return emptyList()
            result += parsed
        }
        return result
    }

    private fun parseLayers(clause: String, layers: LayerInfo): List<AiCommand>? {
        val m = Regex("""(\d+|${NUMBER_WORDS.joinToString("|")}) schicht(?:en)?(?!\p{L})""").find(clause) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: (NUMBER_WORDS.indexOf(m.groupValues[1]) + 1)
        if (n <= 0) return null
        val mm = Math.round(n * layers.height * 1000) / 1000.0
        return when {
            Regex("""kleiner|niedriger|flacher|weniger|k[üu]rzer|d[üu]nner|runter""").containsMatchIn(clause) -> listOf(AiCommand.ScaleBy(Axis.Z, -mm, -n.toDouble()))
            Regex("""gr[öo]sser|h[öo]her|mehr|dicker|l[äa]nger""").containsMatchIn(clause) -> listOf(AiCommand.ScaleBy(Axis.Z, mm, n.toDouble()))
            Regex("""abschneid|schneid.* ab|wegschneid|kapp""").containsMatchIn(clause) -> {
                val big = 10000.0
                val end = if (Regex("""unten|unterste|erste""").containsMatchIn(clause)) AiCommand.Anchor.MIN else AiCommand.Anchor.MAX
                listOf(AiCommand.Cutout(big, big, mm, AiCommand.Anchor.FULL, AiCommand.Anchor.FULL, end))
            }
            else -> null
        }
    }

    /** "10 mm vom linken Rand", "5 mm von oben" -> position on a face axis. */
    private fun edge(clause: String, lo: String, hi: String): AiCommand.Pos? {
        fun dist(word: String) = Regex("""$NUM\s*(?:mm)?\s*(?:abstand\s*)?(?:vom|von|zum|zur|der|dem|den|entfernt|\s)*\s*(?:$word)""").find(clause)?.groupValues?.get(1)?.let(::num)
        dist(lo)?.let { return AiCommand.Pos(AiCommand.Anchor.MIN, it) }
        dist(hi)?.let { return AiCommand.Pos(AiCommand.Anchor.MAX, it) }
        return null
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
            val u = edge(clause, "link", "recht"); val v = edge(clause, "vorder|vorn|unter|unten", "hint|ober|oben")
            // Numbers that describe a position or depth are not the diameter.
            val rest = clause.replace(Regex("""$NUM\s*(?:mm)?\s*(?:abstand\s*)?(?:vom|von|zum|zur|der|dem|den|entfernt|\s)*\s*(?:link|recht|vorder|vorn|unter|unten|hint|ober|oben)\p{L}*"""), " ")
            val depth = Regex("""$NUM\s*(?:mm)?\s*tief""").find(rest)
            val sizes = depth?.let { rest.removeRange(it.range) } ?: rest
            val d = Regex("""(?:ø|durchmesser|d\s*=?)\s*$NUM""").find(sizes)?.groupValues?.get(1)?.let(::num)
                ?: Regex("""$NUM(?:er|\s*mm|-mm)[\s-]*(?:grosses\s*)?(?:loch|bohrung)""").find(sizes)?.groupValues?.get(1)?.let(::num)
                ?: firstNumber(sizes) ?: 5.0
            val face = when {
                Regex("""(?:von|an der|in die) (?:der )?(?:vorn|vorder)""").containsMatchIn(rest) -> AiCommand.Face.FRONT
                Regex("""(?:von|an der|in die) (?:der )?(?:hint|r[üu]ck)""").containsMatchIn(rest) -> AiCommand.Face.BACK
                Regex("""(?:von|an der|in die) (?:der )?link""").containsMatchIn(rest) -> AiCommand.Face.LEFT
                Regex("""(?:von|an der|in die) (?:der )?recht""").containsMatchIn(rest) -> AiCommand.Face.RIGHT
                Regex("""von unten|unterseite""").containsMatchIn(rest) -> AiCommand.Face.BOTTOM
                else -> AiCommand.Face.TOP
            }
            if (d <= 0) return null
            return listOf(AiCommand.Hole(d, face, depth?.groupValues?.get(1)?.let(::num), u ?: AiCommand.Pos(), v ?: AiCommand.Pos()))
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
