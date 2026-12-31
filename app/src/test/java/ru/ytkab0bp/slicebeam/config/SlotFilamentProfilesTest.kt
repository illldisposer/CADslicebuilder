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
        assertEquals(listOf(0, 1, 2), (0..2).map {
            SlotFilamentProfiles.profileSlotForTool(it, selectedGates, slots.size, paletteGates)
        })
        assertEquals(1, SlotFilamentProfiles.profileSlotForTool(0, intArrayOf(2, 0, 3), 3, paletteGates))
        assertEquals(0, SlotFilamentProfiles.profileSlotForTool(1, intArrayOf(2, 0, 3), 3, paletteGates))
        assertEquals(2, SlotFilamentProfiles.profileSlotForTool(2, intArrayOf(2, 0, 3), 3, paletteGates))
        assertEquals(1, SlotFilamentProfiles.profileSlotForTool(1, intArrayOf(0, 2, 3), 3, null))
    }

    /** The bug from the video: PLA slots of an opened 3MF were sliced with 270 °C from the ABS profile. */
    @Test fun everySlotOfAnOpened3mfPrintsWithItsOwnMaterial() {
        fun profile(title: String, type: String, nozzle: String) = ConfigObject(title).apply {
            put("filament_type", type); put("nozzle_temperature", nozzle)
        }
        val abs = profile("Elegoo ABS", "ABS", "270")
        val petg = profile("Elegoo PETG", "PETG", "240")
        val pla = profile("Elegoo PLA", "PLA", "220")
        val wrapper = ru.ytkab0bp.slicebeam.slic3r.Slic3rConfigWrapper().apply {
            filamentConfigs.addAll(listOf(abs, petg, pla))
            presets = ConfigObject().apply { put("filament", abs.title!!) }
        }
        val definitions = mapOf("nozzle_temperature" to ConfigOptionDef().apply {
            key = "nozzle_temperature"; type = ConfigOptionType.INTS
        })
        fun nozzles() = ConfigObject().also { target ->
            SlotFilamentProfiles.applyProfileVectors(target, (0..2).map {
                SlotFilamentProfiles.projectProfile(wrapper.filamentConfigs, abs.title, abs.title,
                    TemporaryProjectSettings.slots()!![it].type)
                    .let { byMaterial -> wrapper.findFilament(TemporaryProjectSettings.profileTitle(it)) ?: byMaterial }
            }, definitions)
        }["nozzle_temperature"]
        TemporaryProjectSettings.activate(ThreeMfProjectSettings("Projekt.3mf", emptyMap(),
            listOf("ABS", "PETG", "PLA").map { mapOf("filament_colour" to "#FFFFFF", "filament_type" to it) }, emptyMap(),
            filamentSettingsImported = false))
        try {
            assertEquals(true, TemporaryProjectSettings.usesOwnFilamentProfiles)
            assertEquals("270,240,220", nozzles())
            TemporaryProjectSettings.setProfileTitle(0, "Elegoo PLA", "PLA")
            assertEquals("PLA", TemporaryProjectSettings.slots()!![0].type)
            assertEquals("220,240,220", nozzles())
            // Another material makes the chosen profile wrong, so the slot follows the material again.
            TemporaryProjectSettings.setSlots(TemporaryProjectSettings.slots()!!.also { it[0].type = "PETG" })
            assertNull(TemporaryProjectSettings.profileTitle(0))
            assertEquals("240,240,220", nozzles())
            TemporaryProjectSettings.setProfileTitle(2, "Elegoo PLA", "PLA")
            TemporaryProjectSettings.removeFilament(0)
            assertEquals("Elegoo PLA", TemporaryProjectSettings.profileTitle(1))
        } finally {
            TemporaryProjectSettings.clear()
        }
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

        SlotFilamentProfiles.applyProfileVectors(target, ordered, definitions)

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
        SlotFilamentProfiles.applyProfileVectors(target, own, definitions)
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
