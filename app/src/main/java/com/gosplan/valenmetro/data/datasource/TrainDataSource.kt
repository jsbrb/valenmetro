package com.gosplan.valenmetro.data.datasource

import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.TrainResult

/**
 * Role 1 — answering "which trains come next at this stop?".
 *
 * This is the ONLY role the online source ([RemoteMetroApiDataSource]) can
 * genuinely fulfill. Splitting it out (interface segregation) removed the old
 * awkwardness where the remote had to implement directory methods as silent
 * empty stubs just to satisfy a fat interface.
 */
interface TrainPredictionSource {

    /**
     * Returns the next trains arriving at the given stop.
     *
     * @param stopId GTFS stop_id for the local source; mapped to the MetroAPI
     *               :parada id internally by [RemoteMetroApiDataSource].
     * @param limit  Maximum number of predictions to return.
     * @return [TrainResult] variant — never null.
     */
    suspend fun getNextTrains(stopId: Int, limit: Int = 10): TrainResult
}

/**
 * Role 2 — the GTFS-backed station directory: preloading, listing stops and
 * resolving which lines serve a stop. Only sources with the full static feed
 * ([LocalGtfsDataSource]) implement this; the remote API is not a directory.
 */
interface StopDirectory {

    /**
     * Preloads any data required before [getStops] / [getLinesForStop] can
     * serve requests. [LocalGtfsDataSource] loads GTFS routes/trips/calendar/
     * stops and builds the stop_times index here.
     */
    suspend fun loadData()

    /**
     * Returns all stops available from this source, sorted alphabetically.
     */
    suspend fun getStops(): List<Stop>

    /**
     * Returns the set of line codes serving the given stop.
     *
     * Used by the UI layer to classify incidencias into per-stop vs. hidden.
     *
     * @param stopId GTFS stop_id.
     * @return Line codes as strings (e.g. `setOf("1", "3", "7")`).
     */
    suspend fun getLinesForStop(stopId: Int): Set<String>
}

/**
 * Full provider completing BOTH roles — the contract of
 * [LocalGtfsDataSource], and of test doubles that stand in for it.
 *
 * Kept as a named union so [com.gosplan.valenmetro.data.TrainRepository] can
 * require a complete local source while accepting a predictions-only remote.
 */
interface TrainDataSource : StopDirectory, TrainPredictionSource
