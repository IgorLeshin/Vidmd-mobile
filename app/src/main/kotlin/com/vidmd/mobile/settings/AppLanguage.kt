package com.vidmd.mobile.settings

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList

/**
 * App UI language, through Android's per-app language API ([LocaleManager], API 33+): the
 * system persists the choice itself and it's the same setting as Settings → Apps → Vidmd →
 * Language — so it's not stored in [AppSettings]. Changing it recreates the activity (a config
 * change: ViewModels, the back stack and unlocked PINs survive, see MainActivity.onStop).
 */
object AppLanguage {
    /**
     * Language tag → its name in that language (shown untranslated, as language pickers do).
     * Keep in step with res/xml/locales_config.xml and the values-<lang>/ resource folders.
     */
    val SUPPORTED: List<Pair<String, String>> = listOf(
        "en" to "English",
        "de" to "Deutsch",
        "fr" to "Français",
        "es" to "Español",
        "ru" to "Русский",
        "uk" to "Українська",
    )

    /** The chosen tag, or null = follow the system language. */
    fun current(context: Context): String? {
        val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
        if (locales.isEmpty) return null
        return matchSupported(locales[0].toLanguageTag())
    }

    /** [tag] null = back to the system language. */
    fun set(context: Context, tag: String?) {
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    }

    /** "ru-RU" → "ru"; an unsupported tag (set from elsewhere) → null. */
    fun matchSupported(tag: String): String? {
        val language = tag.substringBefore('-').lowercase()
        return SUPPORTED.firstOrNull { it.first == language }?.first
    }
}
