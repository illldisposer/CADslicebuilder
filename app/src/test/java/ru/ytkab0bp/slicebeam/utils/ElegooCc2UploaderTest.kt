package ru.ytkab0bp.slicebeam.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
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

    private fun boundaryBytes(f: File): List<Int> {
        val d = f.readBytes(); val out = ArrayList<Int>()
        var p = ElegooCc2Uploader.CHUNK_SIZE
        while (p < d.size) { out.add(d[p].toInt() and 0xff); p += ElegooCc2Uploader.CHUNK_SIZE }
        return out
    }

    @Test fun paddingMovesChunkStartsAwayFromWhitespace() {
        val c = ElegooCc2Uploader.CHUNK_SIZE
        val head = "; HEADER_BLOCK_START\n; HEADER_BLOCK_END\n; THUMBNAIL_BLOCK_START\n; THUMBNAIL_BLOCK_END\n"
        val body = ByteArray(3 * c + 1234) { 'G'.code.toByte() }
        // Teil 2 und 3 wuerden mit Zeilenumbruch bzw. Leerzeichen beginnen
        body[c - head.length] = '\n'.code.toByte(); body[2 * c - head.length] = ' '.code.toByte()
        val src = File.createTempFile("cc2", ".gcode").apply { writeBytes(head.toByteArray() + body) }
        val dst = File.createTempFile("cc2p", ".gcode")
        assertTrue(boundaryBytes(src).any { it == 10 || it == 32 })
        val ins = ElegooCc2Uploader.paddingInsertPoint(src)
        assertEquals(head.length.toLong(), ins)
        val shift = ElegooCc2Uploader.chooseShift(ins, src.length(), { src.readBytes()[it.toInt()].toInt() }, -1)
        assertTrue(shift >= 8)
        ElegooCc2Uploader.writePadded(src, dst, ins, shift)
        assertEquals(src.length() + shift, dst.length())
        assertTrue(boundaryBytes(dst).none { it == 10 || it == 32 || it == 9 || it == 13 })
        val text = String(dst.readBytes(0, 200))
        assertTrue(text, text.contains("; THUMBNAIL_BLOCK_END\n; pad x"))
        // zweite Lage weicht der ersten aus
        val other = ElegooCc2Uploader.chooseShift(ins, src.length(), { src.readBytes()[it.toInt()].toInt() }, shift)
        assertTrue(other != shift)
    }

    @Test fun noPaddingWhenChunkStartsAreFine() {
        val src = File.createTempFile("cc2", ".gcode").apply { writeBytes(("; HEADER_BLOCK_END\n" + "G1 X1\n".repeat(400000)).toByteArray()) }
        val ins = ElegooCc2Uploader.paddingInsertPoint(src)
        val bytes = src.readBytes()
        val shift = ElegooCc2Uploader.chooseShift(ins, src.length(), { bytes[it.toInt()].toInt() }, -1)
        val starts = generateSequence(ElegooCc2Uploader.CHUNK_SIZE.toLong()) { it + ElegooCc2Uploader.CHUNK_SIZE }.takeWhile { it < bytes.size }
        if (starts.none { bytes[it.toInt()].toInt().let { b -> b == 10 || b == 32 } }) assertEquals(0, shift)
    }

    private fun File.readBytes(from: Int, n: Int) = readBytes().copyOfRange(from, from + n)
}
