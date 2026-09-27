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
 * Noise-filter threshold: an active incident with NO incident types that
 * affects this many or more USABLE lines AND does not interrupt service is
 * treated as network-wide noise (e.g. a weather/meteorological alert broadcast
 * across all lines) and hidden. Below this count, or with types populated, the
 * incident is kept.
 */
private const val NOISE_LINE_THRESHOLD = 8

/**
 * Conservative weather/noise text patterns for rule N4.
 *
 * The fallback `/incidencias/parse` endpoint EXPLODES one logical alert into
 * many per-line incidents (each with a single affected line) and DESTROYS all
 * structured metadata — `ai_classification`, `incident_types`, `stopped` and
 * `delayed` are all absent/false/empty after mapping. Rules N1–N3 cannot catch
 * these because they rely on that metadata. N4 is the ONLY line of defense on
 * parse-sourced data, so it matches on the incident text instead.
 *
 * ## Why this list is deliberately narrow
 *
 * False positives here HIDE real incidents from users, which is strictly worse
 * than showing a harmless weather notice. The patterns therefore target the
 * exact "Alerta …" phrasing emitted by the Valencia meteorological alert feed
 * (observed in production captures) and nothing else. A real incident that
 * merely mentions "lluvia" survives because N4 only runs when
 * [Incidencia.incidentTypes] is empty — populated types (the normal case for a
 * genuine delay/disruption) short-circuit N4 entirely.
 *
 * Patterns are matched against the lowercased text, so they are written in
 * lowercase and need no [RegexOption.IGNORE_CASE]. Extend this list only with
 * patterns you have confirmed against a real capture.
 */
private val WEATHER_NOISE_PATTERNS: List<Regex> = listOf(
    // "alerta por calor" (es) / "alerta per calor" (valencià) — heat-wave alerts.
    Regex("alerta\\s+(por|per)\\s+calor"),
    // "alerta meteorológica" / "alerta meteorologica".
    Regex("alerta\\s+meteorol[oó]gica"),
    // "alerta de lluvia/fenómenos/viento/temperatura".
    Regex("alerta\\s+de\\s+(lluvia|fen[oó]menos|viento|temperatura)")
)

/**
 * The outcome of classifying an [Incidencia]: the UI display category plus the
 * specific rule that decided it.
 *
 * [decision] is a stable, grep-friendly string consumed by the incident audit
 * logger (e.g. `"HIDDEN_N4_TEXT"`, `"GLOBAL_BANNER"`). Keeping it separate from
 * [IncidenciaDisplay] lets the logger record WHICH rule fired, since
 * [IncidenciaDisplay.HIDDEN] alone is ambiguous (it can come from inactivity,
 * no intersection, or any of the four noise rules).
 *
 * @property display  Coarse UI category used to route the incident.
 * @property decision Fine-grained, stable decision code for auditing.
 */
data class ClassificationResult(
    val display: IncidenciaDisplay,
    val decision: String
)

/**
 * Classifies an [Incidencia] into a [IncidenciaDisplay] category for the UI.
 *
 * ## Design revision (Phase 0 verification)
 *
 * The original design referenced `aiClassification.isIncident` for the global
 * banner decision. Initial Phase 0 sampling found `ai_classification` was null.
 * A later capture of weather/meteorological alerts showed the API DOES emit
 * `is_incident = false` for non-metro noise, so `aiClassification` is now used
 * — but ONLY in the noise filter (rule N), never as a positive display signal.
 * When it is `null` (the common case) the heuristics below take over.
 *
 * The display strategy relies on fields that are reliably populated:
 * - `stopped` — true when service is fully interrupted (circulación interrumpida)
 * - `active` — true when the incidencia is currently in effect
 * - `affectedLines` — the set of lines impacted (e.g. ["L1", "L4"])
 * - `incidentTypes` — human-readable categories (e.g. ["Retrasos", "Obras"])
 * - `aiClassification.isIncident` — API AI verdict, nullable (noise filter only)
 *
 * ## Classification rules (evaluated in order — first match wins)
 *
 * 0. **HIDDEN (precondition)** — resolved incidents are never displayed:
 *    - `active == false` → HIDDEN immediately
 *
 * N. **HIDDEN (noise filter)** — non-metro noise is suppressed before any
 *    positive display decision. An incident is hidden when ANY of these hold:
 *    - `aiClassification.isIncident == false` (the API's own AI says
 *      not-an-incident, e.g. a weather_alert). A `null` verdict falls through.
 *    - no usable affected lines — every entry is blank/null-origin (e.g. a
 *      meteorological alert that sends `[null]`, coerced to `[""]`).
 *    - network-wide noise heuristic: `incidentTypes` is empty AND usable lines
 *      `>= [NOISE_LINE_THRESHOLD]` AND `stopped == false` AND `delayed == false`.
 *      A real strike or service reduction sets `stopped` and/or `delayed`, so
 *      it survives this filter.
 *    - text-based weather noise (N4): `incidentTypes` is empty AND the incident
 *      text matches one of [WEATHER_NOISE_PATTERNS]. This is the ONLY rule that
 *      can catch noise from the `/incidencias/parse` fallback, which destroys
 *      all structured metadata. Populated `incidentTypes` short-circuits N4 so
 *      a real incident that merely mentions "lluvia" is never hidden.
 *
 * 1. **GLOBAL_BANNER** — the incident is severe enough to warn all users:
 *    - `stopped == true` (service interrupted), OR
 *    - `usableLines.size >= [GLOBAL_BANNER_LINE_THRESHOLD]` (widespread impact)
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
 * the "L" prefix before comparison so that "L1" matches "1". Blank/null-origin
 * entries are removed before normalization (see noise filter rule N).
 *
 * @param incidencia       The incidencia to classify.
 * @param activeStopLines  Line codes serving the currently selected stop
 *                         (e.g. setOf("1", "3", "9")). Both "L1" and "1" forms work.
 * @return The display category.
 */
fun classifyIncidencia(
    incidencia: Incidencia,
    activeStopLines: Set<String>
): IncidenciaDisplay = classifyDetailed(incidencia, activeStopLines).display

/**
 * Classifies an [Incidencia] and reports the specific rule that decided it.
 *
 * Identical logic to [classifyIncidencia] but returns a [ClassificationResult]
 * carrying a stable decision code (e.g. `"HIDDEN_N4_TEXT"`) for the incident
 * audit logger. This is the single source of truth for the rules —
 * [classifyIncidencia] is a thin wrapper over this function.
 *
 * @see classifyIncidencia for the rule-by-rule documentation.
 * @return The display category and the deciding rule code.
 */
fun classifyDetailed(
    incidencia: Incidencia,
    activeStopLines: Set<String>
): ClassificationResult {
    // 0. Precondition — resolved incidents are never shown.
    if (!incidencia.active) {
        return ClassificationResult(IncidenciaDisplay.HIDDEN, DECISION_HIDDEN_INACTIVE)
    }

    // ── Noise filter: suppress non-metro weather/meteorological alerts ──
    // See KDoc "Classification rules → N" for the rationale and evidence.

    // N1. The API's own AI classifier marks this as not-an-incident
    //     (e.g. weather_alert). A null verdict falls through to the heuristics.
    if (incidencia.aiClassification?.isIncident == false) {
        return ClassificationResult(IncidenciaDisplay.HIDDEN, DECISION_HIDDEN_N1_AI)
    }

    // Keep only usable line entries. The API sometimes sends `[null]`, which
    // kotlinx `coerceInputValues` turns into blank strings; they can never map
    // to a real line and are dropped here. `usableLines` is reused for the
    // GLOBAL_BANNER threshold and for normalization below.
    val usableLines = incidencia.affectedLines.filter { it.isNotBlank() }

    // N2. Nothing mappable to a real line (e.g. meteorological alert with [null]).
    if (usableLines.isEmpty()) {
        return ClassificationResult(IncidenciaDisplay.HIDDEN, DECISION_HIDDEN_N2_NOLINES)
    }

    // N3. Network-wide noise heuristic: many affected lines, no type, and
    //     neither a stoppage nor delays → broadcast noise (e.g. a heat-wave
    //     alert). A strike or partial service reduction sets stopped=true
    //     and/or delayed=true, so it survives this filter and is shown.
    if (
        incidencia.incidentTypes.isEmpty() &&
        usableLines.size >= NOISE_LINE_THRESHOLD &&
        !incidencia.stopped &&
        !incidencia.delayed
    ) {
        return ClassificationResult(IncidenciaDisplay.HIDDEN, DECISION_HIDDEN_N3_NETWORK)
    }

    // N4. Text-based weather noise (the parse-endpoint defense). The fallback
    //     `/incidencias/parse` endpoint explodes one alert into per-line
    //     incidents with NO metadata, so N1–N3 cannot catch them. We match the
    //     text against conservative weather patterns. ONLY runs when there are
    //     no incident types — populated types mean a real, classified incident
    //     that must never be hidden by a text guess.
    if (incidencia.incidentTypes.isEmpty()) {
        val lowerText = incidencia.text.lowercase()
        if (WEATHER_NOISE_PATTERNS.any { it.containsMatchIn(lowerText) }) {
            return ClassificationResult(IncidenciaDisplay.HIDDEN, DECISION_HIDDEN_N4_TEXT)
        }
    }

    // ── Normal display classification ────────────────────────────────────
    val normalizedAffected = usableLines.map(::normalizeLine).toSet()
    val normalizedStopLines = activeStopLines.map(::normalizeLine).toSet()
    val hasLineIntersection = normalizedAffected.any { it in normalizedStopLines }

    return when {
        incidencia.stopped || usableLines.size >= GLOBAL_BANNER_LINE_THRESHOLD ->
            ClassificationResult(IncidenciaDisplay.GLOBAL_BANNER, DECISION_GLOBAL_BANNER)
        hasLineIntersection ->
            ClassificationResult(IncidenciaDisplay.PER_STOP, DECISION_PER_STOP)
        else ->
            ClassificationResult(IncidenciaDisplay.HIDDEN, DECISION_HIDDEN_NOINTERSECTION)
    }
}

// ── Audit decision codes ───────────────────────────────────────────────────
// Stable, grep-friendly strings written to the incident audit log. Centralised
// here so the logger and the classifier can never drift apart.

/** Decision code: incident inactive (`active == false`). */
private const val DECISION_HIDDEN_INACTIVE = "HIDDEN_INACTIVE"

/** Decision code: API AI verdict says not-an-incident (N1). */
private const val DECISION_HIDDEN_N1_AI = "HIDDEN_N1_AI"

/** Decision code: no usable affected lines (N2). */
private const val DECISION_HIDDEN_N2_NOLINES = "HIDDEN_N2_NOLINES"

/** Decision code: network-wide noise heuristic (N3). */
private const val DECISION_HIDDEN_N3_NETWORK = "HIDDEN_N3_NETWORK"

/** Decision code: text-based weather noise (N4). */
private const val DECISION_HIDDEN_N4_TEXT = "HIDDEN_N4_TEXT"

/** Decision code: service interrupted or ≥3 lines → global banner. */
private const val DECISION_GLOBAL_BANNER = "GLOBAL_BANNER"

/** Decision code: active and intersects the selected stop's lines. */
private const val DECISION_PER_STOP = "PER_STOP"

/** Decision code: active but no line intersection with the selected stop. */
private const val DECISION_HIDDEN_NOINTERSECTION = "HIDDEN_NOINTERSECTION"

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
