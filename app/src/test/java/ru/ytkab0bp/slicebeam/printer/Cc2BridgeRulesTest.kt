package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class Cc2BridgeRulesTest {
    private fun status(phase: Cc2Phase, job: String = "j1", file: String = "Ring.gcode") = Cc2Status(
        phase, file, job, 40, 10, 25, 4000, 270, 270, 100, 100, 38, true, listOf(12), false,
    )

    private fun command(action: String) = Cc2BridgeRules.command(
        JsonParser.parseString("""{"command":{"id":"a","action":"$action","job":"j1","file":"Ring.gcode"}}""").asJsonObject,
    )!!

    @Test fun reportsStateWithoutPrinterAddress() {
        val json = Cc2BridgeRules.status(status(Cc2Phase.PRINTING), true)
        assertEquals("PRINTING", json.get("phase").asString)
        assertEquals(40, json.get("progress").asInt)
        assertEquals(12, json.getAsJsonArray("errors")[0].asInt)
        assertFalse(json.keySet().any { it.contains("host") || it.contains("code") })
        assertEquals("{\"connected\":false}", Cc2BridgeRules.status(null, false).toString())
    }

    @Test fun readsServerAddress() {
        assertEquals("https://meine.vercel.app", Cc2BridgeRules.server(" Meine.vercel.app/ "))
        assertEquals("https://meine.vercel.app", Cc2BridgeRules.server("https://meine.vercel.app/mcp/abc"))
        listOf("", "http://meine.vercel.app", "https://localhost", "https://a:b@x.de", "zwei worte.de").forEach { assertNull(it, Cc2BridgeRules.server(it)) }
        // Must match the server: sha256 of the key in lower case hex.
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Cc2BridgeRules.fingerprint("abc"))
    }

    @Test fun knowsNoStartCommand() {
        assertNull(command("start").action)
        assertNull(command("resume").action)
        assertNull(Cc2BridgeRules.command(JsonParser.parseString("{}").asJsonObject))
    }

    @Test fun pausesOnlyTheSameRunningPrint() {
        val pause = command("pause")
        assertNull(Cc2BridgeRules.refuse(pause, status(Cc2Phase.PRINTING)))
        assertEquals("not_printing", Cc2BridgeRules.refuse(pause, status(Cc2Phase.PAUSED)))
        assertEquals("not_printing", Cc2BridgeRules.refuse(pause, status(Cc2Phase.IDLE)))
        assertEquals("other_print", Cc2BridgeRules.refuse(pause, status(Cc2Phase.PRINTING, job = "j2")))
        assertEquals("no_connection", Cc2BridgeRules.refuse(pause, null))
    }

    @Test fun cancelsAlsoAPausedPrint() {
        val cancel = command("cancel")
        assertNull(Cc2BridgeRules.refuse(cancel, status(Cc2Phase.PAUSED)))
        assertEquals("not_printing", Cc2BridgeRules.refuse(cancel, status(Cc2Phase.FINISHED)))
        assertEquals("other_print", Cc2BridgeRules.refuse(cancel, status(Cc2Phase.PRINTING, file = "Haube.gcode")))
    }
}
