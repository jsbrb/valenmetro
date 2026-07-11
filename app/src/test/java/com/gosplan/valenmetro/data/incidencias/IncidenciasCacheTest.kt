package com.gosplan.valenmetro.data.incidencias

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.testing.FakeSharedPreferences
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [IncidenciasCache] TTL behavior.
 *
 * Uses [FakeSharedPreferences] for storage (no Robolectric needed) and an
 * injectable clock to deterministically control TTL expiry.
 *
 * Covers the three spec scenarios:
 * - Cache hit (within TTL) → not expired
 * - Cache expired, refresh succeeds → replaces cache
 * - Cache expired, refresh fails → stale data served best-effort
 */
class IncidenciasCacheTest {

    private lateinit var prefs: FakeSharedPreferences
    private var fakeClock = 1_000_000L

    @Before
    fun setup() {
        prefs = FakeSharedPreferences()
        fakeClock = 1_000_000L
    }

    private fun sampleIncidencia(text: String = "Test incidencia") = Incidencia(
        active = true,
        stopped = false,
        delayed = false,
        affectedLines = listOf("L1"),
        incidentTypes = listOf("Retrasos"),
        text = text,
        sources = listOf("Twitter"),
        startTimestamp = "2026-01-01T00:00:00Z"
    )

    private fun cache() = IncidenciasCache(prefs, clock = { fakeClock })

    // ─── No cache ─────────────────────────────────────────────────────────

    @Test
    fun `no cache isExpired returns true`() {
        assertThat(cache().isExpired()).isTrue()
    }

    @Test
    fun `no cache getCached returns null`() {
        assertThat(cache().getCached()).isNull()
    }

    // ─── Fresh cache (within TTL) ─────────────────────────────────────────

    @Test
    fun `fresh cache within TTL isExpired returns false`() {
        val cache = cache()
        cache.save(listOf(sampleIncidencia()))

        // Advance 60s — still within 120s default TTL
        fakeClock += 60_000L
        assertThat(cache.isExpired()).isFalse()
    }

    @Test
    fun `cache at exactly TTL boundary is NOT expired`() {
        val cache = cache()
        cache.save(listOf(sampleIncidencia()))

        // Exactly 120000ms — the check uses > (strict), not >=
        fakeClock += 120_000L
        assertThat(cache.isExpired()).isFalse()
    }

    @Test
    fun `fresh cache getCached returns saved data`() {
        val cache = cache()
        val saved = listOf(
            sampleIncidencia(text = "First"),
            sampleIncidencia(text = "Second")
        )
        cache.save(saved)

        val retrieved = cache.getCached()
        assertThat(retrieved).isNotNull()
        assertThat(retrieved).hasSize(2)
        assertThat(retrieved!![0].text).isEqualTo("First")
        assertThat(retrieved[1].text).isEqualTo("Second")
    }

    // ─── Expired cache (past TTL) ─────────────────────────────────────────

    @Test
    fun `expired cache past TTL isExpired returns true`() {
        val cache = cache()
        cache.save(listOf(sampleIncidencia()))

        // Advance past 120s TTL
        fakeClock += 121_000L
        assertThat(cache.isExpired()).isTrue()
    }

    @Test
    fun `expired cache getCached still returns stale data`() {
        // getCached does NOT check expiry — caller decides whether to use stale
        val cache = cache()
        cache.save(listOf(sampleIncidencia()))

        fakeClock += 600_000L // Way past TTL
        assertThat(cache.isExpired()).isTrue()
        assertThat(cache.getCached()).isNotNull()
        assertThat(cache.getCached()).hasSize(1)
    }

    // ─── Cache replacement (refresh succeeds) ─────────────────────────────

    @Test
    fun `save overwrites previous data`() {
        val cache = cache()
        cache.save(listOf(sampleIncidencia(text = "First")))
        cache.save(listOf(sampleIncidencia(text = "Second")))

        val retrieved = cache.getCached()
        assertThat(retrieved).hasSize(1)
        assertThat(retrieved!![0].text).isEqualTo("Second")
    }

    @Test
    fun `save with empty list is stored`() {
        val cache = cache()
        cache.save(emptyList())

        assertThat(cache.getCached()).isNotNull()
        assertThat(cache.getCached()).isEmpty()
        assertThat(cache.isExpired()).isFalse()
    }

    // ─── Stale-on-failure scenario ────────────────────────────────────────

    @Test
    fun `stale cache served when expired after both endpoints fail`() {
        // Simulate: cache was fresh at T0, time advanced, both endpoints failed
        val cache = cache()
        cache.save(listOf(sampleIncidencia(text = "Stale data")))

        // Time advances past TTL
        fakeClock += 300_000L
        assertThat(cache.isExpired()).isTrue()

        // getCached still returns the stale data for best-effort serving
        val stale = cache.getCached()
        assertThat(stale).isNotNull()
        assertThat(stale!![0].text).isEqualTo("Stale data")
    }

    // ─── Process death simulation ─────────────────────────────────────────

    @Test
    fun `cache survives process death via SharedPreferences persistence`() {
        // Save with one cache instance (simulates first process)
        val cache1 = cache()
        cache1.save(listOf(sampleIncidencia()))

        // Create a NEW cache instance with the same prefs (simulates process restart)
        val cache2 = IncidenciasCache(prefs, clock = { fakeClock })
        assertThat(cache2.isExpired()).isFalse()

        val retrieved = cache2.getCached()
        assertThat(retrieved).isNotNull()
        assertThat(retrieved!![0].text).isEqualTo("Test incidencia")
    }

    // ─── Corrupted data ───────────────────────────────────────────────────

    @Test
    fun `getCached returns null for corrupted JSON`() {
        // Inject corrupted data with the internal key name
        prefs.edit()
            .putString("incidencias_data", "this is not valid JSON")
            .putLong("incidencias_timestamp", fakeClock)
            .apply()

        assertThat(cache().getCached()).isNull()
    }

    // ─── Custom TTL ───────────────────────────────────────────────────────

    @Test
    fun `custom TTL respects configured value`() {
        val cache = IncidenciasCache(prefs, clock = { fakeClock }, ttlMillis = 5_000L)
        cache.save(listOf(sampleIncidencia()))

        fakeClock += 4_000L  // Within custom 5s TTL
        assertThat(cache.isExpired()).isFalse()

        fakeClock += 2_000L  // Past custom 5s TTL (total 6s)
        assertThat(cache.isExpired()).isTrue()
    }

    @Test
    fun `zero TTL always expired after save`() {
        val cache = IncidenciasCache(prefs, clock = { fakeClock }, ttlMillis = 0L)
        cache.save(listOf(sampleIncidencia()))

        // Even 1ms past save time is expired with 0 TTL
        fakeClock += 1L
        assertThat(cache.isExpired()).isTrue()
    }

    // ─── Full serialization round-trip ────────────────────────────────────

    @Test
    fun `incidencia with all fields survives save and getCached round-trip`() {
        val original = listOf(
            Incidencia(
                active = true,
                stopped = true,
                delayed = false,
                affectedLines = listOf("L1", "L4", "L9"),
                incidentTypes = listOf("Circulación Interrumpida"),
                text = "Servicio interrumpido",
                sources = listOf("FGV", "Twitter"),
                startTimestamp = "2026-07-11T08:00:00Z",
                aiClassification = null
            )
        )
        val cache = cache()
        cache.save(original)

        val retrieved = cache.getCached()
        assertThat(retrieved).isNotNull()
        assertThat(retrieved!![0].active).isTrue()
        assertThat(retrieved[0].stopped).isTrue()
        assertThat(retrieved[0].affectedLines).containsExactly("L1", "L4", "L9")
        assertThat(retrieved[0].text).isEqualTo("Servicio interrumpido")
        assertThat(retrieved[0].startTimestamp).isEqualTo("2026-07-11T08:00:00Z")
    }
}
