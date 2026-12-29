package ru.ytkab0bp.slicebeam.utils

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/** The languages of the app. German is the default until the user picks another one. */
internal enum class AppLanguage(val code: String, val label: String) {
    GERMAN("de", "Deutsch"),
    ENGLISH("en", "English"),
    RUSSIAN("ru", "Русский"),
    TURKISH("tr", "Türkçe");

    val locale: Locale = Locale.forLanguageTag(code)
    /** Column in [Texts], -1 for the German source text. */
    val index: Int get() = ordinal - 1

    companion object {
        private const val PREFS = "app_language"
        private const val KEY = "code"

        @Volatile var current = GERMAN
            private set

        fun of(code: String?): AppLanguage = values().firstOrNull { it.code == code } ?: GERMAN

        /** Once per process start, before anything reads a text. */
        fun load(app: Context) {
            current = of(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
            apply(app)
        }

        /** Android recreates the open screens in the new language. */
        fun select(context: Context, language: AppLanguage) {
            if (language == current) return
            val app = context.applicationContext
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language.code).commit()
            current = language
            apply(app)
        }

        /** The workspace does not survive being rebuilt, so the whole app starts again. */
        fun selectAndRestart(activity: android.app.Activity, language: AppLanguage) {
            val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName) ?: return
            select(activity, language)
            activity.startActivity(android.content.Intent.makeRestartActivityTask(launch.component))
            Runtime.getRuntime().exit(0)
        }

        /** Texts read through the application context do not follow AppCompat, so its resources are set too. */
        @Suppress("DEPRECATION")
        fun applyToResources(app: Context) {
            Locale.setDefault(current.locale)
            val resources = app.resources
            if (resources.configuration.locale?.language == current.code) return
            val configuration = Configuration(resources.configuration)
            configuration.setLocale(current.locale)
            resources.updateConfiguration(configuration, resources.displayMetrics)
        }

        private fun apply(app: Context) {
            applyToResources(app)
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(current.code))
        }

        /** For unit tests. */
        internal fun use(language: AppLanguage) { current = language }
    }
}
