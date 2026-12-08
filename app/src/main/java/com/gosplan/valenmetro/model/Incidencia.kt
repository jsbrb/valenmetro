package com.gosplan.valenmetro.model

import kotlinx.serialization.Serializable

/**
 * Domain model for a service disruption (incidencia).
 *
 * This model is a cleaned-up projection of the raw MetroAPI DTO, carrying only
 * the fields used by the classification and UI layers. DTO-to-domain mapping
 * happens in the networking layer. [Serializable] is present solely to support
 * the persisted incidencias cache
 * ([com.gosplan.valenmetro.data.incidencias.IncidenciasCache]); the model is
 * never encoded/decoded against the API itself.
 *
 * ## Phase 0 discovery (revised after live-API verification)
 *
 * The original design assumed `ai_classification` would be populated and used
 * it as the primary classification signal. A first live-API check concluded it
 * was always null; a later verification (#1562, #1563) showed `ai_classification`
 * is in fact populated for SOME `/v2/incidencias` weather alerts (notably
 * `is_incident`), while remaining null on the `/incidencias/parse` path and for
 * unclassified items (e.g. AMARILLO level sample 10955308). `is_incident` is now
 * read as the PRIMARY weather signal by the weather-noise predicate in
 * `data/incidencias/IncidenciasQuality.kt`. `severity` is
 * typically 0 and `affected_stops` null. See:
 * - docs/TECHNICAL_CONTEXT.md (incidencias entries) for the live-API verification trail
 * - [com.gosplan.valenmetro.data.incidencias.classifyIncidencia] for the line-based classification strategy
 *
 * @property active           Whether this incidencia is currently in effect.
 * @property stopped          Whether service is fully interrupted on affected lines.
 * @property delayed          Whether there are delays (subset of active).
 * @property affectedLines    Line codes with "L" prefix (e.g. "L1", "L4"), as
 *                            returned by the API. Normalized for comparison
 *                            inside [com.gosplan.valenmetro.data.incidencias.classifyIncidencia].
 * @property incidentTypes    Human-readable incident categories from the API
 *                            (e.g. "Retrasos", "Circulación Interrumpida").
 * @property text             Full incident description (bilingual valencià/castellano).
 * @property sources          Data sources (e.g. "Twitter", "FGV").
 * @property startTimestamp   When the incident started (ISO string).
 * @property aiClassification Kept nullable. `isIncident` is read by the
 *                            weather-noise predicate in
 *                            `data/incidencias/IncidenciasQuality.kt`
 *                            as the PRIMARY weather signal when populated (some
 *                            `/v2/incidencias` weather alerts); null on the
 *                            `/incidencias/parse` path and for unclassified items.
 * @property sourceEndpoint  Which MetroAPI endpoint produced this incident, set
 *                            by [com.gosplan.valenmetro.data.incidencias.IncidenciasRepository]
 *                            right after mapping: `"V2"` (primary
 *                            `/v2/incidencias`) or `"PARSE"` (fallback
 *                            `/incidencias/parse`). `null` for cached/unknown
 *                            data. Used ONLY by the audit logger to record
 *                            provenance — never read by classification logic.
 *                            Defaults to null so existing construction sites and
 *                            deserialized cache entries stay compatible.
 */
@Serializable
data class Incidencia(
    val active: Boolean,
    val stopped: Boolean,
    val delayed: Boolean,
    val affectedLines: List<String>,
    val incidentTypes: List<String>,
    val text: String,
    val sources: List<String>,
    val startTimestamp: String?,
    val aiClassification: AiClassification? = null,
    val sourceEndpoint: String? = null
)

/**
 * Container for AI classification data.
 *
 * MetroAPI populates `is_incident` for some `/v2/incidencias` weather alerts
 * (e.g. sample 10955288); [isIncident] is read by the weather-noise predicate in
 * `data/incidencias/IncidenciasQuality.kt` as the PRIMARY
 * weather signal. It remains null on the `/incidencias/parse` path and for
 * unclassified items (e.g. AMARILLO level sample 10955308). The remaining
 * fields are retained for forward compatibility in case the API emits them.
 */
@Serializable
data class AiClassification(
    val isIncident: Boolean? = null,
    val severity: Int? = null,
    val severityText: String? = null,
    val keywords: List<String>? = null
)

/**
 * How an [Incidencia] should be displayed in the UI.
 *
 * @see com.gosplan.valenmetro.data.incidencias.classifyIncidencia
 */
enum class IncidenciaDisplay {

    /** Service interrupted (`stopped == true`) or ≥3 lines affected — shown globally. */
    GLOBAL_BANNER,

    /** Active and intersects the selected stop's lines — shown in per-stop section. */
    PER_STOP,

    /** Inactive or no line intersection — not displayed. */
    HIDDEN
}
