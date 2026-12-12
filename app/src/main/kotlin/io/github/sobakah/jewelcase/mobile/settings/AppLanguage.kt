package io.github.sobakah.jewelcase.mobile.settings

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList

/**
 * The languages of Settings → Language. [name] is in the language itself, so it's found in any
 * other. A new one: its `values-<language>/strings.xml`, an entry here, `res/xml/locales_config.xml`
 * and `localeFilters` in build.gradle.kts (TranslationsTest compares them).
 */
enum class AppLanguage(val tag: String?, val label: String?) {
    System(null, null),
    English("en-GB", "English"),
    German("de", "Deutsch");

    companion object {
        /** The choice a locale stands for ("de-AT" is German); none, or one without texts: the phone's language. */
        fun of(tag: String?): AppLanguage {
            val language = tag?.substringBefore('-')?.lowercase() ?: return System
            return entries.firstOrNull { it.tag?.substringBefore('-') == language } ?: System
        }
    }
}

/**
 * The app's own language. Android keeps it, not the app: it's the same choice as in the phone's
 * settings (Apps → Jewelcase → Language), and a change recreates the window by itself.
 */
class AppLanguages(context: Context) {
    private val locales = context.getSystemService(LocaleManager::class.java)

    fun current(): AppLanguage = AppLanguage.of(
        locales.applicationLocales.takeUnless {
            it.isEmpty
        }?.get(0)?.toLanguageTag()
    )

    fun choose(language: AppLanguage) {
        locales.applicationLocales =
            language.tag?.let(LocaleList::forLanguageTags) ?: LocaleList.getEmptyLocaleList()
    }
}
