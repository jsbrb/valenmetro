package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.AiClassification
import com.gosplan.valenmetro.model.Incidencia
import org.junit.Test

/**
 * Unit tests for [isContentNoise], [deduplicateIncidencias] and [isWeatherNoise].
 *
 * These are the preprocessing steps inserted at the [IncidenciasRepository]
 * boundary before classification:
 * - [isContentNoise] drops content-less incidencias (no text AND no incident types).
 * - [deduplicateIncidencias] merges incidencias that share a composite signature
 *   (timestamp + sorted normalized lines, or normalized text + sorted lines when
 *   the timestamp is absent), keeping the first occurrence.
 * - [isWeatherNoise] drops non-service weather alerts unless their text is RED
 *   (hybrid detection: PRIMARY `aiClassification.isIncident == false`, FALLBACK
 *   bilingual AEMET/weather text; service disruptions are rescued first).
 */
class IncidenciasQualityTest {

    /** Test factory — only the fields the quality functions inspect need values. */
    private fun incidencia(
        text: String = "",
        incidentTypes: List<String> = emptyList(),
        affectedLines: List<String> = emptyList(),
        startTimestamp: String? = null,
        stopped: Boolean = false,
        delayed: Boolean = false,
        aiClassification: AiClassification? = null
    ) = Incidencia(
        active = true,
        stopped = stopped,
        delayed = delayed,
        affectedLines = affectedLines,
        incidentTypes = incidentTypes,
        text = text,
        sources = emptyList(),
        startTimestamp = startTimestamp,
        aiClassification = aiClassification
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

    // ─── isWeatherNoise — service rescue (KEPT) ───────────────────────────
    // A genuine service disruption is NEVER filtered by weather logic, even when
    // the API mislabels it as isIncident == false (rescue runs BEFORE PRIMARY).

    @Test
    fun `rescue keeps service incidencia with types even when isIncident is false`() {
        // Defining rescue case (spec gap #1560): types=[Retrasos] + isIncident=false.
        // The rescue short-circuits before PRIMARY, so the API mislabel is harmless.
        val service = incidencia(
            text = "Retrasos en L1",
            incidentTypes = listOf("Retrasos"),
            aiClassification = AiClassification(isIncident = false)
        )
        assertThat(isWeatherNoise(service)).isFalse()
    }

    @Test
    fun `rescue keeps Obras incidencia with non-empty types`() {
        val obras = incidencia(text = "Obras en L1", incidentTypes = listOf("Obras"))
        assertThat(isWeatherNoise(obras)).isFalse()
    }

    @Test
    fun `rescue keeps stopped incidencia even with weather text`() {
        // A weather-induced stop is a real service incident worth showing.
        val stopped = incidencia(
            text = "Alerta naranja por tormentas",
            stopped = true
        )
        assertThat(isWeatherNoise(stopped)).isFalse()
    }

    @Test
    fun `rescue keeps delayed incidencia`() {
        val delayed = incidencia(text = "Aviso de tráfico", delayed = true)
        assertThat(isWeatherNoise(delayed)).isFalse()
    }

    // ─── isWeatherNoise — PRIMARY (aiClassification.isIncident) ───────────

    @Test
    fun `PRIMARY drops incidencia when isIncident is false even without weather text`() {
        // API authority: isIncident==false is ground truth, no weather text needed.
        val weather = incidencia(
            text = "Aviso genérico sin texto meteorológico",
            aiClassification = AiClassification(isIncident = false)
        )
        assertThat(isWeatherNoise(weather)).isTrue()
    }

    @Test
    fun `PRIMARY keeps incidencia when isIncident is true and no weather text`() {
        // isIncident==true does not trigger PRIMARY; with no weather text it is kept.
        val real = incidencia(
            text = "Servicio normal en L1",
            aiClassification = AiClassification(isIncident = true)
        )
        assertThat(isWeatherNoise(real)).isFalse()
    }

    // ─── isWeatherNoise — FALLBACK text (null / unclassified / parse) ─────

    @Test
    fun `FALLBACK drops NARANJA storm when aiClassification is null`() {
        val storm = incidencia(text = "Alerta naranja por tormentas en la zona")
        assertThat(isWeatherNoise(storm)).isTrue()
    }

    @Test
    fun `FALLBACK drops valencian onada de calor when aiClassification is null`() {
        val heat = incidencia(text = "Onada de calor prevista per la setmana")
        assertThat(isWeatherNoise(heat)).isTrue()
    }

    @Test
    fun `FALLBACK drops AMARILLA alert when aiClassification is null`() {
        // AMARILLO level, unclassified item (sample 10955308 shape).
        val yellow = incidencia(text = "Avís AMARILLA per pluja a la zona")
        assertThat(isWeatherNoise(yellow)).isTrue()
    }

    @Test
    fun `FALLBACK keeps bare weather noun that is not alert phrasing`() {
        // "Lluvia" alone is NOT alert phrasing → under-filtering is the safe side.
        val bare = incidencia(text = "Lluvia en la zona")
        assertThat(isWeatherNoise(bare)).isFalse()
    }

    // ─── isWeatherNoise — RED override (KEPT despite weather) ────────────

    @Test
    fun `RED override keeps storm when text is nivel ROJA even if isIncident is false`() {
        // PRIMARY makes it weather (isIncident==false), but RED exception saves it.
        val red = incidencia(
            text = "Alerta nivel ROJA por tormenta",
            aiClassification = AiClassification(isIncident = false)
        )
        assertThat(isWeatherNoise(red)).isFalse()
    }

    @Test
    fun `RED override keeps valencian VERMELLA weather alert`() {
        val vermella = incidencia(
            text = "Alerta nivell VERMELLA per onada de calor"
        )
        assertThat(isWeatherNoise(vermella)).isFalse()
    }
}
