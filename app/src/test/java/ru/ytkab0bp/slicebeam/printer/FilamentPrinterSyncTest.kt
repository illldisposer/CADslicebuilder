package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.ytkab0bp.slicebeam.config.ConfigObject

class FilamentPrinterSyncTest {
    private val profiles = listOf("Elegoo ABS" to "ABS", "Elegoo PETG" to "PETG", "Elegoo PETG PRO" to "PETG",
        "Elegoo PLA" to "PLA", "Elegoo PLA Matte" to "PLA", "Meins PLA" to "PLA").map { (title, type) ->
        ConfigObject(title).apply { put("filament_type", type) }
    }

    private fun tray(type: String, name: String, brand: String = "ELEGOO") = Cc2Tray(0, 0, type, name, true, brand)
    private fun pick(tray: Cc2Tray, previous: String? = null) = FilamentPrinterSync.profileFor(profiles, tray, previous)

    @Test fun theProductNameFindsItsProfile() {
        assertEquals("Elegoo PLA Matte", pick(tray("PLA", "PLA Matte"), "Elegoo PLA"))
        assertEquals("Elegoo PETG PRO", pick(tray("PETG", "PETG PRO")))
    }

    @Test fun aPlainMaterialKeepsTheOwnChoice() {
        assertEquals("Meins PLA", pick(tray("PLA", "PLA"), "Meins PLA"))
        assertEquals("Elegoo PLA", pick(tray("PLA", "PLA"), "Elegoo ABS"))
        assertEquals("Elegoo PLA", pick(tray("PLA", "")))
    }

    @Test fun anUnknownBrandFallsBackToTheMaterial() {
        assertEquals("Elegoo ABS", pick(tray("ABS", "", "")))
        assertNull(pick(tray("TPU", "TPU 95A")))
    }

    @Test fun colorAndBrandAreReadFromTheCanvas() {
        val json = """{"canvas_info":{"canvas_list":[{"canvas_id":0,"connected":1,"tray_list":[
            {"tray_id":0,"brand":"ELEGOO","filament_type":"PETG","filament_name":"PETG","filament_color":"#0A0B0C","status":1},
            {"tray_id":1,"filament_type":"","filament_color":"","status":0}]}]}}"""
        val trays = Cc2Tray.from(JsonParser.parseString(json).asJsonObject)
        assertEquals(0xFF0A0B0C.toInt(), trays[0].color)
        assertEquals("ELEGOO", trays[0].brand)
        assertNull(trays[1].color)
    }
}
