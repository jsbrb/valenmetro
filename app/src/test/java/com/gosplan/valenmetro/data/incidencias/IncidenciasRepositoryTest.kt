package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.AiClassification
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.network.MetroApi
import com.gosplan.valenmetro.network.MetroApiError
import com.gosplan.valenmetro.network.dto.IncidenciaEventDto
import com.gosplan.valenmetro.network.dto.IncidenciaParseDto
import com.gosplan.valenmetro.network.dto.IncidenciaParseLangContentDto
import com.gosplan.valenmetro.network.dto.IncidenciaParseLangsDto
import com.gosplan.valenmetro.network.dto.IncidenciasParseResponseDto
import com.gosplan.valenmetro.network.dto.IncidenciaV2Dto
import com.gosplan.valenmetro.network.dto.IncidenciasV2DataDto
import com.gosplan.valenmetro.network.dto.IncidenciasV2ResponseDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Unit tests for [IncidenciasRepository] — dual-endpoint fallback + cache + classification.
 *
 * Validates the full spec flow:
 * - Cache hit (within TTL) → return cached, no network call
 * - Cache expired, V2 succeeds → return fresh V2 data, cache updated
 * - Cache expired, V2 fails, parse succeeds → return parse data, cache updated
 * - Cache expired, both fail, stale cache exists → return stale (best-effort)
 * - Cache expired, both fail, no cache → return empty
 * - Classification splits raw incidencias into globalBanner / perStop
 */
class IncidenciasRepositoryTest {

    private val api = mockk<MetroApi>()
    private val cache = mockk<IncidenciasCache>(relaxed = true)

    // ─── Helpers ──────────────────────────────────────────────────────────

    private fun v2Response(dtos: List<IncidenciaV2Dto>) = IncidenciasV2ResponseDto(
        data = IncidenciasV2DataDto(byIncidents = dtos)
    )

    private fun v2Dto(
        active: Boolean = true,
        stopped: Boolean = false,
        delayed: Boolean = false,
        affectedLines: List<String> = emptyList()
    ) = IncidenciaV2Dto(
        active = active,
        stopped = stopped,
        delayed = delayed,
        affectedLines = affectedLines,
        start = IncidenciaEventDto(text = "Test incident")
    )

    private fun parseResponse(dtos: List<IncidenciaParseDto>) = IncidenciasParseResponseDto(
        incidenciasAlexbadi = dtos
    )

    private fun parseDto(lineaFgv: String? = "L1") = IncidenciaParseDto(
        lineaFgv = lineaFgv,
        langs = IncidenciaParseLangsDto(
            es = IncidenciaParseLangContentDto(titulo = "Test", descripcion = "Description")
        )
    )

    // ─── Cache hit → no network call ──────────────────────────────────────

    @Test
    fun `cache fresh returns cached data without any API call`() = runTest {
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Cached", sources = emptyList(), startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        coVerify(exactly = 0) { api.getIncidenciasV2() }
        coVerify(exactly = 0) { api.getIncidenciasParse() }
        assertThat(display.perStop).hasSize(1) // active, line intersection on L1
    }

    // ─── Cache expired, V2 succeeds ───────────────────────────────────────

    @Test
    fun `cancellation during V2 call propagates without parse fallback or cache write`() = runTest {
        // Regression lock for the safeApiCall contract: plain runCatching would
        // swallow cancellation, fall to the parse endpoint and resurrect work.
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } throws CancellationException("scope cancelled")

        val repo = IncidenciasRepository(api, cache)
        var caught: Throwable? = null
        try {
            repo.getIncidencias(setOf("1"))
        } catch (e: Throwable) {
            caught = e
        }

        assertThat(caught).isInstanceOf(CancellationException::class.java)
        coVerify(exactly = 0) { api.getIncidenciasParse() }
        verify(exactly = 0) { cache.save(any()) }
    }

    @Test
    fun `cache expired V2 succeeds returns V2 data and caches it`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } returns v2Response(listOf(
            v2Dto(active = true, affectedLines = listOf("L1"))
        ))

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.perStop).hasSize(1)
        coVerify(exactly = 1) { api.getIncidenciasV2() }
        coVerify(exactly = 0) { api.getIncidenciasParse() }
        verify { cache.save(any()) }
    }

    @Test
    fun `V2 returns stopped incidencia classified as global banner`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } returns v2Response(listOf(
            v2Dto(active = true, stopped = true, affectedLines = listOf("L1"))
        ))

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("9"))

        assertThat(display.globalBanner).hasSize(1)
        assertThat(display.perStop).isEmpty()
    }

    @Test
    fun `V2 returns inactive incidencia classified as hidden`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } returns v2Response(listOf(
            v2Dto(active = false, stopped = true, affectedLines = listOf("L1"))
        ))

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.globalBanner).isEmpty()
        assertThat(display.perStop).isEmpty()
    }

    // ─── Cache expired, V2 fails, parse succeeds ─────────────────────────

    @Test
    fun `cache expired V2 fails parse succeeds returns parse data`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } throws
            MetroApiError.HttpError("/v2/incidencias", 500, "error")
        coEvery { api.getIncidenciasParse() } returns parseResponse(listOf(parseDto("L1")))

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.perStop).hasSize(1)
        coVerify(exactly = 1) { api.getIncidenciasV2() }
        coVerify(exactly = 1) { api.getIncidenciasParse() }
        verify { cache.save(any()) }
    }

    // ─── Both endpoints fail, stale cache exists ──────────────────────────

    @Test
    fun `both endpoints fail returns stale cache best-effort`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } throws RuntimeException("fail")
        coEvery { api.getIncidenciasParse() } throws RuntimeException("fail")
        every { cache.getCached() } returns listOf(
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L3"), incidentTypes = emptyList(),
                text = "Stale", sources = emptyList(), startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("3"))

        // Stale data is served and classified
        assertThat(display.perStop).hasSize(1)
    }

    // ─── Both endpoints fail, no cache ────────────────────────────────────

    @Test
    fun `both endpoints fail no cache returns empty display`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } throws RuntimeException("fail")
        coEvery { api.getIncidenciasParse() } throws RuntimeException("fail")
        every { cache.getCached() } returns null

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.globalBanner).isEmpty()
        assertThat(display.perStop).isEmpty()
    }

    // ─── Classification integration ───────────────────────────────────────

    @Test
    fun `multiple incidencias classified into global banner and per stop`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } returns v2Response(listOf(
            // GLOBAL: stopped
            v2Dto(active = true, stopped = true, affectedLines = listOf("L1")),
            // GLOBAL: 3+ lines
            v2Dto(active = true, affectedLines = listOf("L1", "L2", "L3")),
            // PER_STOP: line intersection
            v2Dto(active = true, affectedLines = listOf("L5")),
            // HIDDEN: no line intersection
            v2Dto(active = true, affectedLines = listOf("L7")),
            // HIDDEN: inactive
            v2Dto(active = false, affectedLines = listOf("L5"))
        ))

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("5", "9"))

        assertThat(display.globalBanner).hasSize(2) // stopped + 3-line
        assertThat(display.perStop).hasSize(1)      // only L5 matches stop lines
    }

    @Test
    fun `empty V2 response produces empty display`() = runTest {
        every { cache.isExpired() } returns true
        coEvery { api.getIncidenciasV2() } returns v2Response(emptyList())

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.globalBanner).isEmpty()
        assertThat(display.perStop).isEmpty()
    }

    // ─── Quality pipeline: noise-filter + dedup ───────────────────────────
    // Each fixture below uses DISTINCT text so composite signatures cannot
    // collide accidentally (see design risk note).

    @Test
    fun `content-less incidencia is dropped as noise before classification`() = runTest {
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            // NOISE: blank text AND no incident types → dropped.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "", sources = emptyList(), startTimestamp = null
            ),
            // CLEAN: has text → kept and classified as PER_STOP on L1.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Retraso en L1", sources = emptyList(), startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.perStop).hasSize(1)
        assertThat(display.perStop[0].text).isEqualTo("Retraso en L1")
    }

    @Test
    fun `two incidencias sharing composite signature collapse to one`() = runTest {
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Misma incidencia", sources = emptyList(), startTimestamp = null
            ),
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Misma incidencia", sources = emptyList(), startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.perStop).hasSize(1) // deduped
    }

    @Test
    fun `clean distinct incidencias are classified unchanged by the pipeline`() = runTest {
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            // GLOBAL: stopped service.
            Incidencia(
                active = true, stopped = true, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Servicio interrumpido único", sources = emptyList(), startTimestamp = null
            ),
            // PER_STOP: active, intersects the selected stop's L5.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L5"), incidentTypes = emptyList(),
                text = "Retraso distinto", sources = emptyList(), startTimestamp = null
            ),
            // HIDDEN: active but no line intersection.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L7"), incidentTypes = emptyList(),
                text = "Aviso sin intersección", sources = emptyList(), startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("5"))

        assertThat(display.globalBanner).hasSize(1)
        assertThat(display.perStop).hasSize(1)
    }

    // ─── Weather-noise pipeline (filter runs between content-noise and dedup) ──
    // Each fixture uses DISTINCT text so composite signatures cannot collide.
    // Drives classify() via the cache-hit path (cache.getCached()).

    @Test
    fun `non-RED weather alert is dropped before reaching GLOBAL_BANNER`() = runTest {
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            // WEATHER (PRIMARY isIncident=false): would be GLOBAL_BANNER via ≥3 lines,
            // but the weather-noise filter drops it before classification.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1", "L2", "L3", "L4"), incidentTypes = emptyList(),
                text = "Alerta naranja por tormentas generalizada en zona norte",
                sources = emptyList(), startTimestamp = null,
                aiClassification = AiClassification(isIncident = false)
            ),
            // REAL GLOBAL via stopped: rescue keeps it, classified as GLOBAL_BANNER.
            Incidencia(
                active = true, stopped = true, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Servicio interrumpido real en L1", sources = emptyList(),
                startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.globalBanner).hasSize(1) // only the real stopped one
        assertThat(display.globalBanner[0].text).isEqualTo("Servicio interrumpido real en L1")
        assertThat(display.perStop).isEmpty()
    }

    @Test
    fun `weather noise is dropped before dedup so a same-signature real item survives`() = runTest {
        // Proves ordering: weather filter runs BEFORE dedup. Both items share the
        // same composite signature (same startTimestamp + same line). Put the
        // WEATHER item FIRST so dedup-keeps-first would otherwise pick it.
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            // WEATHER FIRST (PRIMARY isIncident=false) — same signature as the real one.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Alerta naranja por lluvia en zona sur", sources = emptyList(),
                startTimestamp = "2026-08-10T07:00:00Z",
                aiClassification = AiClassification(isIncident = false)
            ),
            // REAL SECOND — same timestamp + L1 → identical signature; rescued by types.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = listOf("Retrasos"),
                text = "Retraso real por obras puntuales", sources = emptyList(),
                startTimestamp = "2026-08-10T07:00:00Z"
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        // If dedup ran first it would keep the weather item and the filter would
        // then drop it → 0. Correct order (filter first) keeps the real one → 1.
        assertThat(display.perStop).hasSize(1)
        assertThat(display.perStop[0].text).isEqualTo("Retraso real por obras puntuales")
    }

    @Test
    fun `service incidencia with weather text passes the filter unchanged`() = runTest {
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            // Service disruption (types non-empty) whose text mentions weather.
            // The rescue keeps it; classification must receive it unchanged.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = listOf("Retrasos"),
                text = "Retrasos por tormenta en la línea metro", sources = emptyList(),
                startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("1"))

        assertThat(display.perStop).hasSize(1)
        assertThat(display.perStop[0].text).isEqualTo("Retrasos por tormenta en la línea metro")
    }

    @Test
    fun `non-weather incidencia passes the filter unchanged`() = runTest {
        every { cache.isExpired() } returns false
        every { cache.getCached() } returns listOf(
            // Plain incidencia: no service flags, no weather text, null aiClassification.
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L5"), incidentTypes = emptyList(),
                text = "Aviso genérico de tráfico en L5", sources = emptyList(),
                startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val display = repo.getIncidencias(setOf("5"))

        assertThat(display.perStop).hasSize(1)
        assertThat(display.perStop[0].text).isEqualTo("Aviso genérico de tráfico en L5")
    }

    // ─── getCachedIncidencias ─────────────────────────────────────────────

    @Test
    fun `getCachedIncidencias returns cached data without network call`() {
        every { cache.getCached() } returns listOf(
            Incidencia(
                active = true, stopped = false, delayed = false,
                affectedLines = listOf("L1"), incidentTypes = emptyList(),
                text = "Cached", sources = emptyList(), startTimestamp = null
            )
        )

        val repo = IncidenciasRepository(api, cache)
        val cached = repo.getCachedIncidencias()

        assertThat(cached).hasSize(1)
        assertThat(cached[0].text).isEqualTo("Cached")
    }

    @Test
    fun `getCachedIncidencias returns empty list when no cache`() {
        every { cache.getCached() } returns null

        val repo = IncidenciasRepository(api, cache)
        assertThat(repo.getCachedIncidencias()).isEmpty()
    }
}
