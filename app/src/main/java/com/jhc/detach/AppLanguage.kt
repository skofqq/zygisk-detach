// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/** Languages the app is translated into, by their own names; [SYSTEM] follows the phone. */
enum class AppLanguage(val tag: String?, val flag: String, val nativeName: String?) {
    SYSTEM(null, "\uD83C\uDF10", null),
    ENGLISH("en", "\uD83C\uDDEC\uD83C\uDDE7", "English"),
    RUSSIAN("ru", "\uD83C\uDDF7\uD83C\uDDFA", "Русский"),
    UKRAINIAN("uk", "\uD83C\uDDFA\uD83C\uDDE6", "Українська"),
    BELARUSIAN("be", "\uD83C\uDDE7\uD83C\uDDFE", "Беларуская"),
    KAZAKH("kk", "\uD83C\uDDF0\uD83C\uDDFF", "Қазақша"),
    GERMAN("de", "\uD83C\uDDE9\uD83C\uDDEA", "Deutsch"),
    SPANISH("es", "\uD83C\uDDEA\uD83C\uDDF8", "Español"),
    ITALIAN("it", "\uD83C\uDDEE\uD83C\uDDF9", "Italiano");

    companion object {
        private const val KEY = "language"

        private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

        /**
         * Android 13 keeps a language for each app itself (the same one as in the system settings),
         * so it is the source of truth there; older versions use the app's own preference.
         */
        fun current(context: Context): AppLanguage {
            val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.getSystemService(LocaleManager::class.java).applicationLocales
                    .takeIf { !it.isEmpty }?.get(0)?.language
            } else prefs(context).getString(KEY, null)
            return entries.firstOrNull { it.tag != null && it.tag == tag } ?: SYSTEM
        }

        fun set(activity: Activity, language: AppLanguage) {
            if (language == current(activity)) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // the activity handles the new locale itself (configChanges), so nothing is recreated
                activity.getSystemService(LocaleManager::class.java).applicationLocales =
                    language.tag?.let(LocaleList::forLanguageTags) ?: LocaleList.getEmptyLocaleList()
            } else {
                prefs(activity).edit().putString(KEY, language.tag).apply()
                activity.applyAppLanguage()
                // Compose reads its strings again on this, without a new activity and its blank frame
                activity.window.decorView.dispatchConfigurationChanged(activity.resources.configuration)
            }
        }
    }
}

/** This context in the language picked in settings; needed only before Android 13. */
internal fun Context.withAppLanguage(): Context {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return this
    val tag = AppLanguage.current(this).tag ?: return this
    val configuration = Configuration(resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(tag))
    return createConfigurationContext(configuration)
}

/**
 * Puts the picked language into the resources this activity already uses. Needed only before
 * Android 13, where the system knows nothing about it: after a change in settings and after every
 * configuration change, which brings the phone's language back.
 */
@Suppress("DEPRECATION")
internal fun Activity.applyAppLanguage() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
    val configuration = Configuration(resources.configuration)
    configuration.setLocales(
        AppLanguage.current(this).tag?.let(LocaleList::forLanguageTags) ?: Resources.getSystem().configuration.locales
    )
    resources.updateConfiguration(configuration, resources.displayMetrics)
}
