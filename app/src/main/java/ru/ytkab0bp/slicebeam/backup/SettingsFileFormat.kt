package ru.ytkab0bp.slicebeam.backup

/** One "[Art: Name]" block of the settings file with its values in file order. */
internal data class SettingsSection(
    val kind: String,
    val name: String,
    val values: LinkedHashMap<String, String> = LinkedHashMap(),
)

/**
 * Plain text that people and Claude can read and edit: a comment explains every value, the line
 * below holds it as "schluessel = wert". Comments are ignored when the file comes back.
 */
internal object SettingsFileFormat {
    const val MARKER = "# CADslicebuilder-Einstellungen"
    const val PRINTER = "Drucker"
    const val PRINT = "Druckprofil"
    const val FILAMENT = "Filament"
    const val SELECTION = "Auswahl"
    const val SLOTS = "Filamentplätze"
    const val QUICK = "Slicen"
    const val APP = "App"

    fun matches(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\r', '\n').startsWith(MARKER)

    fun write(intro: List<String>, sections: List<SettingsSection>, comment: (SettingsSection, String) -> String?): String =
        buildString {
            append(MARKER).append('\n')
            intro.forEach { append("# ").append(it).append('\n') }
            for (section in sections) {
                append("\n[").append(section.kind)
                if (section.name.isNotEmpty()) append(": ").append(section.name)
                append("]\n")
                for ((key, value) in section.values) {
                    comment(section, key)?.let { append("# ").append(it.replace('\n', ' ')).append('\n') }
                    append(key).append(" = ").append(value.replace("\n", "\\n")).append('\n')
                }
            }
        }

    /** Throws [IllegalArgumentException] with the line number when a line is neither value nor comment. */
    fun parse(text: String): List<SettingsSection> {
        val sections = ArrayList<SettingsSection>()
        text.removePrefix("\uFEFF").lineSequence().forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            if (line.startsWith("[") && line.endsWith("]")) {
                val header = line.substring(1, line.length - 1)
                // Files of 1.6.20 call the section by the button that existed then.
                sections += SettingsSection(header.substringBefore(": ").trim().replace("Schnell slicen", QUICK), header.substringAfter(": ", "").trim())
                return@forEachIndexed
            }
            val separator = line.indexOf('=')
            val section = sections.lastOrNull()
            require(separator > 0 && section != null) { (index + 1).toString() }
            section.values[line.substring(0, separator).trim()] = line.substring(separator + 1).trim().replace("\\n", "\n")
        }
        return sections
    }
}
