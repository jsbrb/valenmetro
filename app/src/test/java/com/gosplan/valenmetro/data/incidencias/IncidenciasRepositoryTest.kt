package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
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
