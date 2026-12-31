package ru.ytkab0bp.slicebeam.fragment

import android.text.TextUtils
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.components.bed_menu.FilamentSliceDefaultsDialog
import ru.ytkab0bp.slicebeam.components.bed_menu.FilamentSliceDefaultsRow
import ru.ytkab0bp.slicebeam.config.FilamentSliceDefaults
import ru.ytkab0bp.slicebeam.config.FilamentSlots
import ru.ytkab0bp.slicebeam.config.SliceValues
import ru.ytkab0bp.slicebeam.ui.settings.FilamentSlotHeader
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.slic3r.Slic3rUtils
import ru.ytkab0bp.slicebeam.config.SlotFilamentProfiles
import ru.ytkab0bp.slicebeam.config.TemporaryProjectSettings
import ru.ytkab0bp.slicebeam.config.ProfileSettingsRepository

/** Filament profile screen backed by Orca's native settings definitions and compatibility checks. */
class FilamentConfigFragment : ProfileListFragment() {
    private var compatItems: List<ProfileListItem>? = null
    private var lastPrinter: String? = null
    private var lastPrint: String? = null
    private var lastUid = 0
    private var currentConfig: ConfigObject? = null

    private val editsImported: Boolean get() = TemporaryProjectSettings.importsFilamentSettings
    private var showSliceValues by mutableStateOf(false)

    @Composable
    override fun SlotHeaderContent() {
        FilamentSlotHeader(onSelect = ::selectSlot, onRemoved = ::showSelectedSlot)
    }

    /** What "Schnell slicen" does with this filament belongs to its other properties. */
    @Composable
    override fun ProfileHeaderContent(modifier: Modifier) {
        if (editsImported) return
        val revision = FilamentSlots.revision
        val title = currentConfig?.title.orEmpty()
        val stored = remember(revision, title) { FilamentSliceDefaults.get(title) }
        FilamentSliceDefaultsRow(stored, modifier) { showSliceValues = true }
        if (showSliceValues) FilamentSliceDefaultsDialog(
            title = title,
            initial = stored ?: SliceValues.fromPrintProfile(),
            canRemove = stored != null,
            onDismiss = { showSliceValues = false },
            onSave = { FilamentSliceDefaults.set(title, it); showSliceValues = false },
        )
    }

    private fun selectSlot(index: Int) {
        if (!SlotFilamentProfiles.switchTo(index)) {
            getContext()?.let { Toast.makeText(it, R.string.ConfigSaveFailed, Toast.LENGTH_LONG).show() }
        }
        showSelectedSlot()
    }

    /** Shows the profile of the selected slot, also after the filament list changed it. */
    fun showSelectedSlot() {
        if (getView() == null) return
        onResetConfig()
        setProfileDropdownTitle(getCurrentConfig()?.title)
        onUpdateConfigItems()
    }

    override fun getProfileListType(): Int = ConfigObject.PROFILE_LIST_FILAMENT

    override fun useTabs(): Boolean = true

    override fun useAccordionCategories(): Boolean = true

    override fun onCreate() {
        super.onCreate()
        onResetConfig()
    }

    override fun getItems(filter: Boolean): List<ProfileListItem> {
        val profiles = SliceBeam.requireConfig().filamentConfigs
        if (!filter) return profiles.map { it as ProfileListItem }

        val printer = SliceBeam.requireConfig().presets!!.get("printer")
        val print = SliceBeam.requireConfig().presets!!.get("print")
        if (lastPrinter == printer && lastPrint == print && compatItems != null && lastUid == SliceBeam.CONFIG_UID) {
            return compatItems.orEmpty()
        }

        val printerConfig = SliceBeam.requireConfig().findPrinter(printer)
        val model = printerConfig?.get("printer_model")
        var nozzle = printerConfig?.get("printer_variant")
        if (printerConfig != null && nozzle == null) {
            nozzle = Slic3rUtils.firstNozzleDiameter(printerConfig.get("nozzle_diameter"))
        }
        val printerChecker = printerConfig?.let { Slic3rUtils.ConfigChecker(it.serialize()) }
        val printConfig = SliceBeam.requireConfig().findPrint(print)
        val printChecker = printConfig?.let { Slic3rUtils.ConfigChecker(it.serialize()) }
        val seenTitles = HashSet<String>()
        val compatible = ArrayList<ProfileListItem>(profiles.size)

        try {
            for (profile in profiles) {
                val printerCompatible = Slic3rUtils.isPrinterCompatible(
                    profile.title,
                    profile.get("compatible_printers").orEmpty(),
                    profile.get("compatible_printers_condition").orEmpty(),
                    printer,
                    model,
                    nozzle,
                    printerChecker,
                )
                val printCompatible = TextUtils.isEmpty(print) || Slic3rUtils.isCompatible(
                    profile.get("compatible_prints").orEmpty(),
                    profile.get("compatible_prints_condition").orEmpty(),
                    print,
                    printChecker,
                )
                if (seenTitles.add(profile.title.orEmpty())) {
                    // Collapse duplicate names introduced by per-printer profile imports.
                    compatible.add(profile)
                }
            }
        } finally {
            printChecker?.release()
            printerChecker?.release()
        }

        lastPrinter = printer
        lastPrint = print
        lastUid = SliceBeam.CONFIG_UID
        compatItems = compatible
        return compatible
    }

    override fun getConfigItems(): List<ProfileOptionElement> =
        OrcaFilamentSettingsBuilder.build(this)

    override fun cloneCurrentProfile(title: String?) {
        val current = currentConfig ?: return
        val copy = ConfigObject(
            title ?: SliceBeam.requireInstance().getString(R.string.SettingsProfileCopy, current.title),
        )
        copy.profileListType = ConfigObject.PROFILE_LIST_FILAMENT
        copy.values.putAll(current.values)
        val config = SliceBeam.requireConfig()
        val presets = config.presets ?: return
        val previousFilament = presets["filament"]
        val project = TemporaryProjectSettings.usesOwnFilamentProfiles
        config.filamentConfigs.add(copy)
        if (!project) presets.put("filament", copy.title)
        if (!saveConfigOrNotify()) {
            config.filamentConfigs.remove(copy)
            if (previousFilament == null) presets.remove("filament") else presets.put("filament", previousFilament)
            return
        }
        SlotFilamentProfiles.bindSelected(copy.title.orEmpty(), SlotFilamentProfiles.materialOf(copy))
        FilamentSliceDefaults.get(current.title)?.let { FilamentSliceDefaults.set(copy.title.orEmpty(), it) }

        currentConfig = ConfigObject(copy)
        setProfileDropdownTitle(getCurrentConfig()?.title)
        compatItems = null
    }

    override fun deleteCurrentProfile() {
        val current = currentConfig ?: return
        compatItems = null
        val profiles = SliceBeam.requireConfig().filamentConfigs
        if (profiles.size <= 1) {
            getContext()?.let { Toast.makeText(it, R.string.ProfileDeleteLastBlocked, Toast.LENGTH_LONG).show() }
            return
        }
        val config = SliceBeam.requireConfig()
        val stored = config.findFilament(current.title) ?: return
        val removedIndex = profiles.indexOf(stored)
        if (removedIndex < 0) return
        profiles.removeAt(removedIndex)
        val firstProfile = getItems(false).firstOrNull() ?: run {
            profiles.add(removedIndex, stored)
            return
        }
        if (!selectItem(firstProfile)) {
            profiles.add(removedIndex, stored)
            currentConfig = ConfigObject(stored)
            setProfileDropdownTitle(stored.title)
            compatItems = null
            return
        }
        SlotFilamentProfiles.remove(stored.title)
        setProfileDropdownTitle(getCurrentConfig()?.title)
    }

    override fun onApplyConfig(title: String): Boolean {
        val current = currentConfig ?: return false
        compatItems = null
        val config = SliceBeam.requireConfig()
        val stored = config.findFilament(current.title) ?: return false
        val previousStored = ConfigObject(stored)
        val presets = config.presets ?: return false
        val previousFilament = presets["filament"]
        stored.setTitle(title)
        stored.values.clear()
        stored.values.putAll(current.values)
        if (previousFilament == previousStored.title) presets.put("filament", title)
        if (!saveConfigOrNotify()) {
            stored.setTitle(previousStored.title)
            stored.values.clear()
            stored.values.putAll(previousStored.values)
            if (previousFilament == null) presets.remove("filament") else presets.put("filament", previousFilament)
            return false
        }
        current.setTitle(title)
        if (previousStored.title != title) SlotFilamentProfiles.rename(previousStored.title, title)
        SlotFilamentProfiles.bindSelected(title, SlotFilamentProfiles.materialOf(stored))
        setProfileDropdownTitle(title)
        return true
    }

    override fun onResetConfig() {
        val filament = SliceBeam.requireConfig().findFilament(SlotFilamentProfiles.currentTitle(SliceBeam.requireConfig()))
            ?: SliceBeam.requireConfig().filamentConfigs.firstOrNull()
            ?: ConfigObject.createCustomFilamentProfile()
        currentConfig = ConfigObject(filament)
    }

    override fun getCurrentConfig(): ConfigObject? = currentConfig

    override val title: Int = R.string.SlotFilamentConfigTooltip

    override fun selectItem(item: ProfileListItem): Boolean {
        // Unsaved values belong to the profile shown until now.
        if (!editsImported &&
            ProfileSettingsRepository.pendingCountFor(ConfigObject.PROFILE_LIST_FILAMENT) > 0 &&
            !SliceBeam.savePendingProfileSettings()) {
            getContext()?.let { Toast.makeText(it, R.string.ConfigSaveFailed, Toast.LENGTH_LONG).show() }
            return false
        }
        if (!SliceBeam.applyProfileSelection(filament = item.title)) {
            getContext()?.let { Toast.makeText(it, R.string.ConfigSaveFailed, Toast.LENGTH_LONG).show() }
            return false
        }
        // Printers with synchronized gates do not bind the profile to a slot on their own.
        if (!editsImported) SlotFilamentProfiles.bindSelected(item.title.orEmpty(),
            SlotFilamentProfiles.materialOf(item as? ConfigObject))
        currentConfig = ConfigObject(item as ConfigObject)
        compatItems = null
        return true
    }
}
