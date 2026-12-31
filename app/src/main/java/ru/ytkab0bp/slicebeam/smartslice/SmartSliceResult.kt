package ru.ytkab0bp.slicebeam.smartslice

import ru.ytkab0bp.slicebeam.utils.tr
import java.util.ArrayList
import java.util.LinkedHashMap
import java.util.Locale

class SmartSliceResult internal constructor(@JvmField val geometry: GeometryAnalysis) {
    @JvmField val changes: LinkedHashMap<String, String> = LinkedHashMap()
    @JvmField val reasons: MutableList<String> = ArrayList()
    @JvmField val warnings: MutableList<String> = ArrayList()
    @JvmField var nozzleMm: Double = 0.0
    @JvmField var layerMm: Double = 0.0
    @JvmField var walls: Int = 0
    @JvmField var infillPercent: Int = 0
    @JvmField var infillPattern: String? = null
    @JvmField var support: String? = null
    @JvmField var seam: String? = null

    fun summary(): String {
        val out = StringBuilder()
        out.append(
            String.format(
                ru.ytkab0bp.slicebeam.utils.AppLanguage.current.locale,
                tr("Modell: %.1f × %.1f × %.1f mm · %d Objekt(e)\n"),
                geometry.widthMm,
                geometry.depthMm,
                geometry.heightMm,
                geometry.objectCount
            )
        )
        out.append(String.format(ru.ytkab0bp.slicebeam.utils.AppLanguage.current.locale, tr("Düse: %.2f mm · Schichthöhe: %.2f mm\n"), nozzleMm, layerMm))
        out.append(tr("Wände: ")).append(walls).append(" · Infill: ").append(infillPercent).append(" % ")
            .append(infillPattern).append('\n')
        out.append(tr("Support: ")).append(support).append(tr(" · Naht: ")).append(seam).append("\n\n")
        out.append(tr("Warum diese Einstellungen?\n"))
        for (reason in reasons) out.append("• ").append(reason).append('\n')
        if (warnings.isNotEmpty()) {
            out.append(tr("\nHinweise\n"))
            for (warning in warnings) out.append("• ").append(warning).append('\n')
        }
        out.append(tr("\nSmart Slice passt {0} Einstellungen nachvollziehbar an.", changes.size))
        return out.toString()
    }

    fun changeSummary(before: Map<String, String>?): String {
        val out = StringBuilder()
        out.append(tr("Konkrete Änderungen\n"))
        if (changes.isEmpty()) {
            return out.append(tr("Die aktuellen Orca-Einstellungen passen bereits zu dieser Auswahl.\n")).toString()
        }
        for ((key, newValue) in changes) {
            val oldValue = before?.get(key)
            out.append(displayName(key)).append(": ")
                .append(if (oldValue == null) "–" else displayValue(key, oldValue))
                .append(" → ").append(displayValue(key, newValue)).append('\n')
        }
        return out.toString()
    }

    private companion object {
        fun displayName(key: String): String = when (key) {
            "layer_height" -> tr("Schichthöhe")
            "wall_loops" -> tr("Wandlinien")
            "sparse_infill_density" -> tr("Fülldichte")
            "sparse_infill_pattern" -> tr("Füllmuster")
            "wall_generator" -> tr("Wandgenerator")
            "detect_thin_wall" -> tr("Dünne Wände erkennen")
            "extra_perimeters_on_overhangs" -> tr("Zusätzliche Wände an Überhängen")
            "spiral_mode" -> tr("Spiralvasenmodus")
            "top_shell_layers" -> tr("Obere Schichten")
            "bottom_shell_layers" -> tr("Untere Schichten")
            "enable_support" -> tr("Stützen")
            "support_type" -> tr("Stütztyp")
            "support_style" -> tr("Stützstil")
            "support_on_build_plate_only" -> tr("Stützen nur vom Druckbett")
            "support_interface_top_layers" -> tr("Stütz-Kontaktschichten")
            "seam_position" -> tr("Nahtposition")
            "outer_wall_speed" -> tr("Außenwandgeschwindigkeit")
            "top_surface_speed" -> tr("Deckflächen-Geschwindigkeit")
            "brim_type" -> tr("Druckbettrand")
            "bridge_flow" -> tr("Brückenfluss")
            "bridge_speed" -> tr("Brückengeschwindigkeit")
            "elefant_foot_compensation" -> tr("Elefantenfußausgleich")
            else -> key.replace('_', ' ')
        }

        fun displayValue(key: String, value: String?): String {
            if (value == null) return "–"
            return when (key) {
                "layer_height", "elefant_foot_compensation" -> value.replace('.', ',') + " mm"
                "outer_wall_speed", "top_surface_speed", "bridge_speed" -> value + " mm/s"
                "sparse_infill_density" -> if (value.endsWith("%")) value else value + "%"
                "wall_loops", "top_shell_layers", "bottom_shell_layers", "support_interface_top_layers" -> value + tr(" Schichten")
                "detect_thin_wall", "extra_perimeters_on_overhangs", "spiral_mode", "enable_support",
                "support_on_build_plate_only" -> if (value == "1") tr("Ein") else tr("Aus")
                "sparse_infill_pattern" -> when (value) {
                    "gyroid" -> "Gyroid"
                    "line" -> tr("Linien")
                    else -> value
                }
                "support_style" -> if (value == "default") tr("Standard") else value
                "support_type" -> when {
                    value.contains("tree") -> tr("Tree (automatisch)")
                    value.contains("normal") -> tr("Standard (automatisch)")
                    else -> value
                }
                "seam_position" -> when (value) {
                    "back" -> tr("Rückseite")
                    "aligned" -> tr("Ausgerichtet")
                    else -> value
                }
                "brim_type" -> when (value) {
                    "auto_brim" -> tr("Automatisch")
                    "no_brim" -> tr("Keiner")
                    else -> value
                }
                else -> value
            }
        }
    }
}
