package com.teslakey.companion.data

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Persists the user's chosen UI language ("ka" or "en", defaulting to "ka")
 * and wraps Activity/Service contexts so Georgian works regardless of phone OS language.
 */
object LocaleHelper {
    private const val PREFS_NAME = "teslakey_locale_prefs"
    private const val KEY_LANGUAGE = "app_language"
    const val LANG_KA = "ka"
    const val LANG_EN = "en"

    fun getLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_LANGUAGE, LANG_KA)
        return if (saved == LANG_EN) LANG_EN else LANG_KA
    }

    fun setLanguage(context: Context, languageCode: String) {
        val normalized = if (languageCode == LANG_EN) LANG_EN else LANG_KA
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, normalized)
            .apply()
    }

    fun wrapContext(base: Context): Context {
        val lang = getLanguage(base)
        val locale = Locale.forLanguageTag(lang)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
