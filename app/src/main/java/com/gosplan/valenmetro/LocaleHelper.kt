package com.gosplan.valenmetro

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Applies the user-selected app language to any Context.
 *
 * The proper Android pattern for per-app language overrides:
 * every Activity overrides `attachBaseContext` and wraps its base
 * context via [wrap], so ALL string resources resolve in the chosen
 * language app-wide — independent of the system locale.
 *
 * Also keeps [Locale.getDefault] in sync so non-resource code
 * (e.g. SimpleDateFormat patterns) matches the selected language.
 */
object LocaleHelper {

    /**
     * Returns a context whose resources resolve in the language stored
     * in [SettingsManager]. Call from `Activity.attachBaseContext`.
     */
    fun wrap(context: Context): Context {
        val language = SettingsManager.getLanguage(context)
        val locale = Locale.forLanguageTag(language)
        Locale.setDefault(locale)

        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    /**
     * True when the given context's current locale differs from the
     * stored language preference — used by activities in onResume to
     * know they must [android.app.Activity.recreate] after a language
     * change made in another screen.
     */
    fun needsUpdate(context: Context): Boolean {
        val current = context.resources.configuration.locales.get(0).language
        return current != SettingsManager.getLanguage(context)
    }
}
