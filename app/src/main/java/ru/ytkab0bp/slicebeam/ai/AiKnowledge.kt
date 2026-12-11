package ru.ytkab0bp.slicebeam.ai

import ru.ytkab0bp.slicebeam.ui.settings.OrcaFilamentSettingsCatalog
import ru.ytkab0bp.slicebeam.ui.settings.OrcaPrinterSettingsCatalog
import ru.ytkab0bp.slicebeam.ui.settings.OrcaProcessSettingsCatalog

/**
 * Cadi's knowledge: where each setting lives in the app, and which settings cause typical print defects.
 * Only the entries matching a request are put into the small on-device model's prompt.
 */
object AiKnowledge {
    data class SettingPlace(val key: String, val tab: String, val category: String, val section: String)

    data class Defect(val name: String, val words: Regex, val advice: String)

    /** German words a user might say for a setting key. */
    private val GERMAN = mapOf(
        "nozzle_temperature" to "düse temperatur nozzle",
        "nozzle_temperature_initial_layer" to "erste schicht düse temperatur",
        "hot_plate_temp" to "bett platte temperatur heizbett",
        "textured_plate_temp" to "bett platte temperatur pei",
        "layer_height" to "schichthöhe schicht",
        "initial_layer_print_height" to "erste schicht höhe",
        "sparse_infill_density" to "füllung infill dichte",
        "sparse_infill_pattern" to "füllmuster infill muster",
        "wall_loops" to "wände wandlinien perimeter",
        "brim_type" to "brim rand",
        "brim_width" to "brim breite rand",
        "brim_object_gap" to "brim abstand",
        "enable_support" to "stützen support stützstruktur",
        "support_type" to "stützen art baum tree",
        "retraction_length" to "rückzug retract länge fäden",
        "retraction_speed" to "rückzug geschwindigkeit",
        "z_hop" to "z hop anheben",
        "wipe" to "wischen wipe",
        "fan_max_speed" to "lüfter kühlung",
        "fan_min_speed" to "lüfter kühlung minimum",
        "close_fan_the_first_x_layers" to "lüfter erste schichten aus",
        "outer_wall_speed" to "geschwindigkeit außenwand",
        "inner_wall_speed" to "geschwindigkeit innenwand",
        "sparse_infill_speed" to "geschwindigkeit füllung",
        "initial_layer_speed" to "geschwindigkeit erste schicht",
        "travel_speed" to "eilgang bewegung geschwindigkeit",
        "filament_flow_ratio" to "fluss flussrate extrusion",
        "pressure_advance" to "pressure advance druckvorlauf",
        "seam_position" to "naht z-naht",
        "elefant_foot_compensation" to "elefantenfuß",
        "reduce_crossing_wall" to "wände nicht überqueren fäden",
        "ironing_type" to "bügeln glätten ironing",
        "top_shell_layers" to "obere schichten deckschichten",
        "bottom_shell_layers" to "untere schichten bodenschichten",
        "bridge_speed" to "brücken geschwindigkeit",
        "bridge_flow" to "brücken fluss",
        "skirt_loops" to "skirt umrandung",
        "raft_layers" to "raft",
        "printhost_apikey" to "zugangscode passwort",
        "print_host" to "ip adresse drucker verbindung",
    )

    val places: List<SettingPlace> by lazy {
        val out = ArrayList<SettingPlace>()
        runCatching {
            for (c in OrcaProcessSettingsCatalog.categories()) for (s in c.sections) for (k in s.keys)
                out += SettingPlace(k, "Druck", c.title, s.title)
        }
        runCatching {
            for (c in OrcaFilamentSettingsCatalog.categories()) for (s in c.sections) for (k in s.keys)
                out += SettingPlace(k, "Fil.", c.title, s.title)
        }
        runCatching {
            for (c in OrcaPrinterSettingsCatalog.leadingCategories() + OrcaPrinterSettingsCatalog.trailingCategories())
                for (s in c.sections) for (k in s.keys) out += SettingPlace(k, "Drucker", c.title, s.title)
            for (s in OrcaPrinterSettingsCatalog.extruderSections()) for (k in s.keys)
                out += SettingPlace(k, "Drucker", "Extruder 1", s.title)
        }
        out
    }

    val defects = listOf(
        Defect("Fäden / Stringing", Regex("""f[äa]den|string|haare|spinnweb"""),
            "Rückzug (Drucker > Extruder 1 > Rückzug) 0,8 mm/40 mm/s, Wischen an; Düse 5–10 °C kühler; „Wände nicht überqueren“ (Druck > Wände und Oberflächen) an; Filament trocknen (PETG zieht Feuchtigkeit)."),
        Defect("Verzug / Warping", Regex("""verzug|warp|hebt sich|ecken hoch|wölbt|durchh[äa]ng|biegt"""),
            "Bett 5 °C wärmer (Fil. > Platte), Lüfter erste 3 Schichten aus, Brim 5 mm (Druck > Brim), Teil erst auf kaltem Bett abnehmen, Kammer zu."),
        Defect("Haftet nicht", Regex("""haft|l[öo]st sich|rutscht|erste schicht h[äa]lt nicht"""),
            "Platte reinigen (Spülmittel), Bett/erste Schicht wärmer, erste Schicht langsamer (Druck > Geschwindigkeit), Brim an, Z-Offset prüfen."),
        Defect("Elefantenfuß", Regex("""elefant|unten breiter|erste schicht breit|wulst unten"""),
            "Elefantenfuß-Ausgleich 0,1–0,2 mm (Druck > Schichten und Wände > Präzision), Bett 5 °C kühler."),
        Defect("Unterextrusion", Regex("""unterextru|l[üu]cken|zu wenig material|d[üu]nne linien|l[öo]cher in"""),
            "Fluss (Fil. > Filament > Fluss) +5 %, Düse wärmer, langsamer drucken, Düse auf Verstopfung prüfen, Filament nicht verknotet."),
        Defect("Überextrusion / Kleckse", Regex("""[üu]berextru|klecks|pickel|blobs|zits|wulst"""),
            "Fluss −5 %, Düse kühler, Naht auf „Ausgerichtet“ oder Scarf-Naht (Druck > Naht)."),
        Defect("Brücken hängen durch", Regex("""br[üu]cke|h[äa]ngt durch|in der luft|durchgesackt"""),
            "Brücken-Fluss 0,85–0,9, Brücken langsamer, Lüfter 100 % bei Brücken, kürzere Spannweite oder Stützen."),
        Defect("Überhänge wellig", Regex("""[üu]berh[äa]ng|wellig unten|aufgerollt|curling"""),
            "Lüfter höher, Überhang-Geschwindigkeit runter, Stützen an (Druck > Stützen), Teil anders ausrichten."),
        Defect("Layer-Verschiebung", Regex("""verschoben|versatz|layer shift|verrutscht"""),
            "Geschwindigkeit/Beschleunigung runter, Riemen prüfen, Fäden/Hindernisse im Bauraum, Z-Hop an."),
        Defect("Schichten trennen sich", Regex("""schichten (?:l[öo]sen|trennen|brechen)|bricht zwischen|delaminat"""),
            "Düse wärmer, Lüfter niedriger (bei PETG max. 40 %), langsamer drucken."),
        Defect("Löcher in der Oberseite", Regex("""oberseite|deckel|top.*l[öo]ch|pillowing"""),
            "Obere Schichten auf 5–6 (Druck > Schalen), Füllung höher, Bügeln (Ironing) für glatte Flächen."),
        Defect("Abbruch nach Spüllinie / hängt", Regex("""h[äa]ngt|bricht ab|stoppt|friert|sp[üu]llinie|filament schneid"""),
            "Z-Hub-Typ auf Automatisch (Drucker > Extruder 1 > Z-Hub), Drucker neu starten, Schneidhebel am Druckkopf prüfen, Filament in der Box nicht verhakt."),
        Defect("Raue / scharfe Kanten", Regex("""scharf|rau|kantig|nacharbeit|schleifen"""),
            "Schichthöhe 0,12–0,16, Außenwand langsamer (30 mm/s), Scarf-Naht, Modell mit Rundungen konstruieren."),
    )

    /** Places of settings that match words of the request (max [limit]). */
    fun matchPlaces(request: String, limit: Int = 8): List<SettingPlace> {
        val words = request.lowercase().split(Regex("""[^\p{L}\p{N}_]+""")).filter { it.length >= 3 }
        if (words.isEmpty()) return emptyList()
        return places.distinctBy { it.key }.map { p ->
            val hay = (p.key.replace('_', ' ') + " " + (GERMAN[p.key] ?: "") + " " + p.section).lowercase()
            p to words.count { w -> hay.contains(w) }
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    fun matchDefects(request: String): List<Defect> = defects.filter { it.words.containsMatchIn(request.lowercase()) }

    fun placeText(p: SettingPlace): String = "${p.key}: Tab ${p.tab} > ${p.category} > ${p.section}"

    /** Offline answer without the language model; null when nothing fits. */
    fun offlineAnswer(request: String): String? {
        val t = request.lowercase()
        matchDefects(t).firstOrNull()?.let { return it.name + ": " + it.advice }
        if (Regex("""wo (?:finde|ist|sind|stell)""").containsMatchIn(t)) {
            matchPlaces(t, 2).firstOrNull()?.let { return "Das findest du unter " + it.tab + " › " + it.category + " › " + it.section + "." }
        }
        return when {
            Regex("""wie geht'?s|wie geht es|alles klar\?|was geht""").containsMatchIn(t) -> "Mir geht's gut, danke! Ich bin bereit. Was bauen wir heute?"
            Regex("""^(?:hallo|hi|hey|moin|servus|guten (?:morgen|tag|abend))\b""").containsMatchIn(t) -> "Hey! Ich bin Cadi. Sag mir einfach, was ich am Modell oder an den Einstellungen ändern soll."
            Regex("""danke""").containsMatchIn(t) -> "Gerne!"
            Regex("""wer bist du|wie heisst du|wie heißt du""").containsMatchIn(t) -> "Ich bin Cadi, die KI in deinem CADslicebuilder. Ich ändere Modelle, Einstellungen und helfe bei Druckfehlern."
            Regex("""was kannst du""").containsMatchIn(t) -> "Ich kann Teile skalieren, drehen, schneiden, Löcher bohren, Körper erstellen, Menüs öffnen, Einstellungen ändern und Druckfehler erklären."
            else -> null
        }
    }
}
