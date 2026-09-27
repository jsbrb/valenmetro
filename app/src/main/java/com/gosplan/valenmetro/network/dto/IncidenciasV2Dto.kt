package com.gosplan.valenmetro.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response wrapper for `GET /v2/incidencias`.
 *
 * ## Phase 0 discovery (revised after live-API verification)
 *
 * - `ai_classification` is NOT always null: `is_incident` is populated for some
 *   `/v2/incidencias` weather alerts (e.g. sample 10955288) and is read as the
 *   PRIMARY weather signal by
 *   [com.gosplan.valenmetro.data.incidencias.isWeatherAlert]. It remains null on
 *   the `/incidencias/parse` path and for unclassified items (e.g. AMARILLO
 *   level sample 10955308). The raw `service_suspended`/`service_delayed`
 *   sub-fields are NOT captured by [AiClassificationDto] (see discovery #1563).
 * - `affected_stops` is always null — per-stop filtering uses line intersection
 *   only via [com.gosplan.valenmetro.data.incidencias.classifyIncidencia].
 * - `severity` is typically 0 and `severity_text` "Unknown" — severity-based
 *   classification is non-viable.
 *
 * @see <a href="engram:discovery/metroapi-incidencias-dto">Phase 0 verified shape</a>
 * @see <a href="engram:discovery/incidencias-dto-mapper-service-fields">DTO mapper service-fields</a>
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
 * Fields whose population is partial or unused by classification:
 * - [aiClassification]: `is_incident` is populated for some V2 weather alerts
 *   and read by `isWeatherAlert`; null on the parse path and unclassified items.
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
 * AI classification container.
 *
 * MetroAPI populates `is_incident` for some `/v2/incidencias` weather alerts
 * (e.g. sample 10955288); [isIncident] is read as the PRIMARY weather signal by
 * [com.gosplan.valenmetro.data.incidencias.isWeatherAlert]. It is null on the
 * `/incidencias/parse` path and for unclassified items (e.g. AMARILLO level
 * sample 10955308). The raw `service_suspended`/`service_delayed` sub-fields are
 * intentionally NOT modeled here (discovery #1563). The remaining fields are
 * retained for forward compatibility.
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
