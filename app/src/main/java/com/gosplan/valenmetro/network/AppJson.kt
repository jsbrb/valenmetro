package com.gosplan.valenmetro.network

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * Single source of truth for the app-wide JSON tolerance policy.
 *
 * The MetroAPI HTTP client ([HttpClientProvider]) and the incidencias cache
 * ([com.gosplan.valenmetro.data.incidencias.IncidenciasCache]) must parse and
 * serialize with identical settings; duplicating the config allowed them to
 * drift silently if the policy changed.
 *
 * [Json] is immutable and thread-safe, so one shared instance is
 * behaviorally identical to per-site copies.
 */
@OptIn(ExperimentalSerializationApi::class)
val appJson: Json = Json {
    // Extra fields from API additions are skipped.
    ignoreUnknownKeys = true
    // Tolerates non-spec JSON quirks.
    isLenient = true
    // Invalid enum values fall back to defaults.
    coerceInputValues = true
    // Null fields omitted when encoding (cleaner cache).
    explicitNulls = false
}
