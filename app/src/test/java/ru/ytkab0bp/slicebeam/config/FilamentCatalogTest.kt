package ru.ytkab0bp.slicebeam.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper
import ru.ytkab0bp.slicebeam.ui.settings.matching
import java.io.File

class FilamentCatalogTest {
    private val folder = listOf("src/main/assets/orca_profiles", "app/src/main/assets/orca_profiles").map(::File).first { it.isDirectory }
    private val known = PrinterProfiles { File(folder, "per_printer/$it.json").takeIf(File::isFile)?.readText() }
    private val catalog = FilamentCatalog(File(folder, "per_printer/filaments.json").readText())
    private val elegoo = File(folder, "Elegoo.ini").inputStream().use { Slic3rConfigWrapper(it) }
    private val cc2 = elegoo.findPrinter("Elegoo Centauri Carbon 2 0.4 nozzle")!!
    private fun make(entry: FilamentCatalog.Entry) = FilamentCatalog.create(entry, elegoo.filamentConfigs, cc2, known)
    private fun entry(brand: String, name: String) = catalog.brands.getValue(brand).first { it.name == name }

    @Test fun everyEntryGivesAPrintableProfile() {
        for (entry in catalog.brands.values.flatten()) {
            val made = make(entry)
            val nozzle = made["nozzle_temperature"]!!.toDouble()
            assertTrue(entry.name, nozzle in 150.0..450.0)
            assertTrue(entry.name, made["nozzle_temperature_range_low"]!!.toDouble() <= made["nozzle_temperature_range_high"]!!.toDouble())
            assertEquals(entry.material, SlotFilamentProfiles.materialOf(made))
            assertEquals(entry.name, made.title)
        }
    }

    @Test fun anotherBrandOnTheCentauriKeepsThePrinterCode() {
        val made = make(entry("Anycubic", "Anycubic PLA"))
        assertEquals("Anycubic", FilamentCatalog.brandOf(made))
        assertEquals(entry("Anycubic", "Anycubic PLA").nozzle, made["nozzle_temperature"])
        assertEquals(elegoo.findFilament("Elegoo PLA")!!["filament_start_gcode"], made["filament_start_gcode"])
        assertFalse(known.fits("Elegoo", "Anycubic PLA"))
        assertTrue(known.fits("Elegoo", made))
        assertTrue(catalog.brands.containsKey("eSUN"))
    }

    @Test fun itSurvivesSavingAndReading() {
        val config = Slic3rConfigWrapper().apply { filamentConfigs.add(make(entry("eSUN", "eSUN PLA+"))) }
        val back = Slic3rConfigWrapper(config.serialize().byteInputStream()).findFilament("eSUN PLA+")!!
        assertTrue(FilamentCatalog.isChosen(back))
        assertEquals("eSUN", FilamentCatalog.brandOf(back))
    }

    @Test fun anUnknownBrandCanBeTyped() {
        val pla = catalog.materials.first { it.material == "PLA" }
        val made = make(FilamentCatalog.own(" Ching Leung] ", pla))
        assertEquals("Ching Leung PLA", made.title)
        assertEquals("Ching Leung", FilamentCatalog.brandOf(made))
        assertTrue(catalog.materials.map { it.material }.containsAll(listOf("PLA", "PETG", "ABS", "ASA", "TPU")))
    }

    @Test fun searchFindsBrandAndProduct() {
        assertEquals("eSUN", matching(catalog, "esun").first())
        assertTrue("Anycubic" in matching(catalog, "pla silk"))
        assertEquals(catalog.brands.size, matching(catalog, " ").size)
    }
}
