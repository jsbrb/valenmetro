package com.gosplan.valenmetro.model

import kotlinx.serialization.Serializable

/**
 * Domain model for a service disruption (incidencia).
 *
 * This model is a cleaned-up projection of the raw MetroAPI DTO, carrying only
 * the fields used by the classification and UI layers. It is pure Kotlin with
 * no serialization annotations — DTO-to-domain mapping happens in the
 * networking layer (Phase 2).
 *
 * ## Phase 0 discovery (CRITICAL)
 *
 * The original design assumed `ai_classification` would be populated and used
 * it as the primary classification signal. Live API verification proved that
 * `ai_classification` is ALWAYS null in production, `severity` is always 0,
 * and `affected_stops` is always null. See:
 * - [discovery/metroapi-incidencias-dto]
 * - [classifyIncidencia] for the revised classification strategy
 *
 * @property active           Whether this incidencia is currently in effect.
 * @property stopped          Whether service is fully interrupted on affected lines.
 * @property delayed          Whether there are delays (subset of active).
 * @property affectedLines    Line codes with "L" prefix (e.g. "L1", "L4"), as
 *                            returned by the API. Normalized for comparison
 *                            inside [classifyIncidencia].
 * @property incidentTypes    Human-readable incident categories from the API
 *                            (e.g. "Retrasos", "Circulación Interrumpida").
 * @property text             Full incident description (bilingual valencià/castellano).
 * @property sources          Data sources (e.g. "Twitter", "FGV").
 * @property startTimestamp   When the incident started (ISO string).
 * @property aiClassification Kept nullable for forward compatibility. NEVER used
 *                            in business logic — always null in production today.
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
 * Forward-compatible container for AI classification data.
 *
 * MetroAPI exposes this field but populates it with null in production.
 * The structure is retained so that if the API starts emitting real data,
 * the DTO deserialization will not break. Business logic MUST NOT depend on
 * any field here — see [classifyIncidencia] for the revised classification
 * that relies on `stopped` / `affectedLines` instead.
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
 * @see classifyIncidencia
 */
enum class IncidenciaDisplay {

    /** Service interrupted (`stopped == true`) or ≥3 lines affected — shown globally. */
    GLOBAL_BANNER,

    /** Active and intersects the selected stop's lines — shown in per-stop section. */
    PER_STOP,

    /** Inactive or no line intersection — not displayed. */
    HIDDEN
}
