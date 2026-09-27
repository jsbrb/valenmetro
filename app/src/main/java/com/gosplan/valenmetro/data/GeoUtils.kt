package com.gosplan.valenmetro.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure geographic helpers with no Android dependencies, unit-testable on the JVM.
 */
object GeoUtils {

    /** IUGG mean Earth radius, in meters. */
    private const val EARTH_RADIUS_METERS = 6371008.8

    /**
     * Returns the straight-line ("great-circle") distance in meters between
     * two points given as WGS-84 decimal degrees, using the haversine formula.
     *
     * This is the shortest path over the Earth's surface, NOT walking or
     * transit distance — exactly what "nearest station" ranking needs. For
     * the short distances within the Valencia metro network the error versus
     * an ellipsoidal model is well under 0.5%.
     */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(a))
    }
}
