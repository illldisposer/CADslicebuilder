package ru.ytkab0bp.slicebeam.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ElegooCc2UploaderTest {
    private fun at(h: Int, m: Int, s: Int) = Calendar.getInstance().apply { set(2026, 11, 24, h, m, s) }.time

    @Test fun uniqueNameAppendsTime() {
        assertEquals("EC_0.4_Kugel_Vorderseiten_ohne_Namen_032215.gcode",
            ElegooCc2Uploader.uniqueName("EC_0.4_Kugel_Vorderseiten_ohne_Namen.gcode", at(3, 22, 15)))
    }

    @Test fun uniqueNameKeepsTimeWhenNameIsLong() {
        val long = "EC_0.4_" + "x".repeat(150) + ".gcode"
        val name = ElegooCc2Uploader.uniqueName(ElegooCc2Uploader.remoteFileName(long), at(23, 5, 9))
        assertTrue(name, name.endsWith("_230509.gcode"))
        assertTrue(name, name.length <= 96 + ".gcode".length)
    }

    @Test fun replySnippetStripsHtml() {
        val html = "<html><head><style>p{}</style><title>500</title></head><body><h1>Internal Server Error</h1></body></html>"
        assertEquals("500 Internal Server Error", ElegooCc2Uploader.replySnippet(html))
    }

    @Test fun replySnippetShortensLongReplies() {
        val r = ElegooCc2Uploader.replySnippet("a ".repeat(200))
        assertTrue(r.length <= 160)
        assertTrue(r.endsWith("…"))
    }

    @Test fun replySnippetKeepsJson() {
        assertEquals("{\"error_code\": 1009}", ElegooCc2Uploader.replySnippet("{\"error_code\": 1009}"))
    }
}
