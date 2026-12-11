package ru.ytkab0bp.slicebeam.utils

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

/**
 * CADslicebuilder: printer thumbnail for the Elegoo Centauri Carbon 2.
 *
 * The official OrcaSlicer CC2 profile writes exactly one 144x144 PNG thumbnail, directly after
 * `; HEADER_BLOCK_END`, wrapped in `; THUMBNAIL_BLOCK_START` / `; THUMBNAIL_BLOCK_END` with
 * 78-character base64 rows. Earlier app versions prepended an additional 300x300 image in front of
 * the header; the printer showed that only sometimes. This writes the block exactly like Orca does.
 */
object ElegooCc2Thumbnail {
    const val SIZE = 144
    private const val ROW_LENGTH = 78
    private const val HEAD_LIMIT = 512 * 1024
    private const val HEADER_END = "; HEADER_BLOCK_END\n"
    private val EXISTING_BLOCK = Regex("; THUMBNAIL_BLOCK_START\n[\\s\\S]*?; THUMBNAIL_BLOCK_END\n\n?")

    /** One Orca-style thumbnail block for an already base64-encoded PNG. */
    @JvmStatic
    fun block(pngBase64: String, size: Int = SIZE): String = buildString {
        append("; THUMBNAIL_BLOCK_START\n")
        append("\n;\n; thumbnail begin ").append(size).append('x').append(size).append(' ')
            .append(pngBase64.length).append('\n')
        pngBase64.chunked(ROW_LENGTH).forEach { append("; ").append(it).append('\n') }
        append("; thumbnail end\n")
        append("; THUMBNAIL_BLOCK_END\n\n")
    }

    /**
     * Puts [block] behind the header block of [head] (the beginning of a G-code file) and drops any
     * thumbnail block that is already there. Without a header block the thumbnail goes first.
     */
    @JvmStatic
    fun insert(head: String, block: String): String {
        val cleaned = EXISTING_BLOCK.replace(head, "")
        val end = cleaned.indexOf(HEADER_END)
        if (end < 0) return block + cleaned
        var at = end + HEADER_END.length
        if (cleaned.startsWith("\n", at)) at++
        return cleaned.substring(0, at) + block + cleaned.substring(at)
    }

    /** Copies [source] to [destination] with [block] inserted; the G-code bytes stay unchanged. */
    @JvmStatic
    fun write(source: File, destination: File, block: String) {
        FileInputStream(source).use { input ->
            val headBytes = readUpTo(input, HEAD_LIMIT)
            // ISO-8859-1 maps every byte to one char, so the head is written back byte for byte.
            val head = String(headBytes, Charsets.ISO_8859_1)
            FileOutputStream(destination).use { out ->
                out.write(insert(head, block).toByteArray(Charsets.ISO_8859_1))
                input.copyTo(out, 64 * 1024)
            }
        }
    }

    /** True when [file] has a 144x144 thumbnail in its first part. */
    @JvmStatic
    fun contains(file: File): Boolean = FileInputStream(file).use {
        String(readUpTo(it, HEAD_LIMIT + 64 * 1024), Charsets.ISO_8859_1).contains("; thumbnail begin ${SIZE}x$SIZE ")
    }

    private fun readUpTo(input: InputStream, limit: Int): ByteArray {
        val buffer = ByteArray(limit)
        var filled = 0
        while (filled < limit) {
            val read = input.read(buffer, filled, limit - filled)
            if (read < 0) break
            filled += read
        }
        return buffer.copyOf(filled)
    }
}
