package com.gosplan.valenmetro.data.incidencias

import com.gosplan.valenmetro.model.Incidencia

/**
 * Input-data quality functions for the incidencias pipeline.
 *
 * These run at the [IncidenciasRepository] boundary, BEFORE classification:
 * 1. [isContentNoise] drops content-less incidencias that carry nothing to show.
 * 2. [deduplicateIncidencias] merges near-duplicates that share a composite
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
