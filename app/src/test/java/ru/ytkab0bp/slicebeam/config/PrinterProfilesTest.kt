package ru.ytkab0bp.slicebeam.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper
import ru.ytkab0bp.slicebeam.slic3r.Slic3rUtils
import ru.ytkab0bp.slicebeam.utils.FilamentSlot
import java.io.File

/** Runs over every bundled printer, so a brand with wrong or missing profiles cannot slip in. */
class PrinterProfilesTest {
    private val folder = listOf("src/main/assets/orca_profiles", "app/src/main/assets/orca_profiles").map(::File).first { it.isDirectory }
    private val known = PrinterProfiles { File(folder, "per_printer/$it.json").takeIf(File::isFile)?.readText() }
    /** These brands ship no PLA. */
    private val highTemperatureOnly = setOf("iQ", "MagicMaker")
    private fun bundle(brand: String) = File(folder, "$brand.ini").inputStream().use { Slic3rConfigWrapper(it) }
    private fun ConfigObject.number(key: String) = get(key)?.split(',')?.first()?.trim()?.toDoubleOrNull()

    @Test fun everyPrinterHasItsBrandFilamentsAndPrintProfiles() {
        val problems = ArrayList<String>()
        var count = 0
        for (file in folder.listFiles { f -> f.extension == "ini" }!!) {
            val bundle = bundle(file.nameWithoutExtension)
            for (printer in bundle.printerConfigs) {
                count++
                val name = "${file.name}: ${printer.title}"
                if (known.brandOf(printer) != file.nameWithoutExtension) problems += "$name Marke ${known.brandOf(printer)}"
                val nozzle = printer["printer_variant"] ?: Slic3rUtils.firstNozzleDiameter(printer["nozzle_diameter"])
                val prints = known.printsFor(bundle.printConfigs, printer, nozzle)
                if (prints.isEmpty()) problems += "$name kein Druckprofil"
                if (file.nameWithoutExtension !in highTemperatureOnly && known.choose(bundle.filamentConfigs, printer, "PLA") == null) problems += "$name kein PLA"
                for (filament in bundle.filamentConfigs) {
                    val made = known.filamentsFor(filament, listOf(printer)).single()
                    val temperature = made.number("nozzle_temperature") ?: 0.0
                    if (filament.title == "Désactivé") continue
                    val low = made.number("nozzle_temperature_range_low") ?: 0.0
                    val high = made.number("nozzle_temperature_range_high") ?: 0.0
                    if (temperature !in 150.0..450.0 || low > high || (made.number("hot_plate_temp") ?: -1.0) < 0) problems += "$name ${filament.title} $temperature $low-$high"
                }
            }
        }
        File(System.getProperty("java.io.tmpdir"), "printer-profiles.txt").writeText("$count\n" + problems.joinToString("\n"))
        assertEquals("", problems.joinToString("\n").take(2000))
        assertTrue(count > 900)
    }

    @Test fun modelsOfABrandGetTheirOwnValues() {
        val bundle = bundle("Anycubic")
        val kobra = bundle.findPrinter("Anycubic Kobra 3 0.4 nozzle")!!
        val pla = bundle.findFilament("Anycubic PLA")!!
        val made = known.filamentsFor(pla, listOf(kobra)).single()
        assertEquals("210", made["nozzle_temperature"])
        assertEquals("Anycubic PLA", made.title)
        val both = known.filamentsFor(pla, bundle.printerConfigs)
        assertTrue(both.size > 1)
        assertEquals(both.size, both.map { it.title }.toSet().size)
    }

    @Test fun filamentsFollowThePrinter() {
        val bambu = bundle("BBL"); val elegoo = bundle("Elegoo")
        val p1s = bambu.findPrinter("Bambu Lab P1S 0.4 nozzle")!!
        val cc2 = elegoo.findPrinter("Elegoo Centauri Carbon 2 0.4 nozzle")!!
        assertTrue(known.fits("BBL", "Bambu PLA Basic"))
        assertFalse(known.fits("BBL", "Elegoo PLA"))
        assertFalse(known.fits("Elegoo", "Bambu PLA Basic"))
        assertTrue(known.fits("Elegoo", "Mein PLA"))
        assertFalse(known.fits("Elegoo", "Generic PLA · Bambu Lab P1S"))
        val all = elegoo.filamentConfigs + bambu.filamentConfigs
        assertEquals("Bambu PLA Basic", known.choose(all, p1s, "PLA")?.title)
        assertEquals("Bambu ABS", known.choose(all, p1s, "ABS")?.title)
        assertEquals("Elegoo PLA", known.choose(all, cc2, "PLA")?.title)
        val slots = listOf(FilamentSlot(1, "PLA"), FilamentSlot(2, "ABS"), FilamentSlot(3, "PLA"))
        assertEquals(listOf("Bambu PLA Basic", "Bambu ABS", "Mein PLA"), PrinterPalettes.assign(known,
            all + ConfigObject("Mein PLA").apply { put("filament_type", "PLA") }, p1s, slots, listOf("Elegoo PLA", "Elegoo ABS", "Mein PLA")))
        val back = PrinterPalettes.read(PrinterPalettes.write(slots, listOf("Elegoo PLA", null, "Mein PLA"), 2))!!
        assertEquals(listOf("Elegoo PLA", null, "Mein PLA"), back.titles)
        assertEquals(listOf("PLA", "ABS", "PLA"), back.slots.map { it.type })
        assertEquals(2, back.selected)
    }

    @Test fun sameNameOfTwoBrandsMeansTheOneOfTheActivePrinter() {
        fun print(printer: String, speed: String) = ConfigObject("0.20mm Standard").apply {
            put("compatible_printers", printer); put("outer_wall_speed", speed)
        }
        val config = Slic3rConfigWrapper()
        config.printConfigs.add(print("CC2", "160")); config.printConfigs.add(print("P1S", "200"))
        config.presets = ConfigObject().apply { put("printer", "P1S") }
        assertEquals("200", config.findPrint("0.20mm Standard")!!["outer_wall_speed"])
        config.presets!!.put("printer", "Anderer")
        assertEquals("160", config.findPrint("0.20mm Standard")!!["outer_wall_speed"])
    }

    @Test fun repairLeavesEditedProfilesAlone() {
        val config = Slic3rConfigWrapper(); val bundle = bundle("Anycubic")
        val kobra = bundle.findPrinter("Anycubic Kobra 3 0.4 nozzle")!!
        config.printerConfigs.add(kobra)
        config.filamentConfigs.add(ConfigObject(bundle.findFilament("Anycubic PLA")!!))
        config.filamentConfigs.add(ConfigObject(bundle.findFilament("Anycubic PETG")!!).apply { put("nozzle_temperature", "247") })
        config.presets = ConfigObject().apply { put("printer", kobra.title) }
        val reloaded = Slic3rConfigWrapper(config.serialize().byteInputStream())
        assertEquals(1, PrinterProfileRepair.repair(reloaded, known) { bundle(it) })
        assertEquals("210", reloaded.findFilament("Anycubic PLA")!!["nozzle_temperature"])
        assertEquals("247", reloaded.findFilament("Anycubic PETG")!!["nozzle_temperature"])
        assertEquals(0, PrinterProfileRepair.repair(reloaded, known) { bundle(it) })
    }

    @Test fun flushRangeReachesThePrintTemperature() {
        val abs = ConfigObject("x").apply { put("filament_type", "ABS"); put("nozzle_temperature", "285") }
        PrinterProfiles.completeRange(abs)
        assertEquals("285", abs["nozzle_temperature_range_high"])
        assertEquals("240", abs["nozzle_temperature_range_low"])
        assertNotNull(known.brandOf(ConfigObject("K").apply { put("printer_model", "Anycubic Kobra 3 V2") }))
    }
}
