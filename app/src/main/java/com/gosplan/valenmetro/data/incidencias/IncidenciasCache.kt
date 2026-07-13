package com.gosplan.valenmetro.data.incidencias

import android.content.SharedPreferences
import com.gosplan.valenmetro.model.Incidencia
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * SharedPreferences-backed cache for incidencias data.
 *
 * Stores the last successful incidencias response as serialized JSON alongside
 * a timestamp. The cache serves data within the TTL without network calls, and
 * serves stale data on network failure (best-effort fallback per the spec).
 *
 * ## Cache lifecycle
 *
 * | Situation                 | Behavior                                         |
 * |---------------------------|--------------------------------------------------|
 * | Cache age < TTL           | [getCached] returns data, no refresh needed      |
 * | Cache age > TTL, refresh ok | [save] replaces cache with fresh data          |
 * | Cache age > TTL, refresh fails | [getCached] returns stale data (best-effort) |
 * | No cache, refresh fails   | [getCached] returns null                         |
 *
 * @param prefs     The SharedPreferences instance for storage.
 * @param clock     Injectable clock returning epoch milliseconds. Defaults to
 *                  [System.currentTimeMillis] for production; tests inject a
 *                  controlled clock to verify TTL behavior deterministically.
 * @param ttlMillis Cache validity window in milliseconds. Default 120 seconds
 *                  per the spec requirement.
 */
class IncidenciasCache(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = TTL_120_SECONDS
) {

    companion object {
        /** SharedPreferences key for the serialized incidencias JSON. */
        private const val KEY_DATA = "incidencias_data"

        /** SharedPreferences key for the fetch timestamp (epoch millis). */
        private const val KEY_TIMESTAMP = "incidencias_timestamp"

        /** Default TTL: 120 seconds per spec. */
        private const val TTL_120_SECONDS = 120_000L
    }

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val serializer = ListSerializer(Incidencia.serializer())

    /**
     * Stores the incidencias list as serialized JSON and records the current
     * timestamp from [clock].
     *
     * Called only after a successful network fetch — the cache is replaced
     * (never appended) so stale entries from a previous session are overwritten.
     */
    fun save(incidencias: List<Incidencia>) {
        prefs.edit()
            .putString(KEY_DATA, json.encodeToString(serializer, incidencias))
            .putLong(KEY_TIMESTAMP, clock())
            .apply()
    }

    /**
     * Returns true if the cache is older than [ttlMillis] or if no data has
     * ever been cached.
     *
     * The caller uses this to decide whether to attempt a network refresh.
     */
    fun isExpired(): Boolean {
        val timestamp = prefs.getLong(KEY_TIMESTAMP, 0L)
        if (timestamp == 0L) return true
        return (clock() - timestamp) > ttlMillis
    }

    /**
     * Returns the cached incidencias, or null if no data exists or the cached
     * JSON is corrupted.
     *
     * Does NOT check [isExpired] — the caller decides whether to use stale
     * data as a best-effort fallback. This separation allows the repository
     * to serve stale data when both network endpoints fail.
     */
    fun getCached(): List<Incidencia>? {
        val data = prefs.getString(KEY_DATA, null) ?: return null
        return try {
            json.decodeFromString(serializer, data)
        } catch (e: Exception) {
            null
        }
    }
}
