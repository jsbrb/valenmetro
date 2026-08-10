package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.Incidencia
import org.junit.Test

/**
 * Unit tests for [buildIncidenciaDisplayText].
 *
 * The builder produces the single-line label rendered inside an incidencia
 * [TextView]. It always starts with the resolved string `prefix` (e.g. "AVISO"),
 * appends the affected lines when present, and then appends — in priority order —
 * the incident types OR, as a fallback, the raw incident text. When both types
 * and text are present the types win and the text is suppressed.
 */
class IncidenciaDisplayTextTest {

    private fun incidencia(
        affectedLines: List<String> = emptyList(),
        incidentTypes: List<String> = emptyList(),
        text: String = ""
    ) = Incidencia(
        active = true,
        stopped = false,
        delayed = false,
        affectedLines = affectedLines,
        incidentTypes = incidentTypes,
        text = text,
        sources = emptyList(),
        startTimestamp = null
    )

    @Test
    fun `incident types are shown when present`() {
        val inc = incidencia(
            affectedLines = listOf("L1", "L4"),
            incidentTypes = listOf("Retrasos"),
            text = ""
        )
        // "AVISO" + " L1 L4" + " — RETRASOS"
        assertThat(buildIncidenciaDisplayText("AVISO", inc))
            .isEqualTo("AVISO L1 L4 \u2014 RETRASOS")
    }

    @Test
    fun `raw text is used as fallback when incident types are empty`() {
        val inc = incidencia(
            affectedLines = listOf("L1"),
            incidentTypes = emptyList(),
            text = "Servicio reducido"
        )
        // "AVISO" + " L1" + " — Servicio reducido"
        assertThat(buildIncidenciaDisplayText("AVISO", inc))
            .isEqualTo("AVISO L1 \u2014 Servicio reducido")
    }

    @Test
    fun `incident types win over text when both are present`() {
        val inc = incidencia(
            affectedLines = listOf("L1", "L4"),
            incidentTypes = listOf("Retrasos"),
            text = "Servicio reducido"
        )
        // Types shown, text suppressed.
        assertThat(buildIncidenciaDisplayText("AVISO", inc))
            .isEqualTo("AVISO L1 L4 \u2014 RETRASOS")
    }
}
