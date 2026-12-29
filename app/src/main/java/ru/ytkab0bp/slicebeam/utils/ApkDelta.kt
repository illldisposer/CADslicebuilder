package ru.ytkab0bp.slicebeam.utils

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Builds a new APK from the installed one plus the blocks that changed.
 * The map comes from scripts/make_update_map.py, which describes the format.
 */
internal object ApkDelta {
    const val BLOCK = 64 * 1024
    private const val HASH = 16
    private const val MAX_APK = 800L * 1024 * 1024
    private const val MAX_LITERAL = 64 * 1024 * 1024
    /** Known bytes between two missing blocks are loaded too when that saves a request. */
    private const val JOIN_GAP = 128 * 1024L

    class Piece(val offset: Long, val length: Int, val literal: ByteArray?, val hash: String?)
    class UpdateMap(val size: Long, val sha256: String, val pieces: List<Piece>)
    data class Range(val start: Long, val end: Long) { val length get() = end - start }
    class Plan(val map: UpdateMap, val known: Map<String, Long>, val ranges: List<Range>) {
        val downloadBytes = ranges.sumOf { it.length }
    }

    fun readMap(input: InputStream): UpdateMap = DataInputStream(GZIPInputStream(input).buffered(BLOCK)).use { data ->
        val magic = ByteArray(4).also(data::readFully)
        if (String(magic, Charsets.US_ASCII) != "CSU1") throw IOException("Unknown update map")
        val size = data.readLong()
        val sha = ByteArray(32).also(data::readFully)
        val count = data.readInt()
        if (size !in 1..MAX_APK || count !in 1..200_000) throw IOException("Bad update map")
        var offset = 0L
        val pieces = ArrayList<Piece>(count)
        repeat(count) {
            val kind = data.readUnsignedByte()
            val length = data.readInt()
            val limit = if (kind == 1) BLOCK else MAX_LITERAL
            if (kind > 1 || length !in 1..limit || offset + length > size) throw IOException("Bad update map")
            pieces += if (kind == 0) Piece(offset, length, ByteArray(length).also(data::readFully), null)
            else Piece(offset, length, null, hex(ByteArray(HASH).also(data::readFully)))
            offset += length
        }
        if (offset != size) throw IOException("Incomplete update map")
        UpdateMap(size, hex(sha), pieces)
    }

    /** Compares the map with the installed APK. Reads the whole file once; call from a worker thread. */
    fun plan(map: UpdateMap, installed: File): Plan {
        val known = index(installed)
        val ranges = ArrayList<Range>()
        for (piece in map.pieces) {
            if (piece.hash == null || piece.hash in known) continue
            val last = ranges.lastOrNull()
            if (last != null && piece.offset - last.end <= JOIN_GAP) {
                ranges[ranges.lastIndex] = Range(last.start, piece.offset + piece.length)
            } else ranges += Range(piece.offset, piece.offset + piece.length)
        }
        return Plan(map, known, ranges)
    }

    /**
     * Writes the new APK. [open] returns the bytes of one range of the new APK.
     * Throws when anything does not match; [target] is then deleted.
     */
    fun build(plan: Plan, installed: File, target: File, open: (Range) -> InputStream, progress: (Long) -> Unit) {
        try {
            RandomAccessFile(target, "rw").use { out ->
                out.setLength(plan.map.size)
                RandomAccessFile(installed, "r").use { old ->
                    for (piece in plan.map.pieces) {
                        val bytes = piece.literal ?: run {
                            val from = plan.known[piece.hash] ?: return@run null
                            ByteArray(piece.length).also { old.seek(from); old.readFully(it) }
                        } ?: continue
                        out.seek(piece.offset)
                        out.write(bytes)
                    }
                }
                var done = 0L
                val buffer = ByteArray(BLOCK)
                for (range in plan.ranges) open(range).use { input ->
                    out.seek(range.start)
                    var left = range.length
                    while (left > 0) {
                        val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                        if (read < 0) throw EOFException("Range ended early")
                        out.write(buffer, 0, read)
                        left -= read
                        done += read
                        progress(done)
                    }
                }
            }
            if (sha256(target) != plan.map.sha256) throw MismatchException()
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }

    class MismatchException : IOException("The rebuilt APK does not match")

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BLOCK)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return hex(digest.digest())
    }

    private fun index(apk: File): Map<String, Long> {
        val known = HashMap<String, Long>()
        RandomAccessFile(apk, "r").use { file ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BLOCK)
            for ((header, size) in entries(file)) {
                file.seek(header)
                val local = ByteArray(30).also(file::readFully)
                if (int(local, 0) != 0x04034b50L) throw IOException("Bad local header")
                var position = header + 30 + short(local, 26) + short(local, 28)
                file.seek(position)
                var left = size
                while (left > 0) {
                    val length = minOf(left, BLOCK.toLong()).toInt()
                    file.readFully(buffer, 0, length)
                    digest.update(buffer, 0, length)
                    known.putIfAbsent(hex(digest.digest().copyOf(HASH)), position)
                    position += length
                    left -= length
                }
            }
        }
        return known
    }

    /** Header offset and compressed size of every ZIP entry. */
    private fun entries(file: RandomAccessFile): List<Pair<Long, Long>> {
        val tail = ByteArray(minOf(file.length(), 65_557L).toInt())
        file.seek(file.length() - tail.size)
        file.readFully(tail)
        val end = (tail.size - 22 downTo 0).firstOrNull { int(tail, it) == 0x06054b50L } ?: throw IOException("Not a ZIP file")
        val count = short(tail, end + 10)
        val directory = ByteArray(int(tail, end + 12).toInt())
        file.seek(int(tail, end + 16))
        file.readFully(directory)
        var at = 0
        return List(count) {
            if (int(directory, at) != 0x02014b50L) throw IOException("Bad ZIP directory")
            val entry = int(directory, at + 42) to int(directory, at + 20)
            at += 46 + short(directory, at + 28) + short(directory, at + 30) + short(directory, at + 32)
            entry
        }
    }

    private fun short(b: ByteArray, i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
    private fun int(b: ByteArray, i: Int) = short(b, i).toLong() or (short(b, i + 2).toLong() shl 16)
    private fun hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        return buildString(bytes.size * 2) {
            for (b in bytes) { append(digits[(b.toInt() shr 4) and 15]); append(digits[b.toInt() and 15]) }
        }
    }
}
