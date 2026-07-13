package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.IncidenciaDisplay
import org.junit.Test

/**
 * Unit tests for [classifyIncidencia] and [normalizeLine].
 *
 * Validates the revised classification logic that does NOT use ai_classification
 * (always null in production per Phase 0 discovery). Instead relies on:
 * - active (precondition)
 * - stopped (service interrupted → global)
 * - affectedLines.size >= 3 (widespread → global)
 * - line intersection with stop (→ per-stop)
 */
class ClassifyIncidenciaTest {

    /** Test factory — only the fields that classification uses need to be set. */
    private fun incidencia(
        active: Boolean = true,
        stopped: Boolean = false,
        affectedLines: List<String> = emptyList()
    ) = Incidencia(
        active = active,
        stopped = stopped,
        delayed = false,
        affectedLines = affectedLines,
        incidentTypes = emptyList(),
        text = "",
        sources = emptyList(),
        startTimestamp = null
    )

    // ─── Rule 0: !active → HIDDEN ─────────────────────────────────────────

    @Test
    fun `inactive incidencia is HIDDEN regardless of stopped`() {
        val inc = incidencia(active = false, stopped = true, affectedLines = listOf("L1", "L2", "L3"))
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `inactive incidencia with line intersection is still HIDDEN`() {
        val inc = incidencia(active = false, affectedLines = listOf("L1"))
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `inactive incidencia with many lines is HIDDEN not GLOBAL`() {
        val inc = incidencia(active = false, affectedLines = listOf("L1", "L2", "L3", "L4"))
        assertThat(classifyIncidencia(inc, emptySet())).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    // ─── Rule 1: stopped || affectedLines.size >= 3 → GLOBAL_BANNER ───────

    @Test
    fun `stopped incidencia is GLOBAL_BANNER even without line intersection`() {
        val inc = incidencia(active = true, stopped = true, affectedLines = listOf("L1"))
        assertThat(classifyIncidencia(inc, setOf("9"))).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    @Test
    fun `stopped incidencia is GLOBAL_BANNER even when stop has the affected line`() {
        val inc = incidencia(active = true, stopped = true, affectedLines = listOf("L1"))
        // Even with intersection, stopped takes priority → GLOBAL not PER_STOP
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    @Test
    fun `three or more affected lines is GLOBAL_BANNER`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1", "L2", "L3"))
        assertThat(classifyIncidencia(inc, setOf("9"))).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    @Test
    fun `exactly three affected lines is GLOBAL_BANNER`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1", "L4", "L9"))
        assertThat(classifyIncidencia(inc, emptySet())).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    @Test
    fun `four affected lines is GLOBAL_BANNER`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1", "L2", "L3", "L5"))
        assertThat(classifyIncidencia(inc, emptySet())).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    @Test
    fun `two affected lines is NOT global banner on its own`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1", "L2"))
        // Two lines → no global, no intersection → HIDDEN
        assertThat(classifyIncidencia(inc, setOf("9"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    // ─── Rule 2: active && line intersection → PER_STOP ───────────────────

    @Test
    fun `active with line intersection is PER_STOP`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1", "L4"))
        assertThat(classifyIncidencia(inc, setOf("1", "3", "9"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `active with partial line intersection is PER_STOP`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1", "L2"))
        // Stop has lines 1 and 5; intersection on L1
        assertThat(classifyIncidencia(inc, setOf("1", "5"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `active with single matching line is PER_STOP`() {
        val inc = incidencia(active = true, affectedLines = listOf("L3"))
        assertThat(classifyIncidencia(inc, setOf("3"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    // ─── Rule 3: active && no intersection → HIDDEN ───────────────────────

    @Test
    fun `active with no line intersection is HIDDEN`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1", "L2"))
        assertThat(classifyIncidencia(inc, setOf("3", "5", "9"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `active with empty affected lines and not stopped is HIDDEN`() {
        val inc = incidencia(active = true, affectedLines = emptyList())
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `active with lines but empty stop lines is HIDDEN`() {
        val inc = incidencia(active = true, affectedLines = listOf("L1"))
        assertThat(classifyIncidencia(inc, emptySet())).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    // ─── Line normalization ───────────────────────────────────────────────

    @Test
    fun `L prefix incidencia matches bare number stop line`() {
        val inc = incidencia(active = true, affectedLines = listOf("L3"))
        // "L3" should match stop line "3"
        assertThat(classifyIncidencia(inc, setOf("3"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `bare number incidencia matches L prefix stop line`() {
        val inc = incidencia(active = true, affectedLines = listOf("3"))
        // Reverse direction: incidencia bare "3" matches stop "L3"
        assertThat(classifyIncidencia(inc, setOf("L3"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `normalizeLine strips L prefix uppercase`() {
        assertThat(normalizeLine("L1")).isEqualTo("1")
    }

    @Test
    fun `normalizeLine strips l prefix lowercase`() {
        assertThat(normalizeLine("l1")).isEqualTo("1")
    }

    @Test
    fun `normalizeLine keeps bare number`() {
        assertThat(normalizeLine("1")).isEqualTo("1")
    }

    @Test
    fun `normalizeLine trims whitespace`() {
        assertThat(normalizeLine(" L3 ")).isEqualTo("3")
    }

    @Test
    fun `normalizeLine handles double-digit lines`() {
        assertThat(normalizeLine("L10")).isEqualTo("10")
    }

    @Test
    fun `normalizeLine handles empty string`() {
        assertThat(normalizeLine("")).isEmpty()
    }
}
