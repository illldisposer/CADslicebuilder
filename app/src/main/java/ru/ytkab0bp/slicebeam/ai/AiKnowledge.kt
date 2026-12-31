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
                for (s in c.sections) for (k in s.keys)
                    out += if (k == "curr_bed_type") SettingPlace(k, "Slicen", "Senden an Drucker", "Druckplatte")
                    else SettingPlace(k, "Drucker", c.title, s.title)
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

    /** Everyday parts with their usual dimensions (nominal values, without print clearance). */
    private val PARTS = listOf(
        """18650""" to "Zelle 18650: Ø 18,4 × 65,2 mm (mit Schutzschaltung bis ca. 70 mm lang)",
        """21700""" to "Zelle 21700: Ø 21,2 × 70,2 mm",
        """\baaa\b|micro.?batterie""" to "AAA-Batterie: Ø 10,5 × 44,5 mm",
        """\baa\b|mignon""" to "AA-Batterie: Ø 14,5 × 50,5 mm",
        """cr ?2032|knopfzelle""" to "CR2032: Ø 20 × 3,2 mm",
        """9 ?v.?block""" to "9-V-Block: 48,5 × 26,5 × 17,5 mm",
        """\b608\b|kugellager|skate.?lager""" to "Kugellager 608: außen Ø 22, innen Ø 8, Breite 7 mm",
        """nema ?17""" to "NEMA 17: Flansch 42,3 × 42,3 mm, Lochabstand 31 mm (M3), Bund Ø 22 mm, Welle Ø 5 mm",
        """raspberry|\bpi [345]\b""" to "Raspberry Pi 3/4/5: Platine 85 × 56 mm, Lochabstand 58 × 49 mm, Löcher Ø 2,7 mm, 3,5 mm vom Rand",
        """esp32""" to "ESP32 DevKit (30/38 Pins, je nach Hersteller): ca. 52–55 × 28 mm – nachmessen",
        """arduino uno""" to "Arduino Uno: Platine 68,6 × 53,4 mm",
        """\bm3\b""" to "M3: Durchgangsloch 3,4 mm; Zylinderkopf Ø 5,5 × 3 mm; Mutter SW 5,5 × 2,4 mm; Einpressmutter-Loch ca. 4 mm",
        """\bm4\b""" to "M4: Durchgangsloch 4,5 mm; Zylinderkopf Ø 7 × 4 mm; Mutter SW 7 × 3,2 mm",
        """\bm5\b""" to "M5: Durchgangsloch 5,5 mm; Zylinderkopf Ø 8,5 × 5 mm; Mutter SW 8 × 4,7 mm (alte DIN: 4 mm)",
        """\bm6\b""" to "M6: Durchgangsloch 6,6 mm; Zylinderkopf Ø 10 × 6 mm; Mutter SW 10 × 5,2 mm (alte DIN: 5 mm)",
        """\bm8\b""" to "M8: Durchgangsloch 9 mm; Zylinderkopf Ø 13 × 8 mm; Mutter SW 13 × 6,8 mm (alte DIN: 6,5 mm)",
        """scheckkarte|visitenkarte|ec.?karte|kreditkarte""" to "Scheckkarte: 85,6 × 54 × 0,76 mm; Visitenkarte: 85 × 55 mm",
        """\bsd.?karte""" to "SD-Karte: 32 × 24 × 2,1 mm; microSD: 15 × 11 × 1 mm",
        """usb.?c""" to "USB-C-Stecker: 8,3 × 2,5 mm (Metallteil)",
        """usb.?a|usb.?stick""" to "USB-A-Stecker: 12 × 4,5 mm (Metallteil)",
        """teelicht""" to "Teelicht: Ø 38–39 mm, ca. 16 mm hoch",
        """getr[äa]nkedose|bierdose|\bdose""" to "Getränkedose 0,33/0,5 l: Ø 66 mm; schlanke Dose 0,25 l: Ø 53 mm",
        """pet.?flasche|flaschengewinde|flaschendeckel""" to "PET-Flasche: Gewinde PCO 1881, Mündung außen ca. Ø 28 mm",
        """lego""" to "Klemmbausteine: Raster 8 mm, Noppe Ø 4,8 × 1,7 mm, Steinhöhe 9,6 mm",
        """fahrradlenker|lenker""" to "Fahrradlenker: Griffbereich Ø 22,2 mm, Klemmung 25,4/31,8/35 mm",
        """sattelst[üu]tze""" to "Sattelstütze: häufig Ø 27,2, 30,9 oder 31,6 mm",
        """besenstiel""" to "Besenstiel: meist Ø 24 oder 28 mm",
        """din ?a4|\ba4\b""" to "DIN A4: 210 × 297 mm; A5: 148 × 210 mm; A6: 105 × 148 mm",
    ).map { Regex(it.first) to it.second }

    fun matchParts(request: String): List<String> = request.lowercase().let { t -> PARTS.filter { it.first.containsMatchIn(t) }.map { it.second } }

    fun placeText(p: SettingPlace): String = "${p.key}: Tab ${p.tab} > ${p.category} > ${p.section}"

    /** Offline answer without the language model; null when nothing fits. */
    fun offlineAnswer(request: String): String? {
        val t = request.lowercase()
        matchDefects(t).firstOrNull()?.let { return it.name + ": " + it.advice }
        if (Regex("""wo (?:finde|ist|sind|stell)""").containsMatchIn(t)) {
            matchPlaces(t, 2).firstOrNull()?.let { return "Das findest du unter " + it.tab + " › " + it.category + " › " + it.section + "." }
        }
        return when {
            Regex("""wie geht'?s|wie geht es|alles klar\?|was geht""").containsMatchIn(t) -> "Richtig gut, danke der Nachfrage! Und bei dir? Erzähl, was wir heute drucken."
            Regex("""^(?:hallo|hi|hey|moin|servus|guten (?:morgen|tag|abend))\b""").containsMatchIn(t) -> "Hey, schön dass du da bist! Woran basteln wir gerade?"
            Regex("""danke""").containsMatchIn(t) -> "Sehr gerne! Macht Spaß mit dir zu bauen."
            Regex("""wer bist du|wie heisst du|wie heißt du""").containsMatchIn(t) -> "Ich bin Cadi, die KI hier in CADslicebuilder. Ich ändere deine Teile, baue neue und helfe, wenn der Druck zickt."
            Regex("""was kannst du""").containsMatchIn(t) -> "Eine Menge: Teile größer oder ein paar Schichten kleiner machen, Löcher genau setzen, schneiden, einzelne Schichten oder Seiten färben, Körper erstellen und Einstellungen ändern. Mit einem Sprachmodell baue ich dir auch ganze Modelle nach Beschreibung."
            else -> null
        }
    }
}
