package com.gosplan.valenmetro.data.datasource

import android.content.Context
import com.gosplan.valenmetro.model.CalendarDate
import com.gosplan.valenmetro.model.ErrorReason
import com.gosplan.valenmetro.model.Route
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.StopTime
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import com.gosplan.valenmetro.model.Trip
import com.gosplan.valenmetro.parser.GtfsParser
import java.time.format.DateTimeFormatter

/**
 * Local data source wrapping the existing offline GTFS parser.
 *
 * Implements [TrainDataSource] by delegating to the stateless [GtfsParser] object.
 * The parser itself is NOT modified — this class is the injectable seam that
 * adapts GTFS data to the [TrainResult.Scheduled] contract.
 *
 * GTFS state (routes, trips, calendar dates, stops) is loaded once via [loadData]
 * and held in memory. Stop times are streamed per query (~262K lines, too large
 * to cache).
 *
 * @param context Android context used to access bundled assets/gtfs/ files.
 * @param clock   Epoch-millis time source, injectable for deterministic tests.
 *                Defaults to the wall clock; the production behavior is
 *                unchanged (same system default zone as the previous
 *                `LocalDate.now()` / `Calendar.getInstance()` pair, but read
 *                once per query instead of twice — removing a midnight-crossing
 *                micro-race between date and time-of-day).
 */
class LocalGtfsDataSource(
    private val context: Context,
    private val clock: () -> Long = System::currentTimeMillis
) : TrainDataSource {

    companion object {
        /** GTFS calendar date format (yyyyMMdd). */
        private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    }

    private var routes: Map<String, Route> = emptyMap()
    private var trips: Map<String, Trip> = emptyMap()
    private var calendarDates: List<CalendarDate> = emptyList()
    private var stops: List<Stop> = emptyList()
    private var stopTimesIndex: Map<Int, List<StopTime>> = emptyMap()
    private var isLoaded = false

    /**
     * Preloads routes, trips, calendar dates, stops, and stop_times index into memory.
     *
     * Must be called before [getStops] or [getNextTrains]. The stop_times index
     * is built once to enable O(1) lookups per stop instead of scanning the
     * entire file on every query.
     */
    override suspend fun loadData() {
        routes = GtfsParser.parseRoutes(context)
        trips = GtfsParser.parseTrips(context)
        calendarDates = GtfsParser.parseCalendarDates(context)
        stops = GtfsParser.parseStops(context)
        stopTimesIndex = GtfsParser.parseStopTimesIndex(context)
        isLoaded = true
    }

    /**
     * Returns all stops from the GTFS feed, sorted alphabetically by name.
     *
     * Returns an empty list if [loadData] has not been called.
     */
    override suspend fun getStops(): List<Stop> = stops

    /**
     * Returns the set of line codes (route short names) serving the given stop.
     *
     * Uses the pre-built stop_times index for O(1) lookup per stop.
     * This enables per-stop incidencia classification — only incidents affecting
     * lines that actually serve this station are shown in the per-stop section.
     *
     * @param stopId GTFS stop_id.
     * @return Line codes as strings (e.g. `setOf("1", "3", "7")`), or empty set
     *         if data is not loaded or no trips serve this stop.
     */
    override suspend fun getLinesForStop(stopId: Int): Set<String> {
        if (!isLoaded) return emptySet()

        val stopTimes = stopTimesIndex[stopId] ?: return emptySet()

        return stopTimes.mapNotNull { st ->
            val trip = trips[st.tripId]
            val route = trip?.let { routes[it.routeId] }
            route?.shortName
        }.toSet()
    }

    /**
     * Returns the next scheduled trains from the bundled GTFS feed.
     *
     * @param stopId GTFS stop_id (e.g. 17 for Torrent, 107 for Torrent Avinguda).
     * @param limit  Maximum number of trains to return.
     * @return [TrainResult.Scheduled] with predictions sorted by arrival time,
     *         or [TrainResult.Error] if data is not loaded, no service runs today,
     *         or no future trains are found.
     */
    override suspend fun getNextTrains(stopId: Int, limit: Int): TrainResult {
        if (!isLoaded) {
            return TrainResult.Error("GTFS data not loaded", ErrorReason.NETWORK_ERROR)
        }

        val now = java.time.Instant.ofEpochMilli(clock())
            .atZone(java.time.ZoneId.systemDefault())
        val todayStr = now.toLocalDate().format(DATE_FORMAT)
        val nowSeconds = now.toLocalTime().toSecondOfDay()

        // Step 0: Check if GTFS data has expired (today > last date in calendar_dates)
        val maxDate = calendarDates.maxOfOrNull { it.date }
        if (maxDate != null && todayStr > maxDate) {
            return TrainResult.Error("GTFS data expired: today=$todayStr > max=$maxDate", ErrorReason.STALE_DATA)
        }

        // Step 1: Get active service_ids for today
        val activeServiceIds = calendarDates
            .filter { it.date == todayStr && it.exceptionType == 1 }
            .map { it.serviceId }
            .toSet()

        if (activeServiceIds.isEmpty()) {
            // Today LISTED in calendar_dates (only removals) → service
            // genuinely does not run today. Today completely ABSENT → the
            // bundled feed has no schedule data for this date (documented
            // gap), which is not the same as "service ended".
            val todayListed = calendarDates.any { it.date == todayStr }
            return if (todayListed) {
                TrainResult.Error("No active service for $todayStr", ErrorReason.SERVICE_ENDED)
            } else {
                TrainResult.Error(
                    "No calendar data for $todayStr (feed gap)",
                    ErrorReason.CALENDAR_GAP
                )
            }
        }

        // Step 2: Get active trip_ids for those services
        val activeTrips = trips.values.filter { it.serviceId in activeServiceIds }
        val activeTripIds = activeTrips.map { it.id }.toSet()

        if (activeTripIds.isEmpty()) {
            return TrainResult.Error("No active trips for $todayStr", ErrorReason.SERVICE_ENDED)
        }

        // Step 3: Get stop_times from index (O(1) lookup) and filter by active trips
        val allStopTimes = stopTimesIndex[stopId] ?: emptyList()
        val stopTimes = allStopTimes.filter { it.tripId in activeTripIds }

        // Step 4: Build Train list, filter future, sort, limit
        val trains = stopTimes
            .mapNotNull { st ->
                val trip = trips[st.tripId] ?: return@mapNotNull null
                val route = routes[trip.routeId] ?: return@mapNotNull null

                val minutesRemaining = ((st.arrivalSeconds - nowSeconds) / 60)

                // Only future trains (allow trains arriving now)
                if (minutesRemaining < 0) return@mapNotNull null

                Train(
                    line = route.shortName,
                    destination = trip.headsign,
                    minutes = minutesRemaining,
                    arrivalTime = GtfsParser.formatSecondsToTime(st.arrivalSeconds),
                    routeColor = route.color,
                    trainId = null
                )
            }
            .sortedWith(compareBy({ it.minutes }, { it.arrivalTime }))
            .take(limit)

        return if (trains.isEmpty()) {
            TrainResult.Error("No scheduled trains for stop $stopId", ErrorReason.NO_DATA)
        } else {
            TrainResult.Scheduled(trains)
        }
    }
}
