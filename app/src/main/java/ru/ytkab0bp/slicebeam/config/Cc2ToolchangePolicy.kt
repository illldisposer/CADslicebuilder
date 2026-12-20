package ru.ytkab0bp.slicebeam.config

/**
 * CADslicebuilder: filament changes on the Elegoo Centauri Carbon 2 exactly like Elegoo's own profile.
 *
 * The CC2 cuts and unloads the filament itself (`M6211` in the change G-code, CANVAS pulls it back).
 * Without these values the engine falls back to Prusa-MMU defaults: before every change the
 * extruder "rams" and pulls the hot filament ~94 mm up through the gears and pumps it 4x back
 * and forth. On the CC2 that drags the soft tip into the extruder gears and jams the toolhead.
 *
 * Official Elegoo CC2 values: ramming off, unload/park position 90 mm, 2 mm retraction before
 * the change, purge into the chute (not into the prime tower). Ramming has no setting in the app
 * and is always forced off; the two values the user can edit are only replaced while they still
 * hold the engine default.
 */
object Cc2ToolchangePolicy {
    private const val ENGINE_DEFAULT_TOOLCHANGE_RETRACT = "10"
    private const val ENGINE_DEFAULT_PURGE_IN_TOWER = "1"

    @JvmStatic
    fun isCentauriCarbon2(model: String?): Boolean =
        model?.contains("Centauri Carbon 2", ignoreCase = true) == true

    @JvmStatic
    fun apply(get: (String) -> String?, put: (String, String) -> Unit) {
        if (!isCentauriCarbon2(get("printer_model"))) return
        put("enable_filament_ramming", "0")
        put("cooling_tube_retraction", "90")
        put("parking_pos_retraction", "90")
        get("retract_length_toolchange")?.let { raw ->
            val values = raw.split(',').map { it.trim() }
            if (values.isNotEmpty() && values.all { it == ENGINE_DEFAULT_TOOLCHANGE_RETRACT || it.isEmpty() }) {
                put("retract_length_toolchange", values.joinToString(",") { "2" })
            }
        } ?: put("retract_length_toolchange", "2")
        val purge = get("purge_in_prime_tower")?.trim()
        if (purge == null || purge == ENGINE_DEFAULT_PURGE_IN_TOWER) put("purge_in_prime_tower", "0")
    }
}
