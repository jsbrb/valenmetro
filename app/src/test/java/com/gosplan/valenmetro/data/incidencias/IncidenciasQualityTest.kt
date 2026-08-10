package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.Incidencia
import org.junit.Test

/**
 * Unit tests for [isContentNoise] and [deduplicateIncidencias].
 *
 * These are the two preprocessing steps inserted at the [IncidenciasRepository]
 * boundary before classification:
 * - [isContentNoise] drops content-less incidencias (no text AND no incident types).
 * - [deduplicateIncidencias] merges incidencias that share a composite signature
 *   (timestamp + sorted normalized lines, or normalized text + sorted lines when
 *   the timestamp is absent), keeping the first occurrence.
 */
class IncidenciasQualityTest {

    /** Test factory — only the fields the quality functions inspect need values. */
    private fun incidencia(
        text: String = "",
        incidentTypes: List<String> = emptyList(),
        affectedLines: List<String> = emptyList(),
        startTimestamp: String? = null
    ) = Incidencia(
        active = true,
        stopped = false,
        delayed = false,
        affectedLines = affectedLines,
        incidentTypes = incidentTypes,
        text = text,
        sources = emptyList(),
        startTimestamp = startTimestamp
    )

    // ─── isContentNoise ───────────────────────────────────────────────────

    @Test
    fun `content-less incidencia is noise`() {
        // Blank text AND no incident types → nothing to display.
        val noise = incidencia(text = "", incidentTypes = emptyList())
        assertThat(isContentNoise(noise)).isTrue()
    }

    @Test
    fun `text-only incidencia is not noise`() {
        val kept = incidencia(text = "Retraso en L1", incidentTypes = emptyList())
        assertThat(isContentNoise(kept)).isFalse()
    }

    @Test
    fun `types-only incidencia is not noise`() {
        val kept = incidencia(text = "", incidentTypes = listOf("Retrasos"))
        assertThat(isContentNoise(kept)).isFalse()
    }

    @Test
    fun `stopped incidencia with text is not noise`() {
        val kept = incidencia(
            text = "Servicio interrumpido",
            incidentTypes = listOf("Circulación Interrumpida")
        )
        assertThat(isContentNoise(kept)).isFalse()
    }

    // ─── deduplicateIncidencias ───────────────────────────────────────────

    @Test
    fun `two V2 incidencias sharing startTimestamp and lines collapse to one`() {
        val a = incidencia(
            text = "alpha", affectedLines = listOf("L1", "L4"), startTimestamp = "2026-01-01T08:00:00Z"
        )
        val b = incidencia(
            text = "alpha different body", affectedLines = listOf("L4", "L1"),
            startTimestamp = "2026-01-01T08:00:00Z"
        )
        val result = deduplicateIncidencias(listOf(a, b))
        assertThat(result).hasSize(1)
        assertThat(result[0]).isEqualTo(a) // first occurrence kept
    }

    @Test
    fun `two parse incidencias sharing text and lines but no timestamp collapse to one`() {
        val a = incidencia(text = "Misma incidencia", affectedLines = listOf("L3"))
        val b = incidencia(text = "Misma incidencia", affectedLines = listOf("L3"))
        assertThat(deduplicateIncidencias(listOf(a, b))).hasSize(1)
    }

    @Test
    fun `same text but different lines are not merged`() {
        val a = incidencia(text = "Común", affectedLines = listOf("L1"))
        val b = incidencia(text = "Común", affectedLines = listOf("L2"))
        assertThat(deduplicateIncidencias(listOf(a, b))).hasSize(2)
    }

    @Test
    fun `dedup preserves first-occurrence order`() {
        val first = incidencia(text = "uno", affectedLines = listOf("L1"))
        val second = incidencia(text = "dos", affectedLines = listOf("L2"))
        val dupOfFirst = incidencia(text = "uno", affectedLines = listOf("L1"))
        val third = incidencia(text = "tres", affectedLines = listOf("L3"))

        val result = deduplicateIncidencias(listOf(first, second, dupOfFirst, third))

        assertThat(result).containsExactly(first, second, third).inOrder()
    }

    @Test
    fun `L1 and 1 normalize to the same line signature and collapse`() {
        // One incidencia uses the "L" prefix, the other the bare number; both refer
        // to the same line and must merge when the rest of the signature matches.
        val prefixed = incidencia(text = "común", affectedLines = listOf("L1"))
        val bare = incidencia(text = "común", affectedLines = listOf("1"))
        assertThat(deduplicateIncidencias(listOf(prefixed, bare))).hasSize(1)
    }
}
