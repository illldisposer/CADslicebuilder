package ru.ytkab0bp.slicebeam.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef
import ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef.ConfigOptionType

class SettingsFileTest {
    private fun definition(name: String, kind: ConfigOptionType, default: String) = name to ConfigOptionDef().apply {
        key = name; type = kind; defaultValue = default
    }

    private val definitions = mapOf(
        definition("nozzle_temperature", ConfigOptionType.INTS, "200"),
        definition("filament_flow_ratio", ConfigOptionType.FLOATS, "1"),
    )
    private val pla = ConfigObject("Elegoo PLA").apply {
        put("nozzle_temperature", "220")
        put("filament_start_gcode", "G1 X0\n; Ende = 1")
        put("printhost_apikey", "geheim")
    }

    private fun section() = SettingsSection(SettingsFileFormat.FILAMENT, "Elegoo PLA",
        SettingsDiff.effectiveValues(pla, listOf("nozzle_temperature", "filament_flow_ratio"), definitions))

    private fun diff(section: SettingsSection, stored: ConfigObject? = pla) =
        SettingsDiff.profile(section, stored, definitions, { it }, { it?.name ?: "UNKNOWN" })

    @Test fun exportHoldsDefaultsButNoAccessCode() {
        val text = SettingsFileFormat.write(listOf("Test"), listOf(section())) { _, key -> "Hilfe zu $key" }
        assertTrue(SettingsFileFormat.matches(text))
        assertTrue("filament_flow_ratio = 1" in text)
        assertFalse("geheim" in text)
        assertFalse("printhost_apikey" in text)
    }

    @Test fun anUntouchedFileChangesNothing() {
        val text = SettingsFileFormat.write(emptyList(), listOf(section())) { _, _ -> "Hilfe" }
        assertEquals(emptyList<SettingsChange>(), diff(SettingsFileFormat.parse(text.replace("\n", "\r\n")).single()))
    }

    @Test fun onlyRealDifferencesAreListed() {
        val changes = diff(SettingsSection(SettingsFileFormat.FILAMENT, "Elegoo PLA",
            linkedMapOf("nozzle_temperature" to "215", "filament_flow_ratio" to "1.0")))
        assertEquals("nozzle_temperature", changes.single().key)
        assertEquals("220", changes.single().old)
        assertEquals("215", changes.single().new)
        assertNull(changes.single().problem)
    }

    @Test fun wrongValuesAreRefusedWithAReason() {
        fun problem(key: String, value: String) =
            diff(SettingsSection(SettingsFileFormat.FILAMENT, "Elegoo PLA", linkedMapOf(key to value))).single().problem
        assertEquals("OUT_OF_RANGE", problem("nozzle_temperature", "2200"))
        assertEquals("INVALID_NUMBER", problem("nozzle_temperature", "heiss"))
        assertEquals("UNKNOWN", problem("gibt_es_nicht", "1"))
    }

    @Test fun anAccessCodeInTheFileIsIgnored() {
        assertEquals(emptyList<SettingsChange>(), diff(SettingsSection(SettingsFileFormat.PRINTER, "Elegoo PLA",
            linkedMapOf("printhost_apikey" to "anderer"))))
    }

    @Test fun aNewProfileComesAsOneEntry() {
        val change = diff(section(), stored = null).single()
        assertNull(change.problem)
        assertEquals("220", change.newProfile!!["nozzle_temperature"])
    }

    @Test fun aBrokenLineIsNamed() {
        val error = runCatching { SettingsFileFormat.parse(SettingsFileFormat.MARKER + "\n[App]\nkaputt") }.exceptionOrNull()
        assertEquals("3", error?.message)
    }

    @Test fun slotsAndQuickValuesAreChecked() {
        val slots = SettingsSection(SettingsFileFormat.SLOTS, "", linkedMapOf("T0" to "PLA | #FF8800 | Elegoo PLA", "T1" to " | #000000 | "))
        val parsed = SettingsFile.parseSlots(slots) { it == "Elegoo PLA" }!!
        assertEquals(0xFFFF8800.toInt(), parsed[0].first.color)
        assertNull(parsed[1].first.type)
        assertNull(SettingsFile.parseSlots(slots) { false })
        val quick = linkedMapOf("schichthoehe" to "0,2", "fuellung" to "100", "stuetzen" to "0", "brim" to "1", "brim_breite" to "5")
        val values = SettingsFile.parseQuick(SettingsSection(SettingsFileFormat.QUICK, "Elegoo PLA", quick))
        assertNotNull(values)
        assertEquals("0.2", values!!.layerHeight)
        assertNull(SettingsFile.parseQuick(SettingsSection(SettingsFileFormat.QUICK, "x", LinkedHashMap(quick).apply { put("fuellung", "101") })))
    }

    private fun nozzle(size: String, height: String) = ConfigObject("0.20mm Standard").apply {
        put("compatible_printers", "\"CC2 $size nozzle\""); put("layer_height", height)
    }

    @Test fun profilesWithTheSameNameAreToldApartByTheirPrinter() {
        val profiles = listOf(nozzle("0.4", "0.2"), nozzle("0.6", "0.3"), ConfigObject("Eigenes"))
        fun print(vararg values: Pair<String, String>) = SettingsSection(SettingsFileFormat.PRINT, "0.20mm Standard", linkedMapOf(*values))
        val second = print("compatible_printers" to "CC2 0.6 nozzle")
        assertEquals(1, SettingsDiff.occurrence(second, listOf(second), profiles))
        // Without the printer only a complete file keeps the order.
        val a = print(); val b = print()
        assertEquals(1, SettingsDiff.occurrence(b, listOf(a, b), profiles))
        assertEquals(-1, SettingsDiff.occurrence(a, listOf(a), profiles))
        assertEquals(0, SettingsDiff.occurrence(SettingsSection(SettingsFileFormat.PRINT, "Eigenes"), emptyList(), profiles))
        assertNull(SettingsDiff.occurrence(SettingsSection(SettingsFileFormat.PRINT, "Neu"), emptyList(), profiles))
    }
}
