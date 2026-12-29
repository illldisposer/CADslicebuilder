package ru.ytkab0bp.slicebeam.printer

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** Cuts single JPEG pictures out of the printer camera's endless multipart stream. */
internal class MjpegReader(private val input: InputStream) {
    private val frame = ByteArrayOutputStream(128 * 1024)

    /** Next complete JPEG, or null at the end of the stream. */
    fun next(): ByteArray? {
        frame.reset()
        var previous = -1
        var inside = false
        while (true) {
            val byte = input.read()
            if (byte < 0) return null
            if (!inside) {
                if (previous == 0xff && byte == 0xd8) {
                    inside = true
                    frame.write(0xff)
                    frame.write(0xd8)
                }
            } else {
                frame.write(byte)
                if (previous == 0xff && byte == 0xd9) return frame.toByteArray()
                if (frame.size() > MAX_FRAME) throw IOException("Camera frame too large")
            }
            previous = byte
        }
    }

    private companion object { const val MAX_FRAME = 6 * 1024 * 1024 }
}
