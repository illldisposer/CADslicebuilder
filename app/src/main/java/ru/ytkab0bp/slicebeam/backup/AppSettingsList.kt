package ru.ytkab0bp.slicebeam.backup

import android.content.Context
import ru.ytkab0bp.slicebeam.utils.AppLanguage
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.tr

/** One app setting of the settings file. Only what is listed here is ever written, so no key can slip in. */
internal class AppSetting(
    val key: String,
    val label: String,
    val hint: String,
    val read: () -> String,
    val accepts: (String) -> Boolean,
    val write: (String) -> Unit,
)

internal object AppSettingsList {
    fun all(context: Context): List<AppSetting> = listOf(
        AppSetting("sprache", tr("Sprache"), AppLanguage.values().joinToString(", ") { it.code },
            { AppLanguage.current.code }, { value -> AppLanguage.values().any { it.code == value } },
            { AppLanguage.select(context, AppLanguage.of(it)) }),
        choice("design", tr("Design"), listOf("system", "hell", "dunkel"), { Prefs.getThemeMode().ordinal }, Prefs::setThemeMode),
        AppSetting("akzentfarbe", tr("Akzentfarbe"), "#RRGGBB",
            { "#%06X".format(java.util.Locale.ROOT, Prefs.getAccentColor() and 0xFFFFFF) },
            { it.matches(Regex("#[0-9A-Fa-f]{6}")) },
            { Prefs.setAccentColor(it.drop(1).toLong(16).toInt() or 0xFF000000.toInt()) }),
        AppSetting("textgroesse", tr("Textgröße in Prozent"), "90–150",
            { Math.round(Prefs.getUiTextScale() * 100).toString() }, { (it.toIntOrNull() ?: 0) in 90..150 },
            { Prefs.setUiTextScale(it.toInt() / 100f) }),
        choice("kamera_steuerung", tr("Kamerasteuerung"), listOf("0", "1", "2"), { Prefs.getCameraControlMode() }, Prefs::setCameraControlMode),
        flag("kamera_orthografisch", tr("Kamera ohne Perspektive"), Prefs::isOrthoProjectionEnabled, Prefs::setOrthoProjectionEnabled),
        flag("leistungsmodus", tr("Leistungsmodus"), Prefs::isPerformanceModeEnabled, Prefs::setPerformanceModeEnabled),
        flag("groesse_in_mm", tr("Größe in mm statt Prozent"), Prefs::isScaleInputInMM, Prefs::setScaleInputInMM),
        flag("groesse_gleichmaessig", tr("Größe gleichmäßig ändern"), Prefs::isScaleLinked, Prefs::setScaleLinked),
        flag("menueleiste_offen", tr("Menüleiste ausgeklappt"), Prefs::isWorkspaceBarOpen, Prefs::setWorkspaceBarOpen),
        pref("cc2_notify", "druck_meldung", tr("Meldung, wenn der Druck fertig ist"), true),
        pref("cc2_timelapse", "zeitraffer", tr("Zeitraffer aufnehmen"), false),
    )

    private fun choice(key: String, label: String, values: List<String>, read: () -> Int, write: (Int) -> Unit) =
        AppSetting(key, label, values.joinToString(", "), { values.getOrElse(read()) { values.first() } },
            { it in values }, { write(values.indexOf(it)) })

    private fun flag(key: String, label: String, read: () -> Boolean, write: (Boolean) -> Unit) =
        choice(key, label, listOf("0", "1"), { if (read()) 1 else 0 }, { write(it == 1) })

    private fun pref(name: String, key: String, label: String, default: Boolean) =
        flag(key, label, { Prefs.getPrefs()?.getBoolean(name, default) ?: default },
            { Prefs.getPrefs()?.edit()?.putBoolean(name, it)?.commit() })
}
