package com.example.metro_torrent.data

import android.content.Context
import com.example.metro_torrent.model.CalendarDate
import com.example.metro_torrent.model.NextTrain
import com.example.metro_torrent.model.Route
import com.example.metro_torrent.model.Stop
import com.example.metro_torrent.model.StopTime
import com.example.metro_torrent.model.Trip
import com.example.metro_torrent.parser.GtfsParser
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Business logic layer: loads GTFS data and calculates next trains.
 *
 * The repository loads data once (routes, trips, calendar_dates into memory),
 * then streams stop_times on each query to find upcoming departures.
 */
class TrainRepository(private val context: Context) {

    private var routes: Map<String, Route> = emptyMap()
    private var trips: Map<String, Trip> = emptyMap()
    private var calendarDates: List<CalendarDate> = emptyList()
    private var _stops: List<Stop> = emptyList()
    private var isLoaded = false

    /**
     * Loads all GTFS data into memory (except stop_times, which is streamed per query).
     * Must be called before [getNextTrains].
     */
    suspend fun loadData() {
        routes = GtfsParser.parseRoutes(context)
        trips = GtfsParser.parseTrips(context)
        calendarDates = GtfsParser.parseCalendarDates(context)
        _stops = GtfsParser.parseStops(context)
        isLoaded = true
    }

    /**
     * Returns all stops sorted alphabetically by name.
     */
    fun getStops(): List<Stop> = _stops

    /**
     * Returns the next [limit] trains arriving at the given stop.
     *
     * @param stopId GTFS stop_id (17 for Torrent, 107 for Torrent Avinguda)
     * @param limit Max trains to return (default 10)
     * @return List of [NextTrain] sorted by arrival time, only future trains
     */
    fun getNextTrains(stopId: Int, limit: Int = 10): List<NextTrain> {
        if (!isLoaded) return emptyList()

        val today = LocalDate.now()
        val todayStr = today.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val nowSeconds = currentSecondsSinceMidnight()

        // Step 1: Get active service_ids for today
        val activeServiceIds = calendarDates
            .filter { it.date == todayStr && it.exceptionType == 1 }
            .map { it.serviceId }
            .toSet()

        if (activeServiceIds.isEmpty()) return emptyList()

        // Step 2: Get active trip_ids for those services
        val activeTrips = trips.values.filter { it.serviceId in activeServiceIds }
        val activeTripIds = activeTrips.map { it.id }.toSet()

        if (activeTripIds.isEmpty()) return emptyList()

        // Step 3: Stream stop_times for our stop and active trips
        val stopTimes = GtfsParser.parseStopTimesForStops(
            context,
            setOf(stopId),
            activeTripIds
        )

        // Step 4: Build NextTrain list, filter future, sort, limit
        return stopTimes
            .mapNotNull { st ->
                val trip = trips[st.tripId] ?: return@mapNotNull null
                val route = routes[trip.routeId] ?: return@mapNotNull null

                // Calculate minutes remaining
                val minutesRemaining = ((st.arrivalSeconds - nowSeconds) / 60)

                // Only future trains (more than -1 minutes — allow trains arriving now)
                if (minutesRemaining < 0) return@mapNotNull null

                NextTrain(
                    line = route.shortName,
                    destination = trip.headsign,
                    minutes = minutesRemaining,
                    routeColor = route.color,
                    arrivalTimeFormatted = GtfsParser.formatSecondsToTime(st.arrivalSeconds)
                )
            }
            .sortedWith(compareBy({ it.minutes }, { it.arrivalTimeFormatted }))
            .take(limit)
    }

    /**
     * Returns current time as seconds since midnight.
     */
    private fun currentSecondsSinceMidnight(): Int {
        val now = java.util.Calendar.getInstance()
        return now.get(java.util.Calendar.HOUR_OF_DAY) * 3600 +
                now.get(java.util.Calendar.MINUTE) * 60 +
                now.get(java.util.Calendar.SECOND)
    }
}
