package ru.ytkab0bp.slicebeam.config

/**
 * CADslicebuilder: the prime-tower switch has to reach the slicer engine explicitly.
 *
 * The native multi-colour path switches a prime tower on whenever `enable_prime_tower` is missing
 * from the slice config, so a tower appeared even with the switch turned off. The temporary slice
 * config therefore always carries the switch. On the Elegoo Centauri Carbon 2 the printer purges
 * into its own chute during a filament change, so there the tower stays off unless the profile
 * switches it on.
 */
object PrimeTowerPolicy {
    const val KEY = "enable_prime_tower"
    private const val LEGACY_KEY = "wipe_tower"

    /** Effective switch: the stored value (current key first, then the legacy alias), else the printer default. */
    @JvmStatic
    fun enabled(current: String?, legacy: String?, printerModel: String?): Boolean {
        val raw = (current ?: legacy)?.trim()
        if (!raw.isNullOrEmpty()) return raw == "1" || raw.equals("true", ignoreCase = true)
        return !isCentauriCarbon2(printerModel)
    }

    /** Writes the effective switch into a slice config given as key lookup/store functions. */
    @JvmStatic
    fun apply(get: (String) -> String?, put: (String, String) -> Unit) {
        val on = enabled(get(KEY), get(LEGACY_KEY), get("printer_model"))
        put(KEY, if (on) "1" else "0")
    }

    private fun isCentauriCarbon2(model: String?): Boolean =
        model?.contains("Centauri Carbon 2", ignoreCase = true) == true
}
