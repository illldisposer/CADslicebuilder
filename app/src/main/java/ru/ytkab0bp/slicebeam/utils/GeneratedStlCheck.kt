package ru.ytkab0bp.slicebeam.utils

import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** Checks a generated binary STL. Reads in large blocks; one system call per number froze the app for seconds. */
internal object GeneratedStlCheck {
    private const val HEADER = 84
    private const val RECORD = 50
    private const val BLOCK_RECORDS = 1300

    @Throws(IOException::class)
    fun validate(file: File) {
        val length = file.length()
        if (length < HEADER) throw IOException(tr("Die STL-Datei enthält keine gültigen Dreiecke."))
        DataInputStream(FileInputStream(file)).use { input ->
            val header = ByteArray(HEADER)
            input.readFully(header)
            val facets = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(80).toLong() and 0xffffffffL
            if (facets < 4 || HEADER + facets * RECORD != length) {
                throw IOException(tr("Die STL-Datei ist beschädigt oder enthält kein vollständiges Modell."))
            }
            val low = FloatArray(3) { Float.POSITIVE_INFINITY }
            val high = FloatArray(3) { Float.NEGATIVE_INFINITY }
            val block = ByteArray(BLOCK_RECORDS * RECORD)
            val values = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN)
            var remaining = facets
            while (remaining > 0) {
                val records = min(remaining, BLOCK_RECORDS.toLong()).toInt()
                input.readFully(block, 0, records * RECORD)
                for (record in 0 until records) {
                    // Skip the normal (12 bytes); nine coordinates follow.
                    val start = record * RECORD + 12
                    for (i in 0 until 9) {
                        val value = values.getFloat(start + i * 4)
                        if (!value.isFinite()) {
                            throw IOException(tr("Die STL-Geometrie enthält ungültige Koordinaten."))
                        }
                        val axis = i % 3
                        low[axis] = min(low[axis], value)
                        high[axis] = max(high[axis], value)
                    }
                }
                remaining -= records
            }
            if ((0..2).any { high[it] - low[it] < 0.1f }) {
                throw IOException(tr("Das Modell hat keine sinnvollen Abmessungen."))
            }
        }
    }
}
