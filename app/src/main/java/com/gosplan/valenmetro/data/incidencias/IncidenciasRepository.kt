package com.gosplan.valenmetro.data.incidencias

import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.IncidenciaDisplay
import com.gosplan.valenmetro.network.MetroApi
import com.gosplan.valenmetro.network.dto.toIncidencias
import kotlinx.coroutines.CancellationException

/**
 * Classified incidencias ready for UI rendering.
 *
 * @property globalBanner Incidents affecting the whole network (stopped service
 *                        or ≥3 lines). Shown in a global banner visible across
 *                        all station views.
 * @property perStop      Incidents relevant only to the currently selected stop.
 *                        Shown in a dedicated per-stop section.
 */
data class IncidenciasDisplay(
    val globalBanner: List<Incidencia>,
    val perStop: List<Incidencia>
) {
    companion object {
        val EMPTY = IncidenciasDisplay(emptyList(), emptyList())
    }
}

/**
 * Repository for service-disruption (incidencias) data.
 *
 * Implements the dual-endpoint fallback with local caching required by the spec:
 *
 * 1. **Cache hit (within TTL)** → return cached data, no network call.
 * 2. **Try `/v2/incidencias`** → map to domain → cache → return.
 * 3. **Fallback to `/incidencias/parse`** → map to domain → cache → return.
 * 4. **Both endpoints fail** → return stale cached data (best-effort), or empty.
 *
 * The deprecated `/tweets/incidencias` endpoint is NOT queried.
 *
 * @param api    The configured [MetroApi] service.
 * @param cache  SharedPreferences-backed cache with 120s TTL.
 * @param auditLogger Optional incident audit logger. Defaults to a no-op so
 *                    callers that do not care about auditing (e.g. unit tests)
 *                    can keep using the two-argument constructor.
 */
open class IncidenciasRepository(
    private val api: MetroApi,
    private val cache: IncidenciasCache,
    private val auditLogger: IncidentAuditLogger = NoopIncidentAuditLogger
) {

    /**
     * Fetches active incidencias and classifies them for display.
     *
     * @param activeStopLines Line codes serving the currently selected stop
     *                        (e.g. `setOf("1", "3", "9")`). Both "L1" and "1"
     *                        forms work — normalization happens inside
     *                        [classifyIncidencia].
     * @return Classified incidencias split into global banner and per-stop lists.
     */
    open suspend fun getIncidencias(activeStopLines: Set<String>): IncidenciasDisplay {
        val raw = fetchRawIncidencias()
        return classify(raw, activeStopLines)
    }

    /**
     * Returns the raw (unclassified) cached incidencias without making any
     * network call, regardless of TTL status.
     *
     * Useful for testing and for UI scenarios that want to show cached data
     * instantly while a background refresh is in progress.
     */
    fun getCachedIncidencias(): List<Incidencia> = cache.getCached() ?: emptyList()

    // ───────────────────────────────────────────────────────────────────────
    // Internal: fetch with fallback chain
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Fetches raw incidencias using the cache + dual-endpoint fallback chain.
     *
     * Flow:
     * 1. If cache is fresh (within TTL) → return cached data, skip network.
     * 2. Try `/v2/incidencias` → on success, cache and return.
     * 3. On failure, try `/incidencias/parse` → on success, cache and return.
     * 4. On both failures → return stale cache (best-effort) or empty list.
     *
     * [CancellationException] is explicitly re-thrown to preserve structured
     * concurrency — coroutine cancellation MUST NOT be swallowed by the
     * fallback wrapper.
     */
    private suspend fun fetchRawIncidencias(): List<Incidencia> {
        // Step 1: Cache hit within TTL → no network call
        if (!cache.isExpired()) {
            cache.getCached()?.let { return it }
        }

        // Step 2: Try primary V2 endpoint
        val v2Result = safeApiCall { api.getIncidenciasV2() }
        if (v2Result != null) {
            // Tag provenance for the audit logger. Option A (model field) chosen
            // over a heuristic because it is exact and survives the cache round-trip.
            val incidencias = v2Result.toIncidencias().map { it.copy(sourceEndpoint = SOURCE_V2) }
            cache.save(incidencias)
            return incidencias
        }

        // Step 3: Fallback to parse endpoint
        val parseResult = safeApiCall { api.getIncidenciasParse() }
        if (parseResult != null) {
            val incidencias = parseResult.toIncidencias().map { it.copy(sourceEndpoint = SOURCE_PARSE) }
            cache.save(incidencias)
            return incidencias
        }

        // Step 4: Both failed → stale cache best-effort
        return cache.getCached() ?: emptyList()
    }

    /**
     * Wraps a suspend API call, returning null on any transport failure.
     *
     * [CancellationException] is re-thrown — this is critical for coroutine
     * correctness. Using plain `runCatching` here would swallow cancellation
     * and break structured concurrency.
     */
    private suspend fun <T> safeApiCall(block: suspend () -> T): T? {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // ───────────────────────────────────────────────────────────────────────
    // Internal: classification
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Classifies raw incidencias into global banner and per-stop lists.
     *
     * Uses [classifyDetailed] to determine the display category for each
     * incident based on the active stop's lines, and records the raw incident
     * plus its decision code in the [auditLogger] before routing it.
     */
    private fun classify(
        raw: List<Incidencia>,
        activeStopLines: Set<String>
    ): IncidenciasDisplay {
        val globalBanner = mutableListOf<Incidencia>()
        val perStop = mutableListOf<Incidencia>()

        for (incidencia in raw) {
            val result = classifyDetailed(incidencia, activeStopLines)
            // Audit the raw incident and its decision. Failures are swallowed
            // inside the logger, so this can never break classification.
            auditLogger.log(incidencia, result.decision, incidencia.sourceEndpoint)
            when (result.display) {
                IncidenciaDisplay.GLOBAL_BANNER -> globalBanner.add(incidencia)
                IncidenciaDisplay.PER_STOP -> perStop.add(incidencia)
                IncidenciaDisplay.HIDDEN -> { /* skip */ }
            }
        }

        return IncidenciasDisplay(globalBanner, perStop)
    }

    private companion object {
        /** Provenance tag for incidents sourced from `/v2/incidencias`. */
        private const val SOURCE_V2 = "V2"

        /** Provenance tag for incidents sourced from `/incidencias/parse`. */
        private const val SOURCE_PARSE = "PARSE"
    }
}
