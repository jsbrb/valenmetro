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
}
