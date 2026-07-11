package com.gosplan.valenmetro.model

/**
 * Unified domain model for a train prediction, used by both real-time and
 * scheduled data sources.
 *
 * This model normalizes data from two independent systems into a single shape:
 * - GTFS (offline scheduled): line from route short name, arrival as wall-clock "HH:mm"
 * - MetroAPI (real-time): line as bare int, arrival as countdown seconds
 *
 * @property line         Line code (e.g. "1", "3", "9"). Normalized without "L" prefix.
 * @property destination  Destination station name (headsign).
 * @property minutes      Minutes until arrival (0 = arriving now). Primary sort key for the UI.
 * @property arrivalTime  Wall-clock arrival time formatted as "HH:mm".
 * @property routeColor   Hex color string from GTFS routes.txt (e.g. "#FFCD00").
 *                        Empty string when the value is not available (real-time data
 *                        carries no route color; the UI layer resolves it from GTFS).
 * @property trainId      Real-time train unit number from MetroAPI, or null for GTFS data.
 */
data class Train(
    val line: String,
    val destination: String,
    val minutes: Int,
    val arrivalTime: String,
    val routeColor: String = "",
    val trainId: Int? = null
)
