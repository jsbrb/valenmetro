package com.gosplan.valenmetro.location

import com.gosplan.valenmetro.data.GeoUtils
import com.gosplan.valenmetro.model.Stop
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One entry of the "nearest stations" ranking: a [stop] paired with its
 * straight-line distance in meters from the reference point.
 */
data class StationDistance(
    val stop: Stop,
    val distanceMeters: Double
)

/**
 * Pure nearest-station ranking over the GTFS stop list. No Android
 * dependencies — unit-testable on the JVM.
 */
object NearestStationFinder {

    /**
     * Returns the [limit] stops closest to the given point, sorted by
     * great-circle distance ascending.
     *
     * Stops without coordinates (lat AND lon both 0.0 — the parser's
     * fallback for malformed rows) are excluded: they would all tie at
     * whatever distance (0,0) happens to be.
     */
    fun nearestStops(
        stops: List<Stop>,
        lat: Double,
        lon: Double,
        limit: Int = 10
    ): List<StationDistance> = stops.asSequence()
        .filter { !(it.lat == 0.0 && it.lon == 0.0) }
        .map { StationDistance(it, GeoUtils.distanceMeters(lat, lon, it.lat, it.lon)) }
        .sortedBy { it.distanceMeters }
        .take(limit)
        .toList()

    /**
     * Sensible-destination bound for address search: a point counts as a
     * plausible metro destination only when some station lies within
     * [maxMeters] of it. Pure and JVM-testable — used by the trip planner's
     * geocoding filter so a same-named street in a distant city (e.g.
     * "Avenida del Puerto" resolving to Oviedo) is rejected instead of
     * silently producing nonsense "nearest stations".
     */
    fun isWithinNetworkArea(
        stops: List<Stop>,
        lat: Double,
        lon: Double,
        maxMeters: Double
    ): Boolean = nearestStops(stops, lat, lon, limit = 1)
        .firstOrNull()
        ?.let { it.distanceMeters <= maxMeters } == true

    /**
     * Formats a distance for the station list: whole meters below 1 km,
     * one decimal in kilometers above ("640 m", "2,4 km"). Decimal separator
     * follows the system locale (comma in es/ca).
     */
    fun formatDistance(meters: Double): String = when {
        meters < 0 -> "?"
        meters < 1000 -> "${meters.roundToInt()} m"
        else -> String.format(Locale.getDefault(), "%.1f km", meters / 1000)
    }
}
