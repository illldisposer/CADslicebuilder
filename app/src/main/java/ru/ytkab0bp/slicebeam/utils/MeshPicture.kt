package ru.ytkab0bp.slicebeam.utils

import android.graphics.Bitmap
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Preview pictures of STL and 3MF files, drawn without loading them onto the plate. */
internal object MeshPicture {
    /** Calls back with 9 numbers per triangle; the array is used again for the next one. */
    fun interface Triangles { fun read(each: (FloatArray) -> Unit) }

    private const val BACKGROUND = 0xFF23272D.toInt()
    private val STORED = listOf("metadata/plate_1.png", "metadata/thumbnail.png", ".thumbnails/thumbnail_3mf.png",
        "auxiliaries/.thumbnails/thumbnail_3mf.png", "thumbnails/thumbnail.png")

    fun stl(file: File, size: Int): Bitmap? = bitmap(draw(size) { each -> readStl(file, each) }, size)

    /** The picture stored in a 3MF, as the slicer that wrote it saw the plate. */
    fun stored3mf(file: File): ByteArray? = ZipFile(file).use { zip ->
        val entries = zip.entries().toList().associateBy { it.name.trimStart('/').lowercase() }
        val entry = STORED.firstNotNullOfOrNull(entries::get)
            ?: entries.entries.firstOrNull { it.key.contains("thumbnail") && it.key.endsWith(".png") }?.value
        entry?.let { zip.getInputStream(it).use(InputStream::readBytes) }
    }

    fun mesh3mf(file: File, size: Int): Bitmap? {
        val mesh = MeshSolidify.read3mf(file) ?: return null
        val corner = FloatArray(9)
        return bitmap(draw(size) { each ->
            for (t in 0 until mesh.triangleCount) {
                for (k in 0..2) for (c in 0..2) corner[k * 3 + c] = mesh.v[mesh.f[t * 3 + k] * 3 + c]
                each(corner)
            }
        }, size)
    }

    private fun bitmap(pixels: IntArray?, size: Int): Bitmap? =
        pixels?.let { Bitmap.createBitmap(it, size, size, Bitmap.Config.ARGB_8888) }

    /** Reads binary and text STL. */
    internal fun readStl(file: File, each: (FloatArray) -> Unit) {
        val length = file.length()
        if (length < 84) return
        val count = DataInputStream(file.inputStream().buffered()).use { input ->
            input.skipFully(80)
            Integer.reverseBytes(input.readInt()).toLong() and 0xFFFFFFFFL
        }
        // Some programs write "solid" into binary files too, so only the length decides.
        if (84 + count * 50 <= length && count > 0) BufferedInputStream(file.inputStream(), 1 shl 16).use { input ->
            input.skipFully(84)
            val record = ByteArray(50)
            val buffer = java.nio.ByteBuffer.wrap(record).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val corner = FloatArray(9)
            for (i in 0 until count) {
                if (!input.readFully(record)) return
                for (k in 0 until 9) corner[k] = buffer.getFloat(12 + k * 4)
                each(corner)
            }
        } else file.bufferedReader(Charsets.ISO_8859_1).useLines { lines ->
            val corner = FloatArray(9)
            var at = 0
            for (line in lines) {
                val text = line.trim()
                if (!text.startsWith("vertex", ignoreCase = true)) continue
                val words = text.split(' ', '\t').filter(String::isNotEmpty)
                if (words.size < 4) continue
                for (k in 0..2) corner[at + k] = words[k + 1].toFloatOrNull() ?: return
                at += 3
                if (at == 9) { at = 0; each(corner) }
            }
        }
    }

    private fun InputStream.skipFully(count: Int) {
        var left = count
        while (left > 0) {
            val done = skip(left.toLong()).toInt()
            if (done > 0) left -= done else if (read() >= 0) left-- else return
        }
    }

    private fun InputStream.readFully(target: ByteArray): Boolean {
        var at = 0
        while (at < target.size) {
            val done = read(target, at, target.size - at)
            if (done < 0) return false
            at += done
        }
        return true
    }

    /** View from the front right, a little from above. Null when there is nothing to see. */
    internal fun draw(size: Int, triangles: Triangles): IntArray? {
        val low = FloatArray(3) { Float.MAX_VALUE }
        val high = FloatArray(3) { -Float.MAX_VALUE }
        fun sx(x: Float, y: Float) = x * 0.866f + y * 0.5f
        fun sy(x: Float, y: Float, z: Float) = z * 0.866f + (-x * 0.5f + y * 0.866f) * 0.5f
        fun depth(x: Float, y: Float, z: Float) = (-x * 0.5f + y * 0.866f) * 0.866f - z * 0.5f
        triangles.read { t ->
            for (k in 0..2) {
                val x = t[k * 3]; val y = t[k * 3 + 1]; val z = t[k * 3 + 2]
                if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
                val p = floatArrayOf(sx(x, y), sy(x, y, z), 0f)
                for (c in 0..1) { low[c] = min(low[c], p[c]); high[c] = max(high[c], p[c]) }
            }
        }
        val extent = max(high[0] - low[0], high[1] - low[1])
        if (!extent.isFinite() || extent <= 0f) return null
        // Twice the size first, which smooths the edges afterwards.
        val big = size * 2
        val scale = big * 0.88f / extent
        val offX = (big - (high[0] - low[0]) * scale) / 2 - low[0] * scale
        val offY = (big - (high[1] - low[1]) * scale) / 2 - low[1] * scale
        val near = FloatArray(big * big) { Float.MAX_VALUE }
        val shade = ByteArray(big * big)
        val px = FloatArray(3); val py = FloatArray(3); val pd = FloatArray(3)
        triangles.read { t ->
            for (k in 0..2) {
                val x = t[k * 3]; val y = t[k * 3 + 1]; val z = t[k * 3 + 2]
                px[k] = sx(x, y) * scale + offX
                py[k] = big - (sy(x, y, z) * scale + offY)
                pd[k] = depth(x, y, z)
            }
            val ux = t[3] - t[0]; val uy = t[4] - t[1]; val uz = t[5] - t[2]
            val vx = t[6] - t[0]; val vy = t[7] - t[1]; val vz = t[8] - t[2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            val length = sqrt(nx * nx + ny * ny + nz * nz)
            val area = (px[1] - px[0]) * (py[2] - py[0]) - (px[2] - px[0]) * (py[1] - py[0])
            if (length <= 0f || !length.isFinite() || area == 0f || !area.isFinite()) return@read
            // Turned towards the viewer, so files with flipped faces look right as well.
            val facing = if (nx * -0.433f + ny * 0.75f - nz * 0.5f > 0) -1 else 1
            val light = (nx * 0.25f - ny * 0.45f + nz * 0.857f) / length * facing
            val tone = (70 + 185 * (0.5f + 0.5f * light)).toInt().coerceIn(1, 255).toByte()
            val x0 = max(0, min(px[0], min(px[1], px[2])).toInt()); val x1 = min(big - 1, max(px[0], max(px[1], px[2])).toInt() + 1)
            val y0 = max(0, min(py[0], min(py[1], py[2])).toInt()); val y1 = min(big - 1, max(py[0], max(py[1], py[2])).toInt() + 1)
            for (y in y0..y1) for (x in x0..x1) {
                val cx = x + 0.5f; val cy = y + 0.5f
                val a = ((px[1] - cx) * (py[2] - cy) - (px[2] - cx) * (py[1] - cy)) / area
                val b = ((px[2] - cx) * (py[0] - cy) - (px[0] - cx) * (py[2] - cy)) / area
                val c = 1 - a - b
                if (a < -0.001f || b < -0.001f || c < -0.001f) continue
                val d = a * pd[0] + b * pd[1] + c * pd[2]
                val at = y * big + x
                if (d < near[at]) { near[at] = d; shade[at] = tone }
            }
        }
        if (shade.all { it == 0.toByte() }) return null
        return IntArray(size * size) { i ->
            val x = i % size * 2; val y = i / size * 2
            var r = 0; var g = 0; var b = 0
            for (at in intArrayOf(y * big + x, y * big + x + 1, (y + 1) * big + x, (y + 1) * big + x + 1)) {
                val tone = shade[at].toInt() and 0xFF
                r += if (tone == 0) BACKGROUND shr 16 and 0xFF else tone * 205 / 255
                g += if (tone == 0) BACKGROUND shr 8 and 0xFF else tone * 225 / 255
                b += if (tone == 0) BACKGROUND and 0xFF else tone * 235 / 255
            }
            (0xFF shl 24) or (r / 4 shl 16) or (g / 4 shl 8) or (b / 4)
        }
    }
}
