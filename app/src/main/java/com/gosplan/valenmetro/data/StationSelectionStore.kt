package com.gosplan.valenmetro.data

import android.content.SharedPreferences
import com.gosplan.valenmetro.SettingsManager
import org.json.JSONArray

/**
 * Persistence of the user's station selections: recents (LRU) and favorites.
 *
 * Extracted VERBATIM from MainActivity so the logic becomes JVM-testable
 * (it previously lived as private activity functions with zero coverage).
 * Storage format and keys are the on-device contract for existing installs
 * and must not change:
 *
 * | key              | value                                      |
 * |------------------|--------------------------------------------|
 * | `recent_stops`   | JSONArray of stop ids, most recent first, max 5 |
 * | `favorite_stops` | JSONArray of stop ids (membership set)     |
 *
 * Corrupt payloads degrade to empty collections, like the original code.
 */
class StationSelectionStore(private val prefs: SharedPreferences) {

    companion object {
        private const val KEY_RECENT_STOPS = "recent_stops"
        private const val KEY_FAVORITE_STOPS = "favorite_stops"

        /** Maximum number of recent stops kept (original MainActivity limit). */
        private const val MAX_RECENTS = 5
    }

    /** Stop ids ordered most-recent first, as stored. */
    fun getRecentStops(): List<Int> {
        val recentsJson = prefs.getString(KEY_RECENT_STOPS, "[]") ?: "[]"
        return try {
            val jsonArray = JSONArray(recentsJson)
            (0 until jsonArray.length()).map { jsonArray.getInt(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Inserts [stopId] at the front, deduplicating, capped at [MAX_RECENTS]. */
    fun addRecentStop(stopId: Int) {
        val recents = getRecentStops().toMutableList()
        recents.remove(stopId) // Remove if already exists
        recents.add(0, stopId) // Add to front
        val limitedRecents = recents.take(MAX_RECENTS) // Keep only last 5

        val jsonArray = JSONArray()
        limitedRecents.forEach { jsonArray.put(it) }

        prefs.edit()
            .putString(KEY_RECENT_STOPS, jsonArray.toString())
            .apply()
    }

    /** Favorite stop ids (unordered membership). */
    fun getFavoriteStops(): Set<Int> {
        val favoritesJson = prefs.getString(KEY_FAVORITE_STOPS, "[]") ?: "[]"
        return try {
            val jsonArray = JSONArray(favoritesJson)
            (0 until jsonArray.length()).map { jsonArray.getInt(it) }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    /** Adds the stop when unfavorite, removes it when already favorite. */
    fun toggleFavoriteStop(stopId: Int) {
        val favorites = getFavoriteStops().toMutableSet()
        if (stopId in favorites) {
            favorites.remove(stopId)
        } else {
            favorites.add(stopId)
        }

        val jsonArray = JSONArray()
        favorites.forEach { jsonArray.put(it) }

        prefs.edit()
            .putString(KEY_FAVORITE_STOPS, jsonArray.toString())
            .apply()
    }

    /**
     * Persists the currently selected station (board header + restart
     * restore). Same keys/format the activity wrote before this logic was
     * extracted — frozen persistence contract.
     */
    fun saveSelectedStop(stopId: Int, stopName: String) {
        prefs.edit()
            .putInt(SettingsManager.PREF_STOP_ID, stopId)
            .putString(SettingsManager.PREF_STOP_NAME, stopName)
            .apply()
    }
}
