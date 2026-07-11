package com.gosplan.valenmetro.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response wrapper for `GET /v2/incidencias`.
 *
 * ## Phase 0 discovery (CRITICAL)
 *
 * - `ai_classification` is ALWAYS null in production despite
 *   `ai_classification_enabled: true`. Kept nullable in the DTO for forward
 *   compatibility but MUST NOT be used in business logic.
 * - `affected_stops` is ALWAYS null — per-stop filtering uses line intersection
 *   only via [com.gosplan.valenmetro.data.incidencias.classifyIncidencia].
 * - `severity` is always 0 and `severity_text` always "Unknown" — severity-based
 *   classification is non-viable.
 *
 * @see <a href="engram:discovery/metroapi-incidencias-dto">Phase 0 verified shape</a>
 */
@Serializable
data class IncidenciasV2ResponseDto(
    @SerialName("data") val data: IncidenciasV2DataDto = IncidenciasV2DataDto(),
    @SerialName("success") val success: Boolean = false,
    @SerialName("timestamp") val timestamp: String? = null
)

/**
 * Top-level data container inside [IncidenciasV2ResponseDto].
 *
 * Only [byIncidents] is modeled here — `by_lines`, `summary`, and `sources`
 * exist in the API response but are not needed by the app's classification
 * logic. They are silently ignored thanks to `ignoreUnknownKeys = true`.
 */
@Serializable
data class IncidenciasV2DataDto(
    @SerialName("ai_classification_enabled") val aiClassificationEnabled: Boolean = false,
    @SerialName("by_incidents") val byIncidents: List<IncidenciaV2Dto> = emptyList(),
    @SerialName("cached_at") val cachedAt: String? = null
)

/**
 * Single incidencia from the `/v2/incidencias` endpoint.
 *
 * Fields used for domain mapping and classification:
 * - [active]: whether the incidencia is currently in effect.
 * - [stopped]: whether service is fully interrupted (circulación interrumpida).
 * - [delayed]: whether delays are reported.
 * - [affectedLines]: line codes with "L" prefix (e.g. ["L1", "L4"]).
 * - [incidentTypes]: human-readable categories (e.g. "Retrasos").
 * - [start]: the originating event with timestamp and text.
 *
 * Fields retained for forward compatibility but currently unpopulated:
 * - [aiClassification]: ALWAYS null — see Phase 0 note above.
 * - [affectedStops]: ALWAYS null — per-stop uses line intersection.
 */
@Serializable
data class IncidenciaV2Dto(
    @SerialName("active") val active: Boolean = false,
    @SerialName("affected_lines") val affectedLines: List<String> = emptyList(),
    @SerialName("affected_stops") val affectedStops: List<String>? = null,
    @SerialName("ai_classification") val aiClassification: AiClassificationDto? = null,
    @SerialName("delayed") val delayed: Boolean = false,
    @SerialName("id") val id: String? = null,
    @SerialName("incident_types") val incidentTypes: List<String> = emptyList(),
    @SerialName("severity") val severity: Int = 0,
    @SerialName("severity_text") val severityText: String? = null,
    @SerialName("sources") val sources: List<String> = emptyList(),
    @SerialName("start") val start: IncidenciaEventDto? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("stopped") val stopped: Boolean = false,
    @SerialName("updates") val updates: List<IncidenciaEventDto> = emptyList()
)

/**
 * An event (start or update) inside an incidencia.
 *
 * The [text] field carries the full incident description (bilingual
 * valencià/castellano in a single string). [createdAt] is an ISO timestamp.
 */
@Serializable
data class IncidenciaEventDto(
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("incidencia_types") val incidenciaTypes: List<String> = emptyList(),
    @SerialName("linea") val linea: String? = null,
    @SerialName("sources") val sources: List<String> = emptyList(),
    @SerialName("text") val text: String = ""
)

/**
 * AI classification container — ALWAYS null in production today.
 *
 * Retained so that if MetroAPI starts emitting real data, deserialization will
 * not break. Business logic MUST NOT depend on any field here.
 *
 * @see com.gosplan.valenmetro.model.AiClassification
 */
@Serializable
data class AiClassificationDto(
    @SerialName("is_incident") val isIncident: Boolean? = null,
    @SerialName("severity") val severity: Int? = null,
    @SerialName("severity_text") val severityText: String? = null,
    @SerialName("keywords") val keywords: List<String>? = null
)
