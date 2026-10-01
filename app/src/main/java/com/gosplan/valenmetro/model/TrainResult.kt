package com.gosplan.valenmetro.model

/**
 * Classification of error reasons for [TrainResult.Error].
 *
 * Used to differentiate user-facing messages: "service ended" (normal after ~23:30),
 * "no data" (API + GTFS both failed), "stale data" (GTFS expired), etc.
 */
enum class ErrorReason {
    /** Metro service has ended for the day (normal, expected after closing time). */
    SERVICE_ENDED,

    /** No trains found for the requested stop/date (but service exists). */
    NO_DATA,

    /** MetroAPI station is closed (abierta=false). */
    STATION_CLOSED,

    /** Both API and GTFS fallback failed to produce data. */
    NETWORK_ERROR,

    /** GTFS calendar_dates has expired (today > last date in feed). */
    STALE_DATA,

    /**
     * Today is absent from the bundled GTFS calendar_dates feed (a gap
     * inside the feed's date range — e.g. 2026-09-28..10-01). Distinct from
     * [SERVICE_ENDED]: the schedule data for this date simply does not
     * exist in the feed, so claiming "service has ended" would be wrong.
     */
    CALENDAR_GAP,

    /** Catch-all for unexpected errors. */
    UNKNOWN
}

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
     * @property trains    Predictions sorted by arrival time, limited to the requested count.
     * @property fetchedAt Epoch milliseconds when this data was obtained from the API.
     *                     Used as the reference point for the client-side countdown timer
     *                     that recalculates displayed minutes every second between refreshes.
     */
    data class RealTime(
        val trains: List<Train>,
        val fetchedAt: Long = System.currentTimeMillis()
    ) : TrainResult()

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
     * @property reason   Human-readable explanation for logging/debugging.
     * @property errorType Classification of the error for user-facing messages.
     */
    data class Error(
        val reason: String,
        val errorType: ErrorReason = ErrorReason.UNKNOWN
    ) : TrainResult()
}
