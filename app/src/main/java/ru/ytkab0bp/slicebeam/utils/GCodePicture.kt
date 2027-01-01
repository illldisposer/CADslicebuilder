package ru.ytkab0bp.slicebeam.utils

import java.io.BufferedInputStream
import java.io.InputStream
import java.util.Base64

/** Takes the largest PNG or JPG that a slicer stored at the beginning of a G-code file. */
internal object GCodePicture {
    private const val LIMIT = 2 * 1024 * 1024
    private val BEGIN = Regex("thumbnail(_JPG|_PNG)? begin (\\d+)[x ](\\d+)", RegexOption.IGNORE_CASE)
    private val STOP = listOf("EXECUTABLE_BLOCK_START", "CONFIG_BLOCK_START", "THUMBNAIL_BLOCK_END")

    /** Reads no further than necessary; the caller closes [input]. */
    fun read(input: InputStream): ByteArray? {
        val source = BufferedInputStream(input, 16 * 1024)
        var best: String? = null
        var bestSize = 0
        var size = 0
        var text: StringBuilder? = null
        var read = 0
        while (read < LIMIT) {
            val line = line(source) ?: break
            read += line.length + 1
            if (line.isBlank()) continue
            // The first command means that the head is over.
            if (!line.startsWith(";")) break
            val body = line.trimStart(';').trim()
            val current = text
            if (current != null) {
                if (body.startsWith("thumbnail", ignoreCase = true) && body.contains("end", ignoreCase = true)) {
                    if (size > bestSize) {
                        best = current.toString()
                        bestSize = size
                    }
                    text = null
                } else current.append(body)
                continue
            }
            val begin = BEGIN.find(body)
            if (begin != null) {
                size = (begin.groupValues[2].toIntOrNull() ?: 0) * (begin.groupValues[3].toIntOrNull() ?: 0)
                text = StringBuilder()
            } else if (STOP.any(body::startsWith) && (best != null || !body.startsWith("THUMBNAIL"))) break
        }
        return best?.let { runCatching { Base64.getMimeDecoder().decode(it) }.getOrNull() }?.takeIf { it.size > 16 }
    }

    private fun line(input: InputStream): String? {
        val out = StringBuilder()
        while (out.length < LIMIT) {
            val byte = input.read()
            if (byte < 0) return if (out.isEmpty()) null else out.toString()
            if (byte == '\n'.code) break
            if (byte != '\r'.code) out.append(byte.toChar())
        }
        return out.toString()
    }
}
