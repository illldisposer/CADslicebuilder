package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Cc2StatusTest {
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject
    private val full get() = json("""{"extruder":{"temperature":268.4,"target":270},"heater_bed":{"temperature":99,"target":100},
        "machine_status":{"status":2,"sub_status":2075,"exception_status":[0],"progress":42},"led":{"status":1},
        "print_status":{"filename":"/local/Test.gcode","current_layer":30,"total_layer":180,"remaining_time_sec":4200,"uuid":"abc"},
        "ztemperature_sensor":{"temperature":31}}""")

    @Test fun readsPrintingStatus() {
        val s = Cc2Status.from(full)
        assertEquals(Cc2Phase.PRINTING, s.phase)
        assertEquals(listOf(42, 30, 180, 4200, 268, 270, 99, 100, 31),
            listOf(s.progress, s.layer, s.totalLayers, s.remainingSeconds, s.nozzle, s.nozzleTarget, s.bed, s.bedTarget, s.chamber))
        assertEquals("Test.gcode", s.fileName)
        assertTrue(s.errors.isEmpty())
    }

    @Test fun partialUpdateKeepsTheRest() {
        val base = full
        mergeStatus(base, json("""{"extruder":{"temperature":270},"machine_status":{"sub_status":2502}}"""))
        val s = Cc2Status.from(base)
        assertEquals(Cc2Phase.PAUSED, s.phase)
        assertEquals(270, s.nozzle); assertEquals(270, s.nozzleTarget); assertEquals(42, s.progress)
    }

    @Test fun emptyStatusIsHarmless() {
        val s = Cc2Status.from(json("{}"))
        assertEquals(Cc2Phase.BUSY, s.phase); assertNull(s.nozzle); assertNull(s.light)
    }

    @Test fun windowOpensOncePerPrint() {
        var saved = ""
        val policy = Cc2WindowPolicy("") { saved = it }
        val print = Cc2Status.from(full)
        policy.onStatus(print.copy(jobId = "", fileName = ""))
        assertEquals(Cc2WindowPolicy.Window.OPEN, policy.window)
        policy.minimize()
        policy.onStatus(print)
        assertEquals(Cc2WindowPolicy.Window.MINI, policy.window)
        assertEquals("abc", saved)
        policy.onStatus(print.copy(phase = Cc2Phase.FINISHED))
        policy.onStatus(print.copy(jobId = "next"))
        assertEquals(Cc2WindowPolicy.Window.OPEN, policy.window)
        val restarted = Cc2WindowPolicy(saved) {}
        restarted.onStatus(print)
        assertEquals(Cc2WindowPolicy.Window.MINI, restarted.window)
    }

    @Test fun idlePrinterOpensNothing() {
        val policy = Cc2WindowPolicy("") {}
        policy.onStatus(Cc2Status.from(json("""{"machine_status":{"status":1}}""")))
        assertEquals(Cc2WindowPolicy.Window.HIDDEN, policy.window)
    }

    @Test fun startUsesTheSlicedTray() {
        val trays = Cc2Tray.from(json("""{"canvas_info":{"canvas_list":[{"canvas_id":0,"connected":1,"tray_list":[
            {"tray_id":0,"filament_type":"PLA","status":1},{"tray_id":1,"filament_type":"PLA","status":0},
            {"tray_id":2,"filament_type":"ABS","filament_name":"ABS","status":1}]}]}}"""))
        val materials = listOf("PLA", "PETG", "ABS")
        fun fit(tool: Int, m: List<String> = materials) = Cc2StartPlan.slots(listOf(tool), m, trays).single().fit
        assertEquals(Cc2StartPlan.Fit.OK, fit(2))
        assertEquals(Cc2StartPlan.Fit.OTHER_MATERIAL, fit(0, listOf("ABS")))
        assertEquals(Cc2StartPlan.Fit.EMPTY, fit(1)); assertEquals(Cc2StartPlan.Fit.MISSING, fit(3))
        assertEquals("""{"storage_media":"local","filename":"a.gcode","config":{"delay_video":false,"printer_check":true,"print_layout":"A","bedlevel_force":false,"slot_map":[{"t":2,"canvas_id":0,"tray_id":2}]}}""",
            Cc2StartPlan.params("a.gcode", true, true, Cc2StartPlan.slots(listOf(2), materials, trays)).toString())
    }

    @Test fun materialNamesAreComparedByType() {
        assertTrue(Cc2StartPlan.sameMaterial("ABS", "abs")); assertTrue(Cc2StartPlan.sameMaterial("PLA-CF", "PLA"))
        assertFalse(Cc2StartPlan.sameMaterial("PLA", "PETG")); assertFalse(Cc2StartPlan.sameMaterial("PLA", "PLA+"))
    }

    @Test fun readsFileInfo() {
        val info = Cc2FileInfo.from("; x = 1\n; curr_bed_type = Cool Plate\n; filament_type = PLA;PLA;ABS\n")
        assertEquals(listOf("PLA", "PLA", "ABS"), info.materials); assertFalse(info.texturedPlate)
        assertTrue(Cc2FileInfo.from("; curr_bed_type = Textured PEI Plate\n").texturedPlate)
    }

    @Test fun runningPrintKeepsTheNozzleHot() {
        assertFalse(0 in Cc2TemperaturePolicy.allowed(nozzle = true, printing = true))
        assertTrue(0 in Cc2TemperaturePolicy.allowed(nozzle = true, printing = false))
        assertFalse(111 in Cc2TemperaturePolicy.allowed(nozzle = false, printing = false))
    }

    @Test fun cutsCameraPictures() {
        fun jpeg(vararg b: Int) = (listOf(0xff, 0xd8) + b.toList() + listOf(0xff, 0xd9)).map { it.toByte() }.toByteArray()
        val a = jpeg(1, 2, 0xff, 0); val b = jpeg(7)
        val stream = "--frame\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray() + a + "\r\n--frame\r\n\r\n".toByteArray() + b
        val reader = MjpegReader(stream.inputStream())
        assertArrayEquals(a, reader.next()); assertArrayEquals(b, reader.next()); assertNull(reader.next())
    }
}
