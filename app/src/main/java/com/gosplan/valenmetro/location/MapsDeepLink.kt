package com.gosplan.valenmetro.location

import java.util.Locale

/**
 * Builds Google Maps universal cross-platform URLs
 * (https://developers.google.com/maps/documentation/urls/get-started).
 *
 * These deep links open the Maps app (or fall back to the browser) without
 * any API key or extra dependency.
 */
object MapsDeepLink {

    /**
     * URL for walking directions from one point to another.
     *
     * Coordinates are formatted with [Locale.US] to guarantee URL-safe
     * decimal dots regardless of the system locale (es/ca use commas).
     */
    fun walkingDirectionsUrl(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double
    ): String {
        fun c(value: Double) = String.format(Locale.US, "%.6f", value)
        return "https://www.google.com/maps/dir/?api=1" +
            "&origin=${c(fromLat)},${c(fromLon)}" +
            "&destination=${c(toLat)},${c(toLon)}" +
            "&travelmode=walking"
    }
}
