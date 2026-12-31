package ru.ytkab0bp.slicebeam.utils

import ru.ytkab0bp.slicebeam.backup.SettingsDiff
import java.io.File
import java.io.RandomAccessFile

/**
 * Compares what the engine wrote into the finished file with what it was given. Only plain numbers
 * are compared, because the engine may spell a choice differently.
 */
internal object SliceCheck {
    private val temperatures = listOf("nozzle_temperature_initial_layer", "nozzle_temperature")
    private val numbers = setOf("layer_height", "wall_loops", "sparse_infill_density", "enable_support",
        "brim_width", "top_shell_layers", "bottom_shell_layers", "outer_wall_speed", "bridge_speed")
    private const val TAIL = 256 * 1024

    fun differences(config: File, gcode: File, chosen: Set<String>, tools: IntArray): List<String> {
        val tail = RandomAccessFile(gcode, "r").use { file ->
            file.seek(maxOf(0L, file.length() - TAIL))
            ByteArray((file.length() - file.filePointer).toInt()).also(file::readFully).toString(Charsets.UTF_8)
        }
        return compare(config.readText(), tail, chosen, tools)
    }

    internal fun compare(config: String, gcode: String, chosen: Set<String>, tools: IntArray): List<String> {
        val wanted = values(config, "")
        val written = values(gcode, "; ")
        // The vase mode forces several values on its own.
        val keys = if (wanted["spiral_mode"] == "1") emptyList() else chosen.filter { it in numbers }
        val result = ArrayList<String>()
        for (key in keys) {
            val a = wanted[key] ?: continue
            val b = written[key] ?: continue
            val x = a.removeSuffix("%").toDoubleOrNull() ?: continue
            val y = b.removeSuffix("%").toDoubleOrNull() ?: continue
            if (kotlin.math.abs(x - y) > 0.0001) result += "$key: $a → $b"
        }
        for (key in temperatures) for (tool in tools) {
            val a = part(wanted[key], tool) ?: continue
            val b = part(written[key], tool) ?: continue
            if (!SettingsDiff.same(a, b)) result += tr("Düse T{0}: {1} °C → {2} °C", tool, a, b)
        }
        return result.distinct()
    }

    private fun part(text: String?, tool: Int): String? =
        text?.split(',')?.map(String::trim)?.let { it.getOrNull(tool) ?: it.last() }?.takeIf { it.toDoubleOrNull() != null }

    private fun values(text: String, prefix: String): Map<String, String> = text.lineSequence()
        .filter { it.startsWith(prefix) && " = " in it }
        .associate { it.removePrefix(prefix).substringBefore(" = ").trim() to it.substringAfter(" = ").trim() }
}
