package com.gosplan.valenmetro

import android.content.Context

/**
 * Manages user preferences for app behavior.
 *
 * Follows the same pattern as [ThemeManager]: simple SharedPreferences wrapper
 * with typed getters/setters.
 */
object SettingsManager {

    private const val PREFS_NAME = "metro_torrent_prefs"
    private const val KEY_SHOW_ARRIVAL_TIME = "show_arrival_time"
    private const val KEY_LANGUAGE = "app_language"

    // Language codes
    const val LANG_SPANISH = "es"
    const val LANG_VALENCIAN = "ca"

    /**
     * Whether to show the arrival time (HH:mm) in train rows.
     * Default: false (hidden).
     */
    fun showArrivalTime(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SHOW_ARRIVAL_TIME, false)
    }

    fun setShowArrivalTime(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_ARRIVAL_TIME, value)
            .apply()
    }

    /**
     * Returns the selected language code.
     * Default: Spanish ("es").
     */
    fun getLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LANGUAGE, LANG_SPANISH) ?: LANG_SPANISH
    }

    fun setLanguage(context: Context, languageCode: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, languageCode)
            .apply()
    }
}
