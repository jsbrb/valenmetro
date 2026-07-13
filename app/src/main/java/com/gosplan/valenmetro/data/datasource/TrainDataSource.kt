package com.gosplan.valenmetro.data.datasource

import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.TrainResult

/**
 * Abstraction over train prediction data acquisition.
 *
 * The repository composes two implementations:
 * - [RemoteMetroApiDataSource] — online-first, real-time data from MetroAPI
 * - [LocalGtfsDataSource] — wraps the existing offline GTFS parser (unchanged)
 *
 * Both return [TrainResult] so the caller always knows the provenance of the
 * data it receives. A blank or empty result state is impossible by construction.
 */
interface TrainDataSource {

    /**
     * Returns all stops available from this source, sorted alphabetically.
     */
    suspend fun getStops(): List<Stop>

    /**
     * Returns the next trains arriving at the given stop.
     *
     * @param stopId GTFS stop_id for local source, or MetroAPI :parada id for remote.
     * @param limit  Maximum number of predictions to return.
     * @return [TrainResult] variant — never null.
     */
    suspend fun getNextTrains(stopId: Int, limit: Int = 10): TrainResult

    /**
     * Preloads any data required before [getStops] / [getNextTrains] can serve
     * requests. Default no-op — sources with nothing to preload need not override.
     *
     * [LocalGtfsDataSource] overrides this to load GTFS routes/trips/calendar/stops
     * into memory. [RemoteMetroApiDataSource] has no preload step.
     */
    suspend fun loadData() {}

    /**
     * Returns the set of line codes serving the given stop.
     *
     * Used by the UI layer to classify incidencias into per-stop vs. hidden.
     * Returns an empty set by default — only [LocalGtfsDataSource] can resolve
     * this from GTFS route data.
     *
     * @param stopId GTFS stop_id.
     * @return Line codes as strings (e.g. `setOf("1", "3", "7")`).
     */
    suspend fun getLinesForStop(stopId: Int): Set<String> = emptySet()
}
