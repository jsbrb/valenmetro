package com.gosplan.valenmetro.data

import com.gosplan.valenmetro.data.datasource.TrainDataSource
import com.gosplan.valenmetro.data.datasource.TrainPredictionSource
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.TrainResult
import kotlinx.coroutines.CancellationException

/**
 * Business logic layer: composes train data sources with an online-first
 * fallback strategy.
 *
 * The repository tries the [remote] source first. On ANY failure — exception,
 * [TrainResult.Error], or null remote — it falls back to the [local] source.
 * This guarantees a non-blank result whenever at least one source can produce
 * data; a blank state is impossible by construction.
 *
 * When [remote] is null (feature flag off), the repository behaves identically
 * to the pre-integration app: pure GTFS, zero network calls.
 *
 * @param remote Online-first predictions source, or null when the MetroAPI
 *               feature flag is disabled. Only the prediction role is needed
 *               here — the station directory always comes from [local].
 * @param local  Offline GTFS fallback data source (full directory + predictions).
 */
class TrainRepository(
    private val remote: TrainPredictionSource?,
    private val local: TrainDataSource
) {

    /**
     * Preloads local GTFS data into memory.
     *
     * Delegates to the local source's [TrainDataSource.loadData]. Routes, trips,
     * calendar dates, and stops are loaded once; stop times are streamed per
     * query.
     */
    suspend fun loadData() {
        local.loadData()
    }

    /**
     * Returns all stops from the local GTFS source.
     *
     * The remote source does not provide a station directory — GTFS stops.txt
     * is the single source of truth for the stop list.
     */
    suspend fun getStops(): List<Stop> = local.getStops()

    /**
     * Returns the set of line codes serving the given stop.
     *
     * Delegates to the local source — only GTFS has route-line metadata.
     * Used by the UI for per-stop incidencia classification.
     */
    suspend fun getLinesForStop(stopId: Int): Set<String> = local.getLinesForStop(stopId)

    /**
     * Returns the next trains for the given stop using an online-first
     * fallback strategy.
     *
     * Fallback logic:
     * 1. If [remote] is null → use [local] directly (flag off, pure GTFS).
     * 2. Try [remote] — on success (RealTime) → return it.
     * 3. If [remote] throws or returns [TrainResult.Error] → fall back to [local].
     * 4. If [local] also fails → its [TrainResult.Error] propagates.
     *
     * [CancellationException] is explicitly re-thrown to preserve structured
     * concurrency — coroutine cancellation MUST NOT be swallowed by the
     * fallback wrapper.
     *
     * @param stopId GTFS stop_id for the local source; mapped to MetroAPI id
     *               internally by the remote source via [com.gosplan.valenmetro.data.StopIdMapper].
     * @param limit  Maximum number of predictions.
     * @return [TrainResult] — never null.
     */
    suspend fun getNextTrains(stopId: Int, limit: Int = 10): TrainResult {
        // Feature flag off or no remote source → pure GTFS
        val remoteSource = remote ?: return local.getNextTrains(stopId, limit)

        // Online-first: try remote, fall back on any failure.
        // Explicit CancellationException catch preserves structured concurrency.
        val remoteResult = try {
            remoteSource.getNextTrains(stopId, limit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        return if (remoteResult != null && remoteResult !is TrainResult.Error) {
            remoteResult
        } else {
            local.getNextTrains(stopId, limit)
        }
    }
}
