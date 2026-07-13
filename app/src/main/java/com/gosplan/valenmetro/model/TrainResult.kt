package com.gosplan.valenmetro.model

/**
 * Sealed result type representing the provenance of train arrival data.
 *
 * Every call to [com.gosplan.valenmetro.data.datasource.TrainDataSource.getNextTrains]
 * MUST return one of these variants — never null or a bare list. This makes
 * data provenance explicit and impossible to ignore at the call site.
 *
 * @see com.gosplan.valenmetro.data.datasource.TrainDataSource
 */
sealed class TrainResult {

    /**
     * Real-time data fetched live from MetroAPI (estado gate passed).
     *
     * @property trains Predictions sorted by arrival time, limited to the requested count.
     */
    data class RealTime(val trains: List<Train>) : TrainResult()

    /**
     * Scheduled data from the bundled offline GTFS feed.
     *
     * Used as the fallback when the remote source is unavailable (no network,
     * HTTP error, station closed, parse error) or when the feature flag is off.
     *
     * @property trains Predictions sorted by arrival time, limited to the requested count.
     */
    data class Scheduled(val trains: List<Train>) : TrainResult()

    /**
     * Both sources failed to produce data.
     *
     * @property reason Human-readable explanation for logging/debugging.
     */
    data class Error(val reason: String) : TrainResult()
}
