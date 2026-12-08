package com.gosplan.valenmetro.model

/**
 * A physical metro station from GTFS stops.txt.
 *
 * [lat]/[lon] are WGS-84 decimal degrees. The 0.0 default exists only so
 * test doubles and legacy callers keep compiling; [com.gosplan.valenmetro.parser.GtfsParser]
 * always fills real coordinates from stops.txt (all 144 bundled rows have them).
 */
data class Stop(
    val id: Int,
    val name: String,
    val lat: Double = 0.0,
    val lon: Double = 0.0
)
