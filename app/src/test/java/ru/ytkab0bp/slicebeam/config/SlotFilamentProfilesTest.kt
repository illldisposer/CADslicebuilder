package ru.ytkab0bp.slicebeam.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef
import ru.ytkab0bp.slicebeam.slic3r.ConfigOptionDef.ConfigOptionType
import ru.ytkab0bp.slicebeam.utils.FilamentSlot

class SlotFilamentProfilesTest {
    @Test fun sparseAceGatesKeepDistinctPaletteTemperaturesAfterFullSync() {
        val profiles = listOf(205, 225, 245).mapIndexed { index, temperature ->
            ConfigObject("Own slot $index").apply {
                put("filament_type", "PLA")
                put("nozzle_temperature", temperature.toString())
            }
        }
        val slots = listOf(
            FilamentSlot(0x111111, "PLA"), FilamentSlot(0x222222, "PLA"), FilamentSlot(0x333333, "PLA"),
        )
        val paletteGates = intArrayOf(0, 2, 3)
        val selectedGates = intArrayOf(0, 2, 3)
        val ordered = SlotFilamentProfiles.ownProfilesForTools(
            profiles, slots, selectedGates, profiles[0].title, 3, paletteGates,
        ) { slot -> profiles[slot].title }
        assertEquals(profiles, ordered)
        assertEquals(1, SlotFilamentProfiles.profileSlotForTool(0, intArrayOf(2, 0, 3), 3, paletteGates))
        assertEquals(0, SlotFilamentProfiles.profileSlotForTool(1, intArrayOf(2, 0, 3), 3, paletteGates))
        assertEquals(2, SlotFilamentProfiles.profileSlotForTool(2, intArrayOf(2, 0, 3), 3, paletteGates))
        assertEquals(1, SlotFilamentProfiles.profileSlotForTool(1, intArrayOf(0, 2, 3), 3, null))
    }

    @Test fun importedProjectUsesOwnTemperaturesMatchingThePhysicalAceMaterial() {
        val abs = ConfigObject("Old slot title").apply {
            put("filament_type", "ABS"); put("nozzle_temperature", "255")
        }
        val pla = ConfigObject("Own PLA").apply {
            put("filament_type", "PLA"); put("nozzle_temperature", "205")
        }
        val petg = ConfigObject("Own PETG").apply {
            put("filament_type", "PETG"); put("nozzle_temperature", "238")
        }
        val slots = listOf(FilamentSlot(0x111111, "PLA"), FilamentSlot(0x222222, "PETG"))
        val ordered = SlotFilamentProfiles.ownProfilesForTools(
            listOf(abs, pla, petg), slots, intArrayOf(1, 0), abs.title, 2,
        ) { slot -> if (slot == 1) abs.title else pla.title }
        assertEquals(listOf(petg, pla), ordered)
        val target = ConfigObject().apply { put("nozzle_temperature", "190,190") }
        val definitions = mapOf("nozzle_temperature" to ConfigOptionDef().apply {
            key = "nozzle_temperature"; type = ConfigOptionType.INTS
        })
        SlotFilamentProfiles.applyProfileVectors(target, ordered, definitions, ownValuesOnly = true)
        assertEquals("238,205", target["nozzle_temperature"])
        assertNull(SlotFilamentProfiles.ownProfilesForTools(
            listOf(abs), listOf(FilamentSlot(0x222222, "PETG")), null, abs.title, 1,
        ) { abs.title }.single())
    }

    @Test fun swappedAceGatesUseTheMatchingPhysicalSlotTemperatures() {
        val slotOne = ConfigObject("Slot 1").apply {
            put("nozzle_temperature", "205")
            put("hot_plate_temp", "55")
        }
        val slotTwo = ConfigObject("Slot 2").apply {
            put("nozzle_temperature", "245")
            put("hot_plate_temp", "80")
        }
        val profiles = listOf(slotOne, slotTwo)
        val swappedGates = intArrayOf(1, 0)
        val ordered = (0..1).map { tool ->
            profiles[SlotFilamentProfiles.profileSlotForTool(tool, swappedGates, profiles.size)]
        }
        val target = ConfigObject().apply { put("filament_colour", "#111111;#EEEEEE") }
        val definitions = mapOf(
            "nozzle_temperature" to ConfigOptionDef().apply { key = "nozzle_temperature"; type = ConfigOptionType.INTS },
            "hot_plate_temp" to ConfigOptionDef().apply { key = "hot_plate_temp"; type = ConfigOptionType.INTS },
        )

        SlotFilamentProfiles.applyProfileVectors(target, ordered, definitions, ownValuesOnly = true)

        assertEquals("245,205", target["nozzle_temperature"])
        assertEquals("80,55", target["hot_plate_temp"])
        assertEquals("#111111;#EEEEEE", target["filament_colour"])
        assertEquals(0, SlotFilamentProfiles.profileSlotForTool(0, intArrayOf(3, 2), profiles.size))
    }

    @Test fun differentToolProfilesBecomeSeparateNativeValuesWithoutChangingPrinterOffsets() {
        val pla = ConfigObject("PLA").apply {
            put("nozzle_temperature", "205")
            put("pressure_advance", "0.02")
        }
        val petg = ConfigObject("PETG").apply {
            put("nozzle_temperature", "245")
            put("pressure_advance", "0.05")
        }
        val target = ConfigObject().apply { put("z_offset", "0.10") }
        val definitions = mapOf(
            "nozzle_temperature" to ConfigOptionDef().apply { key = "nozzle_temperature"; type = ConfigOptionType.INTS },
            "pressure_advance" to ConfigOptionDef().apply { key = "pressure_advance"; type = ConfigOptionType.FLOATS },
            "z_offset" to ConfigOptionDef().apply { key = "z_offset"; type = ConfigOptionType.FLOAT },
        )

        SlotFilamentProfiles.applyProfileVectors(target, listOf(pla, petg), definitions)

        assertEquals("205,245", target["nozzle_temperature"])
        assertEquals("0.02,0.05", target["pressure_advance"])
        assertEquals("0.10", target["z_offset"])
    }

    @Test fun ownPressureValuesAndEnableFlagsReplaceImportedProjectVectors() {
        val own = listOf(
            ConfigObject("PLA").apply { put("pressure_advance", "0.035"); put("enable_pressure_advance", "1") },
            ConfigObject("PETG").apply { put("pressure_advance", "0.065"); put("enable_pressure_advance", "1") },
        )
        val target = ConfigObject().apply {
            put("pressure_advance", "0.01,0.02")
            put("enable_pressure_advance", "0,0")
            put("filament_colour", "#112233;#AABBCC")
        }
        val definitions = mapOf(
            "pressure_advance" to ConfigOptionDef().apply { key = "pressure_advance"; type = ConfigOptionType.FLOATS },
            "enable_pressure_advance" to ConfigOptionDef().apply { key = "enable_pressure_advance"; type = ConfigOptionType.BOOLS },
            "filament_colour" to ConfigOptionDef().apply { key = "filament_colour"; type = ConfigOptionType.STRINGS },
        )
        SlotFilamentProfiles.applyProfileVectors(target, own, definitions, ownValuesOnly = true)
        assertEquals("0.035,0.065", target["pressure_advance"])
        assertEquals("1,1", target["enable_pressure_advance"])
        assertEquals("#112233;#AABBCC", target["filament_colour"])
    }

    private fun profile(title: String, material: String) = ConfigObject(title).apply { put("filament_type", material) }

    @Test fun slotWithoutMatchingProfileTakesOneOfItsOwnMaterial() {
        val pla = profile("Elegoo PLA", "PLA")
        val asa = profile("Elegoo ASA", "ASA")
        val generic = profile("Generic ABS", "ABS")
        val abs = profile("Elegoo ABS", "ABS")
        val all = listOf(generic, pla, asa, abs)
        // Every slot once stored the profile that happened to be active.
        assertEquals(abs, SlotFilamentProfiles.resolveProfile(all, asa.title, asa.title, "ABS", visible = false))
        assertEquals(generic, SlotFilamentProfiles.resolveProfile(all, generic.title, pla.title, "ABS", visible = false))
        assertEquals(asa, SlotFilamentProfiles.resolveProfile(all, asa.title, asa.title, "PLA", visible = true))
    }

    @Test fun selectedSlotIsFoundFromTheActiveProfile() {
        val slots = listOf(FilamentSlot(1, "PLA"), FilamentSlot(2, "PETG"), FilamentSlot(3, "ABS"))
        assertEquals(2, SlotFilamentProfiles.inferSelectedSlot(slots, listOf("Elegoo ASA", "Elegoo ASA", "Elegoo ABS"), "Elegoo ABS", "ABS"))
        assertEquals(0, SlotFilamentProfiles.inferSelectedSlot(slots, listOf(null, null, null), "Elegoo PLA", "PLA"))
        assertEquals(0, SlotFilamentProfiles.inferSelectedSlot(slots, listOf(null, null, null), "Elegoo ASA", "ASA"))
    }
}
