package ru.ytkab0bp.slicebeam.printer

import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.config.SlotFilamentProfiles
import ru.ytkab0bp.slicebeam.config.TemporaryProjectSettings
import ru.ytkab0bp.slicebeam.utils.ElegooCc2Uploader
import ru.ytkab0bp.slicebeam.utils.FilamentSlot
import ru.ytkab0bp.slicebeam.utils.MmuFilamentSync
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import ru.ytkab0bp.slicebeam.utils.tr

/** Reads the filaments loaded in the printer, each printer in its own language. */
internal object FilamentPrinterSync {
    fun start(callback: MmuFilamentSync.Callback) {
        val config = SliceBeam.CONFIG
        val printer = config?.findPrinter(config.presets?.get("printer"))
        if (printer == null) {
            callback.onResult(0, SliceBeam.requireInstance().getString(R.string.PrinterWebHostMissing))
        } else if (ElegooCc2Uploader.isCentauriCarbon2(printer["printer_model"])) {
            Cc2Monitor.readTrays { trays, error -> callback.onResult(if (error == null) take(trays) else 0, error ?: problem(trays)) }
        } else {
            MmuFilamentSync.synchronizeAll(printer) { updated, error ->
                ViewUtils.postOnMainThread { callback.onResult(updated, error) }
            }
        }
    }

    private fun problem(trays: List<Cc2Tray>): String? =
        if (trays.none { it.loaded }) tr("Der Drucker meldet kein eingelegtes Filament.") else null

    private fun take(trays: List<Cc2Tray>): Int {
        val config = SliceBeam.CONFIG ?: return 0
        val loaded = trays.filter { it.loaded }
        if (loaded.isEmpty()) return 0
        SliceBeam.savePendingProfileSettings()
        // Tool T0 prints from tray 0 and so on, so an empty tray in between keeps its place.
        val count = (loaded.maxOf { it.tray } + 1).coerceAtMost(Prefs.MAX_FILAMENT_COLORS)
        val previous = Prefs.getStoredFilamentSlots()
        val slots = ArrayList<FilamentSlot>()
        val titles = ArrayList<String?>()
        for (index in 0 until count) {
            val tray = loaded.firstOrNull { it.tray == index }
            val title = tray?.let { profileFor(ru.ytkab0bp.slicebeam.config.PrinterProfiles.filaments(config), it, SlotFilamentProfiles.storedProfileTitle(config, index)) }
            slots += FilamentSlot(tray?.color ?: previous.getOrNull(index)?.color ?: EMPTY_COLOR,
                tray?.let { SlotFilamentProfiles.materialOf(config.findFilament(title)) ?: it.type.ifBlank { "PLA" } })
            titles += title
        }
        SlotFilamentProfiles.replaceStored(config, slots, titles)
        SliceBeam.saveConfig()
        if (TemporaryProjectSettings.usesOwnFilamentProfiles) {
            Prefs.setFilamentSlots(slots)
            titles.forEachIndexed { index, title -> title?.let { SlotFilamentProfiles.bind(config, index, it) } }
        }
        return loaded.size
    }

    /** The exact product first, then the profile used so far, then any profile of that material. */
    internal fun profileFor(profiles: List<ConfigObject>, tray: Cc2Tray, previousTitle: String?): String? {
        fun fits(profile: ConfigObject) =
            Cc2StartPlan.sameMaterial(SlotFilamentProfiles.materialOf(profile).orEmpty(), tray.type)
        val brand = tray.brand.trim()
        val name = tray.name.trim()
        val exact = listOf("$brand $name", name).filter { it.isNotBlank() }.firstNotNullOfOrNull { wanted ->
            profiles.firstOrNull { it.title.equals(wanted.trim(), ignoreCase = true) && fits(it) }
        }
        // "PLA" as a name says nothing about the product, so the own choice for this tray wins over it.
        val generic = name.isBlank() || name.equals(tray.type, ignoreCase = true)
        val previous = profiles.firstOrNull { it.title == previousTitle && fits(it) }
        val material = profiles.firstOrNull { it.title.equals("$brand ${tray.type}", ignoreCase = true) && fits(it) }
            ?: profiles.firstOrNull { brand.isNotEmpty() && it.title.orEmpty().startsWith("$brand ", ignoreCase = true) && fits(it) }
            ?: profiles.firstOrNull(::fits)
        return ((if (generic) previous ?: exact else exact ?: previous) ?: material)?.title
    }

    private const val EMPTY_COLOR = 0xFF9E9E9E.toInt()
}
