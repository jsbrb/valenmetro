package com.gosplan.valenmetro.routing

import com.gosplan.valenmetro.model.Route
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.StopTime
import com.gosplan.valenmetro.model.Trip

/**
 * One selectable direction of a line: a [headsign] (the destination stop the
 * rider sees on the train) and the ordered stop chain of the longest trip
 * heading there — longest because partial services would truncate the route.
 */
data class LineDestination(
    val headsign: String,
    val stops: List<Stop>
)

/**
 * A numbered line of the network (L1..L10) with its official colors and its
 * selectable destinations. Branched lines (L1, L2, L3, L4, L6, L9) surface
 * their branches naturally: each destination chip carries its own stop chain.
 */
data class LineInfo(
    val number: String,
    val colors: List<String>,
    val destinations: List<LineDestination>
)

/**
 * Builds the line catalog from parsed GTFS data. Pure JVM logic — unit-testable
 * with the real bundled feed (see LineCatalogTest).
 *
 * Grouping: trips are grouped by their route's short name (the line number a
 * rider recognizes: "1", "3"...). Destinations are grouped by trip headsign
 * (the feed's headsign is the destination stop's name). Colors are the
 * distinct route colors of the line's variants — branched lines ship two
 * (e.g. L1 yellow/pink, L3 blue/red airport branch).
 */
object LineCatalog {

    fun build(
        routes: Map<String, Route>,
        trips: Map<String, Trip>,
        stopTimesByTrip: Map<String, List<StopTime>>,
        stops: List<Stop>
    ): List<LineInfo> {
        val stopsById = stops.associateBy { it.id }
        val lineNumbers = routes.values.map { it.shortName }.distinct()
            .sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }

        return lineNumbers.map { number ->
            val lineTrips = trips.values.filter {
                routes[it.routeId]?.shortName == number
            }
            val colors = lineTrips.mapNotNull { routes[it.routeId]?.color }
                .filter { it.isNotBlank() }
                .distinct()

            // Representative trip per headsign: the one with the most stops.
            val byHeadsign = linkedMapOf<String, List<StopTime>>()
            for (trip in lineTrips) {
                val chain = stopTimesByTrip[trip.id] ?: continue
                val current = byHeadsign[trip.headsign]
                if (current == null || chain.size > current.size) {
                    byHeadsign[trip.headsign] = chain
                }
            }

            val destinations = byHeadsign.map { (headsign, chain) ->
                val chainStops = chain.mapNotNull { stopsById[it.stopId] }
                LineDestination(headsign = displayHeadsign(headsign, stops), stops = chainStops)
            }.sortedWith(compareByDescending<LineDestination> { it.stops.size }.thenBy { it.headsign })

            // Terminus filter: partial services (trips ending mid-line, e.g.
            // "Marítim - Alameda" on L5) would pollute the destination chips.
            // A destination is real only when no trip of the line passes
            // THROUGH it — i.e., it never appears strictly interior (neither
            // origin nor destination) in any trip of the line. Keep the
            // top-2 fallback for degenerate feeds.
            val intermediate = lineTrips
                .flatMap { stopTimesByTrip[it.id].orEmpty().drop(1).dropLast(1) }
                .mapTo(mutableSetOf()) { it.stopId }
            val terminals = destinations.filter { dest ->
                val endId = dest.stops.lastOrNull()?.id
                endId == null || endId !in intermediate
            }
            val finalDestinations = if (terminals.size >= 2) terminals
            else destinations.take(2)

            LineInfo(number = number, colors = colors, destinations = finalDestinations)
        }
    }

    /**
     * Trip headsigns in this feed are the destination stop's raw name. When it
     * matches a bundled stop, use that stop's canonical name so the chip reads
     * exactly like every other station label; otherwise fall back to the
     * raw headsign uppercased.
     */
    private fun displayHeadsign(headsign: String, stops: List<Stop>): String {
        val match = stops.firstOrNull { it.name.equals(headsign, ignoreCase = true) }
        return match?.name?.uppercase() ?: headsign.uppercase()
    }
}
