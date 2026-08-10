package com.gosplan.valenmetro.data.incidencias

import com.gosplan.valenmetro.model.Incidencia

/**
 * Input-data quality functions for the incidencias pipeline.
 *
 * These run at the [IncidenciasRepository] boundary, BEFORE classification:
 * 1. [isContentNoise] drops content-less incidencias that carry nothing to show.
 * 2. [isWeatherNoise] drops non-service weather alerts that are not RED-level
 *    (service disruptions are rescued first; hybrid PRIMARY field + FALLBACK text).
 * 3. [deduplicateIncidencias] merges near-duplicates that share a composite
 *    signature (the same timestamp + affected lines, or — when the timestamp is
 *    absent — the same normalized text + affected lines).
 *
 * Both reuse [normalizeLine] (public, same package) so that "L1" and "1" refer
 * to the same line when building signatures.
 */

/**
 * Returns `true` when an [incidencia] carries no displayable content: blank
 * [Incidencia.text] AND no [Incidencia.incidentTypes].
 *
 * Such entries are dropped before classification — they would render as an empty
 * label and only clutter the UI.
 */
fun isContentNoise(incidencia: Incidencia): Boolean =
    incidencia.text.isBlank() && incidencia.incidentTypes.isEmpty()

/**
 * Removes near-duplicate incidencias by composite signature, keeping the FIRST
 * occurrence of each signature (order-preserving).
 *
 * Two incidencias are considered duplicates when their affected lines (sorted,
 * normalized) AND either their start timestamp or — if absent — their normalized
 * text all match. This collapses the V2/parse double-fetch of the same real-world
 * incident while leaving genuinely distinct incidents untouched.
 */
fun deduplicateIncidencias(list: List<Incidencia>): List<Incidencia> =
    list.distinctBy(::signature)

/**
 * Composite signature for deduplication.
 *
 * - When [Incidencia.startTimestamp] is present (V2 path), two incidencias are
 *   the same incident iff they share that timestamp and their affected lines
 *   coincide (order-independent).
 * - When it is absent (parse path), the normalized incident text substitutes for
 *   the timestamp.
 */
private fun signature(i: Incidencia): String {
    val sortedLines = i.affectedLines.map(::normalizeLine).sorted().joinToString(",")
    return if (i.startTimestamp != null) "${i.startTimestamp},$sortedLines"
           else "${normText(i.text)},$sortedLines"
}

private fun normText(text: String): String = text.trim().lowercase()

// ───────────────────────────────────────────────────────────────────────
// Weather-noise detection (hybrid PRIMARY field + FALLBACK text)
// ───────────────────────────────────────────────────────────────────────

/**
 * Returns `true` when a non-service incidencia is a weather alert that is NOT
 * RED-level — i.e. it should be dropped before classification.
 *
 * Evaluation short-circuits left-to-right so the order is exactly:
 * 1. **Service rescue** ([isServiceIncident]) runs FIRST — a genuine service
 *    disruption (non-empty [Incidencia.incidentTypes], [Incidencia.stopped], or
 *    [Incidencia.delayed]) is NEVER filtered by weather logic, even if the API
 *    ever mislabels it as `ai_classification.is_incident == false`.
 * 2. **Weather detection** ([isWeatherAlert]) — hybrid: the PRIMARY API signal
 *    (`isIncident == false`) is authoritative when populated; otherwise the
 *    FALLBACK bilingual AEMET/weather text regex set covers the `/parse` path
 *    and unclassified items.
 * 3. **RED exception** ([isRedLevel]) — RED-level alert text overrides the
 *    weather drop so genuinely severe alerts are kept regardless.
 *
 * See `design #1560 rev 2`.
 */
fun isWeatherNoise(i: Incidencia): Boolean =
    !isServiceIncident(i) && isWeatherAlert(i) && !isRedLevel(i)

/**
 * `true` when this incidencia represents a genuine service disruption. Runs first
 * so weather logic never touches a real service incident. Reads top-level state
 * only — `ai_classification.service_*` sub-fields never reach the domain model
 * (see discovery #1563), so the rescue reflects real service state, not the AI's
 * guess.
 */
private fun isServiceIncident(i: Incidencia): Boolean =
    i.incidentTypes.isNotEmpty() || i.stopped || i.delayed

/**
 * Hybrid weather detection.
 * - PRIMARY: `aiClassification.isIncident == false` is the API's authoritative
 *   "this is not a service incident" signal (V2 path, populated ai_classification).
 * - FALLBACK: bilingual AEMET/weather alert text regex covers the `/parse` path,
 *   null/unclassified items, and `twitter_*` sources.
 */
private fun isWeatherAlert(i: Incidencia): Boolean {
    // PRIMARY — API authority (V2, populated ai_classification). #1562
    if (i.aiClassification?.isIncident == false) return true
    // FALLBACK — parse path, null/unclassified items (AMARILLO 10955308), twitter_*
    return WEATHER_TEXT_PATTERNS.any { it.containsMatchIn(i.text) }
}

/**
 * `true` when the alert text indicates a RED (most severe) level, which overrides
 * the weather drop. Conservative guards bias toward KEEP — dropping a real RED
 * alert is strictly worse than keeping one.
 */
private fun isRedLevel(i: Incidencia): Boolean =
    RED_LEVEL_PATTERNS.any { it.containsMatchIn(i.text) }

/**
 * Bilingual weather-alert text patterns (castellano + valencià). Conservative
 * alert phrasing only — bare weather nouns (e.g. "lluvia") are intentionally
 * absent to avoid false positives.
 */
private val WEATHER_TEXT_PATTERNS: List<Regex> = listOf(
    Regex("tormenta", RegexOption.IGNORE_CASE),        // storms (es)
    Regex("tempesta", RegexOption.IGNORE_CASE),        // storms (ca)
    Regex("ola de calor", RegexOption.IGNORE_CASE),    // heat-wave (es)
    Regex("onada de calor", RegexOption.IGNORE_CASE),  // heat-wave (ca)
    Regex("Alerta Meteorol", RegexOption.IGNORE_CASE), // Alerta Meteorológica/ògica prefix
    Regex("\\bNARANJA\\b", RegexOption.IGNORE_CASE),   // AEMET orange (es)
    Regex("\\bAMARILL[AO]\\b", RegexOption.IGNORE_CASE), // AEMET yellow (es)
    Regex("\\bVERDE\\b", RegexOption.IGNORE_CASE),     // AEMET green (es)
    Regex("\\bTARONJA\\b", RegexOption.IGNORE_CASE),   // AEMET orange (ca)
    Regex("\\bGROG[AC]\\b", RegexOption.IGNORE_CASE),  // AEMET yellow (ca)
    Regex("\\bVERDA\\b", RegexOption.IGNORE_CASE)      // AEMET green (ca)
)

/**
 * RED-level text guards (es + ca). A RED level overrides the weather drop.
 */
private val RED_LEVEL_PATTERNS: List<Regex> = listOf(
    Regex("nivel\\s+ROJ[AO]", RegexOption.IGNORE_CASE),             // nivel ROJA/ROJO (es)
    Regex("nivell\\s+(ROJ[AO]|VERMELLA)", RegexOption.IGNORE_CASE), // nivell ROJA/ROJO/VERMELLA (ca)
    Regex("\\bROJ[AO]\\b", RegexOption.IGNORE_CASE),                // bare ROJA/ROJO guard
    Regex("\\bVERMELL\\b", RegexOption.IGNORE_CASE)                 // bare VERMELL guard
)
