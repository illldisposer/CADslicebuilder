package ru.ytkab0bp.slicebeam.components.bed_menu

/** Bed and nozzle temperature that a finished G-code file sets before its first layer. */
internal data class GCodeStartTemperatures(val bed: Int?, val nozzle: Int?) {
    companion object {
        private const val MAX_LINES = 20_000
        private val target = Regex("""^M(104|109|140|190)\b[^;]*?\bS(\d+)""")

        fun read(lines: Sequence<String>): GCodeStartTemperatures? {
            var bed: Int? = null
            var nozzle: Int? = null
            for (line in lines.take(MAX_LINES)) {
                if (line.startsWith(";LAYER_CHANGE") || line.startsWith("; CHANGE_LAYER")) break
                val match = target.find(line) ?: continue
                val value = match.groupValues[2].toInt()
                if (value == 0) continue
                if (match.groupValues[1] == "140" || match.groupValues[1] == "190") bed = value else nozzle = value
            }
            return if (bed == null && nozzle == null) null else GCodeStartTemperatures(bed, nozzle)
        }
    }
}
