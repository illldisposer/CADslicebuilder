package ru.ytkab0bp.slicebeam.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import java.io.File
import java.util.Locale

internal object GCodeTopView {
    /** Draws a top-down view of all extrusion moves of a G-code file (for files without a picture). */
    fun render(gcode: File, size: Int): Bitmap? {
        val segments = ArrayList<FloatArray>()
        var buf = FloatArray(4096)
        var n = 0
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var x = 0f; var y = 0f; var e = 0f
        var relativeE = false
        var absolute = true
        var inLayers = false
        var skipType = false
        var wall = false
        val wallSegs = ArrayList<FloatArray>()
        var wbuf = FloatArray(4096)
        var wn = 0
        try {
            gcode.bufferedReader(Charsets.US_ASCII).useLines { lines ->
                for (raw in lines) {
                    if (raw.startsWith(";")) {
                        when {
                            raw.startsWith(";LAYER_CHANGE") -> inLayers = true
                            raw.startsWith(";TYPE:") -> {
                                val t = raw.substring(6).lowercase(Locale.ROOT)
                                skipType = t.contains("prime tower") || t.contains("wipe") || t.contains("purge")
                                wall = t.contains("outer wall") || t.contains("perimeter") && !t.contains("inner")
                            }
                        }
                        continue
                    }
                    val line = raw.substringBefore(';').trim()
                    if (line.isEmpty()) continue
                    when {
                        line.startsWith("M83") -> { relativeE = true; continue }
                        line.startsWith("M82") -> { relativeE = false; continue }
                        line.startsWith("G90") -> { absolute = true; continue }
                        line.startsWith("G91") -> { absolute = false; continue }
                        line.startsWith("G92") -> {
                            line.split(' ').forEach { if (it.startsWith("E")) e = it.substring(1).toFloatOrNull() ?: e }
                            continue
                        }
                    }
                    if (!(line.startsWith("G1 ") || line.startsWith("G0 ") || line.startsWith("G1\t"))) continue
                    var nx = x; var ny = y; var ne: Float? = null
                    for (word in line.split(' ')) {
                        if (word.length < 2) continue
                        val v = word.substring(1).toFloatOrNull() ?: continue
                        when (word[0]) {
                            'X' -> nx = if (absolute) v else x + v
                            'Y' -> ny = if (absolute) v else y + v
                            'E' -> ne = v
                        }
                    }
                    val extruding = ne != null && (if (relativeE) ne > 0f else ne > e)
                    if (ne != null && !relativeE) e = ne
                    if (extruding && inLayers && !skipType && (nx != x || ny != y)) {
                        if (wall) {
                            if (wn + 4 > wbuf.size) { wallSegs.add(wbuf.copyOf(wn)); wbuf = FloatArray(4096); wn = 0 }
                            wbuf[wn++] = x; wbuf[wn++] = y; wbuf[wn++] = nx; wbuf[wn++] = ny
                        } else {
                            if (n + 4 > buf.size) { segments.add(buf.copyOf(n)); buf = FloatArray(4096); n = 0 }
                            buf[n++] = x; buf[n++] = y; buf[n++] = nx; buf[n++] = ny
                        }
                        minX = minOf(minX, x, nx); maxX = maxOf(maxX, x, nx)
                        minY = minOf(minY, y, ny); maxY = maxOf(maxY, y, ny)
                    }
                    x = nx; y = ny
                }
            }
        } catch (error: Exception) {
            Log.w("GCodeTopView", "Could not read G-code for the preview", error)
            return null
        }
        if (n > 0) segments.add(buf.copyOf(n))
        if (wn > 0) wallSegs.add(wbuf.copyOf(wn))
        if ((segments.isEmpty() && wallSegs.isEmpty()) || maxX <= minX || maxY <= minY) return null
        val bitmap = try {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        } catch (error: OutOfMemoryError) {
            return null
        }
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(35, 39, 45))
        val margin = size * 0.06f
        val scale = (size - 2 * margin) / maxOf(maxX - minX, maxY - minY)
        val offX = (size - (maxX - minX) * scale) / 2f
        val offY = (size - (maxY - minY) * scale) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 200, 150)
            strokeWidth = maxOf(1f, 0.45f * scale)
            strokeCap = Paint.Cap.ROUND
        }
        fun draw(list: List<FloatArray>) {
            for (arr in list) {
                for (i in arr.indices step 2) {
                    arr[i] = offX + (arr[i] - minX) * scale
                    arr[i + 1] = size - (offY + (arr[i + 1] - minY) * scale)
                }
                canvas.drawLines(arr, paint)
            }
        }
        paint.color = Color.rgb(0, 140, 105)
        draw(segments)
        paint.color = Color.rgb(90, 255, 190)
        draw(wallSegs)
        return bitmap
    }
}
