package com.gosplan.valenmetro.data.datasource

import com.gosplan.valenmetro.data.StopIdMapper
import com.gosplan.valenmetro.model.ErrorReason
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.TrainResult
import com.gosplan.valenmetro.network.MetroApi
import com.gosplan.valenmetro.network.dto.toTrains

/**
 * Remote data source implementing [TrainDataSource] via the MetroAPI service.
 *
 * Implements the health-check gate pattern required by the spec:
 *
 * 1. Map GTFS stop_id → MetroAPI parada id via [StopIdMapper].
 *    If no mapping exists → return [TrainResult.Error] (triggers GTFS fallback).
 * 2. Call [MetroApi.getEstado] — the health-check gate.
 * 3. If station is open AND has predictions → call [MetroApi.getPrevisiones].
 * 4. Return [TrainResult.RealTime] with mapped predictions.
 * 5. If station closed or no predictions → return [TrainResult.Error] (GTFS fallback).
 *
 * Network and transport errors ([com.gosplan.valenmetro.network.MetroApiError]
 * variants) propagate as exceptions — [com.gosplan.valenmetro.data.TrainRepository]
 * catches them and falls back to [LocalGtfsDataSource].
 *
 * @param api The configured [MetroApi] service.
 */
class RemoteMetroApiDataSource(
    private val api: MetroApi
) : TrainDataSource {

    /**
     * Returns an empty list — the remote source does not provide a station
     * directory. The [LocalGtfsDataSource] is the source of truth for the
     * stop list (it reads the full GTFS stops.txt).
     */
    override suspend fun getStops(): List<Stop> = emptyList()

    /**
     * Fetches live train predictions for the given GTFS stop.
     *
     * @param stopId GTFS stop_id — translated to MetroAPI id internally.
     * @param limit  Maximum number of predictions to return.
     * @return [TrainResult.RealTime] on success, or [TrainResult.Error] when
     *         the stop is unmapped, closed, or has no predictions.
     * @throws com.gosplan.valenmetro.network.MetroApiError on transport failures
     *         (caught by the repository's fallback chain).
     */
    override suspend fun getNextTrains(stopId: Int, limit: Int): TrainResult {
        // Step 1: Map GTFS stop_id → MetroAPI parada id
        val apiId = StopIdMapper.toApiId(stopId)
            ?: return TrainResult.Error("No MetroAPI mapping for GTFS stop $stopId", ErrorReason.UNKNOWN)

        // Step 2: Health-check gate — is the station open with live data?
        val estado = api.getEstado(apiId)

        if (!estado.abierta) {
            return TrainResult.Error("Station $apiId is closed (abierta=false)", ErrorReason.STATION_CLOSED)
        }

        if (estado.prediccionesCount <= 0) {
            return TrainResult.Error("Station $apiId has no live predictions (count=0)", ErrorReason.NO_DATA)
        }

        // Step 3: Fetch live predictions
        val previsiones = api.getPrevisiones(apiId)
        val trains = previsiones.toTrains().take(limit)

        return if (trains.isEmpty()) {
            TrainResult.Error("No predictions returned for station $apiId", ErrorReason.NO_DATA)
        } else {
            TrainResult.RealTime(trains)
        }
    }
}
