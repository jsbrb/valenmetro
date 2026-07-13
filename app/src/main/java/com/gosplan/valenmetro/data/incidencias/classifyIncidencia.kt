package com.gosplan.valenmetro.data.incidencias

import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.IncidenciaDisplay

/**
 * Classification threshold: when an incident affects this many or more lines,
 * it is treated as a network-wide disruption and shown in the global banner
 * regardless of per-stop relevance.
 */
private const val GLOBAL_BANNER_LINE_THRESHOLD = 3

/**
 * Classifies an [Incidencia] into a [IncidenciaDisplay] category for the UI.
 *
 * ## Design revision (Phase 0 verification)
 *
 * The original design referenced `aiClassification.isIncident` for the global
 * banner decision. Live API verification proved that `ai_classification` is
 * ALWAYS null in production — this function MUST NOT reference it.
 *
 * The revised strategy relies only on fields that are reliably populated:
 * - `stopped` — true when service is fully interrupted (circulación interrumpida)
 * - `active` — true when the incidencia is currently in effect
 * - `affectedLines` — the set of lines impacted (e.g. ["L1", "L4"])
 *
 * ## Classification rules (evaluated in order — first match wins)
 *
 * 0. **HIDDEN (precondition)** — resolved incidents are never displayed:
 *    - `active == false` → HIDDEN immediately
 *
 * 1. **GLOBAL_BANNER** — the incident is severe enough to warn all users:
 *    - `stopped == true` (service interrupted), OR
 *    - `affectedLines.size >= 3` (widespread impact)
 *
 * 2. **PER_STOP** — the incident is relevant to the selected stop:
 *    - `active == true`, AND
 *    - at least one affected line intersects the stop's lines
 *
 * 3. **HIDDEN** — the incident is not relevant:
 *    - no line intersection with the selected stop
 *
 * ## Line normalization
 *
 * Incidencias use the "L" prefix ("L1") while stop line sets may use bare
 * numbers ("1") or the prefixed form. Both sides are normalized by stripping
 * the "L" prefix before comparison so that "L1" matches "1".
 *
 * @param incidencia       The incidencia to classify.
 * @param activeStopLines  Line codes serving the currently selected stop
 *                         (e.g. setOf("1", "3", "9")). Both "L1" and "1" forms work.
 * @return The display category.
 */
fun classifyIncidencia(
    incidencia: Incidencia,
    activeStopLines: Set<String>
): IncidenciaDisplay {
    val normalizedAffected = incidencia.affectedLines.map(::normalizeLine).toSet()
    val normalizedStopLines = activeStopLines.map(::normalizeLine).toSet()
    val hasLineIntersection = normalizedAffected.any { it in normalizedStopLines }

    return when {
        !incidencia.active ->
            IncidenciaDisplay.HIDDEN
        incidencia.stopped || incidencia.affectedLines.size >= GLOBAL_BANNER_LINE_THRESHOLD ->
            IncidenciaDisplay.GLOBAL_BANNER
        hasLineIntersection ->
            IncidenciaDisplay.PER_STOP
        else ->
            IncidenciaDisplay.HIDDEN
    }
}

/**
 * Normalizes a line code by stripping the "L" prefix and trimming whitespace.
 *
 * Handles both formats produced by MetroAPI:
 * - Incidencias: "L1", "L4", "L9"
 * - Previsions: "1", "4", "9"
 *
 * Examples:
 * - "L1" → "1"
 * - "l1" → "1" (case-insensitive)
 * - "1"  → "1"
 * - " L3 " → "3"
 */
fun normalizeLine(raw: String): String =
    raw.trim().removePrefix("L").removePrefix("l").trim()
