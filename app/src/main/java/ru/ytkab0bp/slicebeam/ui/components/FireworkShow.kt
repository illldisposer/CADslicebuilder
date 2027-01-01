package ru.ytkab0bp.slicebeam.ui.components

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** A glowing dot; positions and radius are shares of the picture width, y points down from the top. */
internal class Spark(val x: Float, val y: Float, val radius: Float, val color: Int, val alpha: Float)

/** The firework for the 500th version as plain numbers, the same on every phone and free of Android. */
internal object FireworkShow {
    const val SECONDS = 10f
    private const val RISE = 0.9f
    private const val GLOW = 2.1f
    private val colors = intArrayOf(0xFF5252, 0xFFD740, 0x69F0AE, 0x40C4FF, 0xE040FB, 0xFF9E40, 0xFFFFFF)

    private class Burst(val start: Float, val x: Float, val top: Float, val color: Int, val second: Int,
                        val size: Float, val angles: FloatArray, val speeds: FloatArray)

    private val bursts: List<Burst> = Random(500).let { random ->
        List(15) { index ->
            val count = 84
            Burst(
                start = index * 0.5f,
                x = 0.16f + 0.68f * ((index * 0.382f + 0.35f) % 1f),
                top = 0.14f + 0.3f * random.nextFloat(),
                color = colors[index % colors.size],
                second = colors[(index + 3) % colors.size],
                size = 0.24f + 0.12f * random.nextFloat(),
                angles = FloatArray(count) { (2 * PI * (it + random.nextFloat() * 0.6f) / count).toFloat() },
                // The square root spreads the sparks evenly over the disc.
                speeds = FloatArray(count) { 0.25f + 0.75f * sqrt(random.nextFloat()) },
            )
        }
    }

    /** All dots at [seconds]; [aspect] is height divided by width. */
    fun sparks(seconds: Float, aspect: Float): List<Spark> {
        val result = ArrayList<Spark>()
        for (burst in bursts) {
            val age = seconds - burst.start
            if (age <= 0f || age >= RISE + GLOW) continue
            val top = burst.top * aspect
            if (age < RISE) {
                for (trail in 0 until 7) {
                    val t = (age - trail * 0.025f) / RISE
                    if (t <= 0f) continue
                    val eased = 1f - (1f - t) * (1f - t)
                    result += Spark(burst.x, aspect + (top - aspect) * eased, 0.005f * (1f - trail * 0.1f), 0xFFE0A0, (1f - trail / 7f) * 0.9f)
                }
                continue
            }
            val glow = age - RISE
            for (i in burst.angles.indices) for (trail in 0 until 9) {
                val t = glow - trail * 0.03f
                if (t < 0f) continue
                val way = burst.size * burst.speeds[i] * (1f - exp(-2.6f * t))
                val fade = (1f - glow / GLOW) * (1f - trail / 9f)
                result += Spark(
                    burst.x + cos(burst.angles[i]) * way,
                    top + sin(burst.angles[i]) * way + 0.05f * t * t,
                    0.0038f * (1f - trail * 0.08f),
                    if (i % 3 == 0) burst.second else burst.color,
                    fade,
                )
            }
        }
        return result
    }
}
