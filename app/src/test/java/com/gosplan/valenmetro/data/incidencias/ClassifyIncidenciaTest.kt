package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.AiClassification
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.IncidenciaDisplay
import org.junit.Test

/**
 * Unit tests for [classifyIncidencia] and [normalizeLine].
 *
 * Validates:
 * - active (precondition)
 * - noise filter (weather/meteorological alert suppression):
 *     - aiClassification.isIncident == false → HIDDEN
 *     - no usable affected lines → HIDDEN
 *     - network-wide noise heuristic (≥8 usable lines, no type, not stopped) → HIDDEN
 * - stopped (service interrupted → global)
 * - usableLines.size >= 3 (widespread → global)
 * - line intersection with stop (→ per-stop)
 *
 * `aiClassification` is nullable; when null the heuristics decide.
 */
class ClassifyIncidenciaTest {

    /** Test factory — only the fields that classification uses need to be set. */
    private fun incidencia(
        active: Boolean = true,
        stopped: Boolean = false,
        delayed: Boolean = false,
        affectedLines: List<String> = emptyList(),
        incidentTypes: List<String> = emptyList(),
        text: String = "",
        aiClassification: AiClassification? = null
    ) = Incidencia(
        active = active,
        stopped = stopped,
        delayed = delayed,
        affectedLines = affectedLines,
        incidentTypes = incidentTypes,
        text = text,
        sources = emptyList(),
        startTimestamp = null,
        aiClassification = aiClassification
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

    // ─── Rule N: noise filter → HIDDEN ────────────────────────────────────
    // Suppresses non-metro noise (weather/meteorological alerts). Derived from
    // a live API capture of 8 incidents. See classifyIncidencia KDoc rule N.

    @Test
    fun `noise - ai says not an incident over all 10 lines is HIDDEN`() {
        // Evidence #1: heat-wave alert, all 10 lines, empty types, isIncident=false.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L4", "L8", "L2", "L9", "L1", "L6", "L10", "L7", "L5", "L3"),
            incidentTypes = emptyList(),
            aiClassification = AiClassification(isIncident = false)
        )
        assertThat(classifyIncidencia(inc, setOf("1", "2", "3"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `noise - ai says not an incident wins over stopped`() {
        // Rule N1 fires before any positive decision, even if stopped were true.
        val inc = incidencia(
            active = true,
            stopped = true,
            affectedLines = listOf("L1"),
            aiClassification = AiClassification(isIncident = false)
        )
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `noise - single line with null ai and empty types is NOT hidden`() {
        // Evidence #2: real metro delay on 1 line (tranvía), ai null → shown.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L4"),
            incidentTypes = emptyList(),
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("4"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `noise - blank-only affected lines is HIDDEN`() {
        // Evidence #7: meteorological alert sending [null] → coerced to [""].
        val inc = incidencia(
            active = true,
            affectedLines = listOf(""),
            incidentTypes = emptyList(),
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `noise - blank entries are dropped so a real line alongside survives`() {
        // A blank entry mixed with a real one: usableLines keeps ["L1"].
        val inc = incidencia(
            active = true,
            affectedLines = listOf("", "L1", ""),
            incidentTypes = emptyList(),
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `noise - 8 usable lines empty types not stopped is HIDDEN by heuristic`() {
        // Heuristic boundary: exactly NOISE_LINE_THRESHOLD (8).
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L1", "L2", "L3", "L4", "L5", "L6", "L7", "L8"),
            incidentTypes = emptyList(),
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `noise - 7 usable lines empty types not stopped is NOT hidden by heuristic`() {
        // Just below threshold (7): heuristic does not fire; 7 >= 3 → GLOBAL.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L1", "L2", "L3", "L4", "L5", "L6", "L7"),
            incidentTypes = emptyList(),
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("9"))).isNotEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `noise - many lines empty types but stopped is NOT hidden by heuristic`() {
        // A real network-wide stoppage: stopped overrides the noise heuristic.
        val inc = incidencia(
            active = true,
            stopped = true,
            affectedLines = listOf("L1", "L2", "L3", "L4", "L5", "L6", "L7", "L8"),
            incidentTypes = emptyList(),
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    @Test
    fun `strike or service reduction with delays is NOT hidden by heuristic`() {
        // A partial strike / service reduction: 8+ lines, empty types, but
        // delayed=true → this is real metro disruption, NOT weather noise.
        // Must survive the heuristic and show as GLOBAL_BANNER.
        val inc = incidencia(
            active = true,
            delayed = true,
            affectedLines = listOf("L1", "L2", "L3", "L4", "L5", "L6", "L7", "L8", "L9", "L10"),
            incidentTypes = emptyList(),
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("1", "2", "7"))).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    @Test
    fun `noise - multi-line with incident types is NOT hidden`() {
        // Evidence #3/#8: real incidents keep types populated → not noise.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L5", "L9", "L3"),
            incidentTypes = listOf("Retrasos", "Problemas Técnicos"),
            aiClassification = null
        )
        // 3 lines + types → not noise → GLOBAL_BANNER (3 >= 3).
        assertThat(classifyIncidencia(inc, setOf("1"))).isNotEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `noise - many lines with types is NOT hidden even without intersection`() {
        // Types populated defeats the heuristic regardless of line count.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L1", "L2", "L3", "L4", "L5", "L6", "L7", "L8", "L9", "L10"),
            incidentTypes = listOf("Obras"),
            aiClassification = null
        )
        // Types present → GLOBAL_BANNER (10 >= 3), not HIDDEN.
        assertThat(classifyIncidencia(inc, setOf("99"))).isEqualTo(IncidenciaDisplay.GLOBAL_BANNER)
    }

    // ─── Rule N4: text-based weather noise (parse-endpoint defense) ──────
    // The /incidencias/parse fallback explodes one alert into per-line
    // incidents with NO metadata (types empty, ai null, stopped/delayed false).
    // N1–N3 cannot catch these, so N4 matches conservative weather phrases in
    // the text. It ONLY runs when incidentTypes is empty so a real incident
    // that merely mentions weather is never hidden.

    @Test
    fun `N4 - parse-style single-line heat alert with empty types is HIDDEN`() {
        // Reproduces the production bug: the parse endpoint returns the SAME
        // heat-wave alert as 11 per-line incidents. Each has one affected line,
        // empty types, ai null → slips past N1–N3. N4 catches it by text.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L1"),
            incidentTypes = emptyList(),
            text = "Alerta per calor de nivell groc en el litoral norte",
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("1", "2", "7"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `N4 - spanish heat alert phrasing is HIDDEN`() {
        // Same alert in castellano ("alerta por calor").
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L2"),
            incidentTypes = emptyList(),
            text = "Alerta por calor de nivel amarillo",
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("2"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `N4 - meteorological alert is HIDDEN`() {
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L3"),
            incidentTypes = emptyList(),
            text = "Alerta meteorológica por viento",
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("3"))).isEqualTo(IncidenciaDisplay.HIDDEN)
    }

    @Test
    fun `N4 - real incident mentioning lluvia but WITH types is NOT hidden`() {
        // Populated incidentTypes short-circuits N4. Even though the text says
        // "lluvia", this is a real classified delay → PER_STOP (1 line, intersect).
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L1"),
            incidentTypes = listOf("Retrasos"),
            text = "Retrasos por lluvia en vía",
            aiClassification = null
        )
        val decision = classifyIncidencia(inc, setOf("1"))
        assertThat(decision).isNotEqualTo(IncidenciaDisplay.HIDDEN)
        assertThat(decision).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `N4 - real delay with empty types but non-weather text is NOT hidden`() {
        // Empty types opens the N4 gate, but the text is a real circulation
        // delay, not a weather "alerta …" phrase → N4 must NOT fire.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L1"),
            incidentTypes = emptyList(),
            text = "Retrasos en la circulación",
            aiClassification = null
        )
        assertThat(classifyIncidencia(inc, setOf("1"))).isEqualTo(IncidenciaDisplay.PER_STOP)
    }

    @Test
    fun `N4 - detail result records HIDDEN_N4_TEXT decision code`() {
        // The audit logger consumes the fine-grained decision code; verify it.
        val inc = incidencia(
            active = true,
            affectedLines = listOf("L1"),
            incidentTypes = emptyList(),
            text = "Alerta de lluvia intensa",
            aiClassification = null
        )
        val result = classifyDetailed(inc, setOf("1"))
        assertThat(result.display).isEqualTo(IncidenciaDisplay.HIDDEN)
        assertThat(result.decision).isEqualTo("HIDDEN_N4_TEXT")
    }

    // ─── Rule 1: stopped || usableLines.size >= 3 → GLOBAL_BANNER ─────────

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
