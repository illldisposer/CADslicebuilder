package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonArray
import com.google.gson.JsonObject

internal fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
internal fun JsonObject.array(key: String): JsonArray? = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
private fun JsonObject.number(key: String): Double? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()?.takeIf { it.isFinite() }
internal fun JsonObject.int(key: String): Int? = number(key)?.toInt()
internal fun JsonObject.string(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString

/** Adds a partial status update to the last full one. */
internal fun mergeStatus(base: JsonObject, patch: JsonObject) {
    for ((key, value) in patch.entrySet()) {
        val old = base.obj(key)
        if (old != null && value.isJsonObject) mergeStatus(old, value.asJsonObject) else base.add(key, value)
    }
}

internal enum class Cc2Phase(val active: Boolean) {
    IDLE(false), BUSY(false), PREPARING(true), HEATING(true), HOMING(true), LEVELING(true), PRINTING(true),
    PAUSING(true), PAUSED(true), RESUMING(true), STOPPING(true), STOPPED(false), FINISHED(false), EMERGENCY(false),
}

internal data class Cc2Status(
    val phase: Cc2Phase,
    val fileName: String,
    val jobId: String,
    val progress: Int,
    val layer: Int,
    val totalLayers: Int,
    val remainingSeconds: Int,
    val nozzle: Int?,
    val nozzleTarget: Int,
    val bed: Int?,
    val bedTarget: Int,
    val chamber: Int?,
    val light: Boolean?,
    val errors: List<Int>,
    /** Whether the printer sees its own camera; null when it does not say. */
    val camera: Boolean? = null,
) {
    companion object {
        /** State codes as in Elegoo's elegoo-link SDK. */
        fun phase(status: Int, sub: Int): Cc2Phase = when (status) {
            0, 1 -> Cc2Phase.IDLE
            2 -> when (sub) {
                1045, 1096, 1405, 1906 -> Cc2Phase.HEATING
                2801, 2802 -> Cc2Phase.HOMING
                2901, 2902 -> Cc2Phase.LEVELING
                2501 -> Cc2Phase.PAUSING
                2502, 2505 -> Cc2Phase.PAUSED
                2401 -> Cc2Phase.RESUMING
                2503 -> Cc2Phase.STOPPING
                2504 -> Cc2Phase.STOPPED
                2077 -> Cc2Phase.FINISHED
                1081, 1082, 1086 -> Cc2Phase.PREPARING
                else -> Cc2Phase.PRINTING
            }
            14 -> Cc2Phase.EMERGENCY
            else -> Cc2Phase.BUSY
        }

        fun from(json: JsonObject): Cc2Status {
            val machine = json.obj("machine_status")
            val print = json.obj("print_status")
            val extruder = json.obj("extruder")
            val bed = json.obj("heater_bed")
            return Cc2Status(
                phase = phase(machine?.int("status") ?: -1, machine?.int("sub_status") ?: 0),
                fileName = print?.string("filename").orEmpty().substringAfterLast('/'),
                jobId = print?.string("uuid").orEmpty(),
                progress = (machine?.int("progress") ?: 0).coerceIn(0, 100),
                layer = print?.int("current_layer") ?: 0,
                totalLayers = print?.int("total_layer") ?: 0,
                remainingSeconds = print?.int("remaining_time_sec") ?: 0,
                nozzle = extruder?.int("temperature"),
                nozzleTarget = extruder?.int("target") ?: 0,
                bed = bed?.int("temperature"),
                bedTarget = bed?.int("target") ?: 0,
                chamber = json.obj("ztemperature_sensor")?.int("temperature"),
                light = json.obj("led")?.int("status")?.let { it != 0 },
                errors = machine?.array("exception_status")
                    ?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()?.toInt() }
                    ?.filter { it != 0 }.orEmpty(),
                camera = json.obj("external_device")?.string("camera")?.let { it == "true" || it == "1" },
            )
        }
    }
}

/** One filament tray of the Canvas unit. [tray] counts from 0, like T0, T1 … in the G-code. */
internal data class Cc2Tray(
    val canvas: Int, val tray: Int, val type: String, val name: String, val loaded: Boolean,
    val brand: String = "", val color: Int? = null,
) {
    companion object {
        /** "#RRGGBB" as the printer sends it; anything else counts as unknown. */
        internal fun color(text: String?): Int? = text?.trim()?.removePrefix("#")?.takeIf { it.length == 6 || it.length == 8 }
            ?.take(6)?.toLongOrNull(16)?.let { it.toInt() or 0xFF000000.toInt() }

        fun from(result: JsonObject): List<Cc2Tray> {
            val info = result.obj("canvas_info") ?: return emptyList()
            return info.array("canvas_list")?.filter { it.isJsonObject }?.map { it.asJsonObject }
                ?.filter { (it.int("connected") ?: 1) != 0 }
                ?.flatMap { canvas ->
                    canvas.array("tray_list")?.filter { it.isJsonObject }?.map { it.asJsonObject }?.map {
                        Cc2Tray(
                            canvas = canvas.int("canvas_id") ?: 0,
                            tray = it.int("tray_id") ?: 0,
                            type = it.string("filament_type").orEmpty(),
                            name = it.string("filament_name").orEmpty(),
                            loaded = it.int("status") == 1,
                            brand = it.string("brand").orEmpty(),
                            color = color(it.string("filament_color")),
                        )
                    }.orEmpty()
                }.orEmpty()
        }
    }
}

/** Limits for changing a target by hand, so a typo cannot ruin a running print. */
internal object Cc2TemperaturePolicy {
    const val MAX_NOZZLE = 300
    const val MAX_BED = 110
    const val MIN_NOZZLE_WHILE_PRINTING = 170

    fun allowed(nozzle: Boolean, printing: Boolean): IntRange = when {
        !nozzle -> 0..MAX_BED
        printing -> MIN_NOZZLE_WHILE_PRINTING..MAX_NOZZLE
        else -> 0..MAX_NOZZLE
    }
}

/** What the sliced file says about itself; needed to start it with the right tray and plate. */
internal data class Cc2FileInfo(val materials: List<String>, val texturedPlate: Boolean) {
    companion object {
        fun read(file: java.io.File): Cc2FileInfo = java.io.RandomAccessFile(file, "r").use { input ->
            fun part(from: Long): String {
                input.seek(from)
                val bytes = ByteArray(minOf(PART.toLong(), input.length() - from).toInt())
                input.readFully(bytes)
                return String(bytes, Charsets.ISO_8859_1)
            }
            val tail = part(maxOf(0L, input.length() - PART))
            from(tail).takeIf { it.materials.isNotEmpty() } ?: from(part(0) + "\n" + tail)
        }

        fun from(text: String): Cc2FileInfo {
            fun value(key: String) = Regex("(?m)^; ${Regex.escape(key)} = (.*)$").find(text)?.groupValues?.get(1)?.trim()
            val plate = value("curr_bed_type").orEmpty()
            return Cc2FileInfo(
                materials = value("filament_type")?.split(';')?.map { it.trim().trim('"') }.orEmpty(),
                texturedPlate = plate.isEmpty() || plate.contains("Textured", ignoreCase = true) ||
                    plate.contains("High Temp", ignoreCase = true),
            )
        }

        private const val PART = 256 * 1024
    }
}

/** Builds the start command and decides whether the trays fit the sliced file. */
internal object Cc2StartPlan {
    enum class Fit { OK, OTHER_MATERIAL, EMPTY, MISSING }

    data class Slot(val tool: Int, val material: String, val tray: Cc2Tray?, val fit: Fit)

    fun slots(tools: List<Int>, materials: List<String>, trays: List<Cc2Tray>): List<Slot> = tools.map { tool ->
        val material = materials.getOrNull(tool).orEmpty()
        val tray = trays.firstOrNull { it.tray == tool }
        val fit = when {
            tray == null -> Fit.MISSING
            !tray.loaded -> Fit.EMPTY
            material.isNotEmpty() && tray.type.isNotEmpty() && !sameMaterial(material, tray.type) -> Fit.OTHER_MATERIAL
            else -> Fit.OK
        }
        Slot(tool, material, tray, fit)
    }

    internal fun sameMaterial(a: String, b: String): Boolean {
        fun base(text: String) = text.trim().uppercase(java.util.Locale.ROOT).takeWhile { it.isLetterOrDigit() || it == '+' }
        return base(a) == base(b)
    }

    fun params(fileName: String, texturedPlate: Boolean, leveling: Boolean, slots: List<Slot>,
        storage: Cc2Storage = Cc2Storage.LOCAL): JsonObject {
        val map = JsonArray()
        slots.forEach { slot ->
            val tray = slot.tray ?: return@forEach
            map.add(JsonObject().apply {
                addProperty("t", slot.tool)
                addProperty("canvas_id", tray.canvas)
                addProperty("tray_id", tray.tray)
            })
        }
        return JsonObject().apply {
            addProperty("storage_media", storage.media)
            addProperty("filename", fileName)
            add("config", JsonObject().apply {
                addProperty("delay_video", false)
                addProperty("printer_check", leveling)
                addProperty("print_layout", if (texturedPlate) "A" else "B")
                addProperty("bedlevel_force", false)
                add("slot_map", map)
            })
        }
    }
}
