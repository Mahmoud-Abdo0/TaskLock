package com.tasklock.app.system

import android.content.Context
import android.content.res.Configuration
import androidx.core.content.edit
import java.util.Locale

/** Arabic is the default. Digits are Latin in both languages so times and points read the same everywhere. */
enum class AppLanguage(val tag: String, val locale: Locale) {
    ARABIC("ar", Locale.forLanguageTag("ar-u-nu-latn")),
    ENGLISH("en", Locale.ENGLISH),
}

/**
 * The chosen language. It is kept in SharedPreferences and not in DataStore because Android asks
 * for it in attachBaseContext, before any asynchronous read could finish.
 */
object AppLocale {
    private const val FILE = "language"
    private const val KEY = "tag"

    fun current(context: Context): AppLanguage {
        val tag = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
        return AppLanguage.entries.firstOrNull { it.tag == tag } ?: AppLanguage.ARABIC
    }

    fun set(context: Context, language: AppLanguage) {
        // commit: the activity is recreated right after this call and must read the new value.
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit(commit = true) { putString(KEY, language.tag) }
        Locale.setDefault(language.locale)
    }

    /** Returns a context whose resources and layout direction follow the chosen language. */
    fun wrap(base: Context): Context {
        val language = current(base)
        Locale.setDefault(language.locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(language.locale)
        config.setLayoutDirection(language.locale)
        return base.createConfigurationContext(config)
    }
}
