package com.gosplan.valenmetro.parser

import android.content.Context
import com.gosplan.valenmetro.model.CalendarDate
import com.gosplan.valenmetro.model.Route
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.StopTime
import com.gosplan.valenmetro.model.Trip
import java.io.BufferedReader
import java.io.InputStreamReader
/**
 * Parses GTFS static feed files bundled in assets/gtfs/.
 *
 * Design decisions:
 * - routes and trips are loaded fully into memory (small: ~209 and ~15K entries).
 * - calendar_dates is loaded fully (68 entries).
 * - stop_times is STREAMED via lineSequence() to avoid loading 262K lines into memory.
 *   Only rows matching the target stop IDs and active trip IDs are kept.
 */
object GtfsParser {

    private const val GTFS_PATH = "gtfs"

    // ── Public API ──────────────────────────────────────────────────────

    fun parseRoutes(context: Context): Map<String, Route> {
        val result = mutableMapOf<String, Route>()
        readGtfsFile(context, "routes.txt") { line ->
            val cols = line.split(",")
            if (cols.size >= 7) {
                val route = Route(
                    id = cols[0].trim(),
                    shortName = cols[2].trim(),
                    longName = cols[3].trim(),
                    color = cols[5].trim()
                )
                result[route.id] = route
            }
        }
        return result
    }

    fun parseTrips(context: Context): Map<String, Trip> {
        val result = mutableMapOf<String, Trip>()
        readGtfsFile(context, "trips.txt") { line ->
            val cols = line.split(",")
            if (cols.size >= 5) {
                val trip = Trip(
                    id = cols[2].trim(),
                    routeId = cols[0].trim(),
                    serviceId = cols[1].trim(),
                    headsign = cols[3].trim()
                )
                result[trip.id] = trip
            }
        }
        return result
    }

    fun parseCalendarDates(context: Context): List<CalendarDate> {
        val result = mutableListOf<CalendarDate>()
        readGtfsFile(context, "calendar_dates.txt") { line ->
            val cols = line.split(",")
            if (cols.size >= 3) {
                result.add(
                    CalendarDate(
                        serviceId = cols[0].trim(),
                        date = cols[1].trim(),
                        exceptionType = cols[2].trim().toIntOrNull() ?: 0
                    )
                )
            }
        }
        return result
    }

    /**
     * Streams stop_times.txt and returns only entries for the given stop IDs
     * that also belong to the active trip set.
     *
     * This is the performance-critical method. The file has ~262K lines,
     * so we use bufferedReader().lineSequence() for streaming.
     */
    fun parseStopTimesForStops(
        context: Context,
        stopIds: Set<Int>,
        activeTripIds: Set<String>
    ): List<StopTime> {
        val result = mutableListOf<StopTime>()
        val stopIdStrings = stopIds.map { it.toString() }.toSet()

        context.assets.open("$GTFS_PATH/stop_times.txt").bufferedReader().use { reader ->
            // Skip header
            reader.readLine()
            reader.lineSequence().forEach { line ->
                val cols = line.split(",")
                if (cols.size >= 6) {
                    val stopId = cols[3].trim()
                    val tripId = cols[0].trim()
                    if (stopId in stopIdStrings && tripId in activeTripIds) {
                        val arrivalSec = parseGtfsTimeToSeconds(cols[1].trim())
                        val departureSec = parseGtfsTimeToSeconds(cols[2].trim())
                        result.add(
                            StopTime(
                                tripId = tripId,
                                arrivalSeconds = arrivalSec,
                                departureSeconds = departureSec,
                                stopId = stopId.toInt(),
                                stopSequence = cols[4].trim().toIntOrNull() ?: 0
                            )
                        )
                    }
                }
            }
        }
        return result
    }

    /**
     * Builds an index of all stop_times grouped by stopId.
     *
     * This is used for performance optimization: instead of scanning the entire
     * stop_times.txt file on every query, we build the index once and then
     * lookups are O(1) per stop.
     *
     * @return Map where key is stopId and value is list of StopTime for that stop.
     */
    fun parseStopTimesIndex(context: Context): Map<Int, List<StopTime>> {
        val result = mutableMapOf<Int, MutableList<StopTime>>()

        context.assets.open("$GTFS_PATH/stop_times.txt").bufferedReader().use { reader ->
            // Skip header
            reader.readLine()
            reader.lineSequence().forEach { line ->
                val cols = line.split(",")
                if (cols.size >= 6) {
                    val stopId = cols[3].trim().toIntOrNull() ?: return@forEach
                    val tripId = cols[0].trim()
                    val arrivalSec = parseGtfsTimeToSeconds(cols[1].trim())
                    val departureSec = parseGtfsTimeToSeconds(cols[2].trim())
                    val stopTime = StopTime(
                        tripId = tripId,
                        arrivalSeconds = arrivalSec,
                        departureSeconds = departureSec,
                        stopId = stopId,
                        stopSequence = cols[4].trim().toIntOrNull() ?: 0
                    )
                    result.getOrPut(stopId) { mutableListOf() }.add(stopTime)
                }
            }
        }
        return result
    }

    /**
     * Builds an index of all stop_times grouped by tripId, each list sorted
     * by stop sequence — i.e., the ordered stop chain of every trip.
     *
     * Used by the line-view feature to reconstruct each line's physical
     * route per direction. Loads the full file (~262K StopTimes), same
     * memory scale as [parseStopTimesIndex].
     */
    fun parseStopTimesByTrip(context: Context): Map<String, List<StopTime>> {
        val result = mutableMapOf<String, MutableList<StopTime>>()

        context.assets.open("$GTFS_PATH/stop_times.txt").bufferedReader().use { reader ->
            // Skip header
            reader.readLine()
            reader.lineSequence().forEach { line ->
                val cols = line.split(",")
                if (cols.size >= 6) {
                    val tripId = cols[0].trim()
                    val stopId = cols[3].trim().toIntOrNull() ?: return@forEach
                    val stopTime = StopTime(
                        tripId = tripId,
                        arrivalSeconds = parseGtfsTimeToSeconds(cols[1].trim()),
                        departureSeconds = parseGtfsTimeToSeconds(cols[2].trim()),
                        stopId = stopId,
                        stopSequence = cols[4].trim().toIntOrNull() ?: 0
                    )
                    result.getOrPut(tripId) { mutableListOf() }.add(stopTime)
                }
            }
        }
        return result.mapValues { (_, list) -> list.sortedBy { it.stopSequence } }
    }

    /**
     * Parses stops.txt and returns all stops sorted alphabetically by name.
     *
     * Also reads stop_lat (column 3) and stop_lon (column 4) as decimal
     * degrees. Rows with missing or malformed coordinates fall back to 0.0,
     * matching the error-tolerance convention of the other parse methods.
     */
    fun parseStops(context: Context): List<Stop> {
        val result = mutableListOf<Stop>()
        readGtfsFile(context, "stops.txt") { line ->
            val cols = line.split(",")
            if (cols.size >= 2) {
                val id = cols[0].trim().toIntOrNull()
                if (id != null) {
                    result.add(
                        Stop(
                            id = id,
                            name = cols[1].trim(),
                            lat = cols.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 0.0,
                            lon = cols.getOrNull(3)?.trim()?.toDoubleOrNull() ?: 0.0
                        )
                    )
                }
            }
        }
        return result.sortedBy { it.name.lowercase() }
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    /**
     * Converts a GTFS time string like "06:34:00" or "25:30:00" (past midnight)
     * to total seconds since midnight.
     */
    fun parseGtfsTimeToSeconds(time: String): Int {
        val parts = time.split(":")
        if (parts.size != 3) return 0
        val hours = parts[0].toIntOrNull() ?: 0
        val minutes = parts[1].toIntOrNull() ?: 0
        val seconds = parts[2].toIntOrNull() ?: 0
        return hours * 3600 + minutes * 60 + seconds
    }

    /**
     * Formats total seconds since midnight to "HH:MM" display string.
     */
    fun formatSecondsToTime(totalSeconds: Int): String {
        val hours = (totalSeconds / 3600) % 24
        val minutes = (totalSeconds % 3600) / 60
        return String.format("%02d:%02d", hours, minutes)
    }

    /**
     * Generic GTFS file reader. Skips the header line, then calls [onLine]
     * for each data line.
     */
    private fun readGtfsFile(context: Context, fileName: String, onLine: (String) -> Unit) {
        context.assets.open("$GTFS_PATH/$fileName").bufferedReader().use { reader ->
            // Skip header
            reader.readLine()
            var line: String? = reader.readLine()
            while (line != null) {
                onLine(line)
                line = reader.readLine()
            }
        }
    }
}
