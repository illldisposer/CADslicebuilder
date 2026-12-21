package ru.ytkab0bp.slicebeam.ai

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** German colour names and matching of a wanted colour to the loaded filament slots. */
object AiColors {
    private val NAMES = linkedMapOf(
        "schwarz" to 0x101010, "weiß" to 0xFFFFFF, "weiss" to 0xFFFFFF, "grau" to 0x808080, "silber" to 0xC0C0C0,
        "rot" to 0xE02020, "orange" to 0xFF8000, "gelb" to 0xFFE000, "gold" to 0xD4AF37, "neongrün" to 0x40FF20, "neongruen" to 0x40FF20,
        "grün" to 0x20A030, "gruen" to 0x20A030, "türkis" to 0x20C0C0, "tuerkis" to 0x20C0C0, "blau" to 0x2050E0, "hellblau" to 0x70B8FF,
        "dunkelblau" to 0x102070, "lila" to 0x8030C0, "violett" to 0x8030C0, "pink" to 0xFF50A0, "rosa" to 0xFF90C0, "magenta" to 0xE020A0,
        "braun" to 0x804020, "beige" to 0xE8D8B8,
    )
    private val WORD = Regex("""(?<!\p{L})(hell|dunkel|neon)?(schwarz|wei(?:ß|ss)|grau|silber|rot|orange|gelb|gold|gr(?:ü|ue)n|t(?:ü|ue)rkis|blau|lila|violett|pink|rosa|magenta|braun|beige)(?:e[nrsm]?|farben|farbig)?(?!\p{L})""")

    fun rgbOf(name: String): Int? {
        val n = name.lowercase().trim()
        Regex("""^#?([0-9a-f]{6})$""").find(n)?.let { return it.groupValues[1].toInt(16) }
        NAMES[n]?.let { return it }
        val m = WORD.matchEntire(n) ?: return null
        return NAMES[m.groupValues[1] + m.groupValues[2]] ?: NAMES[m.groupValues[2]]
    }

    /** First colour word in a sentence. */
    fun find(text: String): AiCommand.ColorRef? {
        val m = WORD.find(text.lowercase()) ?: return null
        val base = (m.groupValues[1] + m.groupValues[2]).replace("ss", "ß")
        return AiCommand.ColorRef(null, rgbOf(base) ?: rgbOf(m.groupValues[2]), base.replaceFirstChar { it.uppercase() })
    }

    /** Token of the command language: slot number, colour name or #RRGGBB. */
    fun token(t: String): AiCommand.ColorRef? {
        t.toIntOrNull()?.let { return if (it in 1..16) AiCommand.ColorRef(it, null, "Filament $it") else null }
        val rgb = rgbOf(t) ?: return null
        return AiCommand.ColorRef(null, rgb, if (t.startsWith("#")) family(rgb) else t.lowercase().replaceFirstChar { it.uppercase() })
    }

    /** Everyday name of a colour. */
    fun family(rgb: Int): String {
        val r = (rgb shr 16) and 255; val g = (rgb shr 8) and 255; val b = rgb and 255
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        if (mx < 45) return "Schwarz"
        if (d < 28 || d.toDouble() / mx < 0.13) return if (mx > 225) "Weiß" else if (mx < 60) "Schwarz" else "Grau"
        var h = when (mx) {
            r -> 60.0 * (g - b) / d
            g -> 60.0 * (b - r) / d + 120
            else -> 60.0 * (r - g) / d + 240
        }
        if (h < 0) h += 360
        val s = d.toDouble() / mx
        return when {
            (h in 12.0..45.0) && mx < 170 && s > 0.3 -> "Braun"
            h < 14 || h >= 345 -> if (mx > 230 && s < 0.5) "Pink" else "Rot"
            h < 42 -> if (s < 0.3) "Beige" else "Orange"
            h < 68 -> if (s < 0.25) "Beige" else "Gelb"
            h < 165 -> "Grün"
            h < 195 -> "Türkis"
            h < 255 -> "Blau"
            h < 295 -> "Lila"
            else -> "Pink"
        }
    }

    private fun distance(a: Int, b: Int) =
        abs(((a shr 16) and 255) - ((b shr 16) and 255)) + abs(((a shr 8) and 255) - ((b shr 8) and 255)) + abs((a and 255) - (b and 255))

    /** 1-based slot for [ref], or null when no loaded filament has that colour. */
    fun slotFor(ref: AiCommand.ColorRef, slots: List<Int>): Int? {
        ref.slot?.let { return it.takeIf { s -> s in 1..slots.size } }
        val want = ref.rgb ?: return null
        return slots.withIndex().filter { family(it.value) == family(want) || distance(it.value, want) < 90 }
            .minByOrNull { distance(it.value, want) }?.let { it.index + 1 }
    }
}
