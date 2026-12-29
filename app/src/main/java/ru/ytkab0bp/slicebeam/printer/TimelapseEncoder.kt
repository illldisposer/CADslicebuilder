package ru.ytkab0bp.slicebeam.printer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException

/** JPEG pictures to an H.264 MP4, without any sound. */
internal object TimelapseEncoder {
    private const val MIME = "video/avc"
    private const val WAIT_US = 10_000L
    private const val LIMIT_MS = 180_000L

    /** Aims at about ten seconds; short prints play slower, long ones at most at 30 pictures a second. */
    internal fun framesPerSecond(count: Int): Int = (count / 10).coerceIn(6, 30)

    fun encode(pictures: List<File>, target: File) {
        val first = pictures.firstNotNullOfOrNull { BitmapFactory.decodeFile(it.path) } ?: throw IOException("no readable picture")
        // Encoders want multiples of 16; the few pixels are cut off at the edges.
        val width = first.width / 16 * 16
        val height = first.height / 16 * 16
        if (width < 64 || height < 64) throw IOException("picture too small")
        val fps = framesPerSecond(pictures.size)
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 6).coerceIn(1_500_000, 12_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MIME)
        var muxer: MediaMuxer? = null
        var started = false
        var finished = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val output = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = output
            val info = MediaCodec.BufferInfo()
            val pixels = IntArray(width * height)
            // The last picture stays for a second.
            val order = pictures + List(fps) { pictures.last() }
            val deadline = System.nanoTime() + LIMIT_MS * 1_000_000
            var next = 0
            var written = 0
            var track = -1
            while (true) {
                if (System.nanoTime() > deadline) throw IOException("encoder too slow")
                if (next <= order.size) {
                    val index = codec.dequeueInputBuffer(WAIT_US)
                    if (index >= 0) {
                        val time = written * 1_000_000L / fps
                        if (next == order.size) {
                            codec.queueInputBuffer(index, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            next++
                        } else {
                            // A broken picture repeats the one before it.
                            BitmapFactory.decodeFile(order[next].path)?.let { read(it, pixels, width, height) }
                            val image = codec.getInputImage(index) ?: throw IOException("no input image")
                            fill(image, pixels, width, height)
                            codec.queueInputBuffer(index, 0, width * height * 3 / 2, time, 0)
                            next++
                            written++
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, WAIT_US)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = output.addTrack(codec.outputFormat)
                    output.start()
                    started = true
                } else if (index >= 0) {
                    val data = codec.getOutputBuffer(index)
                    if (data != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        if (!started) throw IOException("no track")
                        data.position(info.offset)
                        data.limit(info.offset + info.size)
                        output.writeSampleData(track, data, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            output.stop()
            finished = true
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
            if (!finished) target.delete()
        }
    }

    private fun read(bitmap: Bitmap, pixels: IntArray, width: Int, height: Int) {
        if (bitmap.width >= width && bitmap.height >= height) {
            bitmap.getPixels(pixels, 0, width, (bitmap.width - width) / 2, (bitmap.height - height) / 2, width, height)
        }
        bitmap.recycle()
    }

    private fun fill(image: Image, pixels: IntArray, width: Int, height: Int) {
        val planes = image.planes
        fun put(plane: Int, column: Int, row: Int, value: Int) {
            val target = planes[plane]
            target.buffer.put(row * target.rowStride + column * target.pixelStride, value.toByte())
        }
        for (row in 0 until height) for (column in 0 until width) {
            val color = pixels[row * width + column]
            put(0, column, row, luma(color))
            if (row and 1 == 0 && column and 1 == 0) {
                put(1, column / 2, row / 2, blue(color))
                put(2, column / 2, row / 2, red(color))
            }
        }
    }

    // BT.601, limited range
    internal fun luma(c: Int) = ((66 * (c shr 16 and 255) + 129 * (c shr 8 and 255) + 25 * (c and 255) + 128) shr 8) + 16
    internal fun blue(c: Int) = ((-38 * (c shr 16 and 255) - 74 * (c shr 8 and 255) + 112 * (c and 255) + 128) shr 8) + 128
    internal fun red(c: Int) = ((112 * (c shr 16 and 255) - 94 * (c shr 8 and 255) - 18 * (c and 255) + 128) shr 8) + 128
}
