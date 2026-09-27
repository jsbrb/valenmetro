package com.gosplan.valenmetro.routing

import com.gosplan.valenmetro.model.Route
import com.gosplan.valenmetro.model.StopTime
import com.gosplan.valenmetro.model.Trip

/**
 * One rideable segment of the network: from a stop to an adjacent stop on
 * a specific line, with the minimum scheduled travel time observed across
 * all trips serving it.
 *
 * [headsignCounts] maps each destination headsign (e.g. "Bétera") to the
 * number of trips traversing the segment with that headsign. A train with
 * ANY of these headsigns moves the rider forward along the segment — this
 * set is what the direction-filtered departure board (T5) matches against.
 */
data class RideEdge(
    val toStop: Int,
    val line: String,
    val seconds: Int,
    val headsignCounts: Map<String, Int>
)

/**
 * Stop-level routing graph built from GTFS static data. Pure Kotlin, no
 * Android dependencies — fully testable on the JVM.
 *
 * Model:
 * - Nodes are GTFS stop_ids. Metrovalencia's feed has one stop per physical
 *   station (interchanges share the stop_id), so a line change happens at a
 *   node and the planner charges [RoutePlanner] transfer penalty there.
 * - Edges are consecutive stop_times pairs within each trip, collapsed to
 *   the minimum scheduled seconds per (from, to, line) pair. Using the
 *   minimum makes the estimate a lower bound of the real journey time —
 *   deterministic and good enough for ranking routes.
 *
 * Build cost: one pass over all stop_times (~262K rows) grouping by trip —
 * the app already holds that index in memory after loading GTFS.
 */
class MetroGraph private constructor(
    /** Outgoing ride edges per stop. */
    val adjacency: Map<Int, List<RideEdge>>
) {

    companion object {

        /**
         * Builds the graph from parsed GTFS structures.
         *
         * @param routes          route_id → Route (for the line short name).
         * @param trips           trip_id → Trip (for route and headsign).
         * @param stopTimesIndex  stop_id → stop_times at that stop, in any
         *                        order (the builder regroups by trip and
         *                        sorts by stop_sequence itself).
         */
        fun fromGtfs(
            routes: Map<String, Route>,
            trips: Map<String, Trip>,
            stopTimesIndex: Map<Int, List<StopTime>>
        ): MetroGraph {
            // (fromStop → (toStop,line) → builder)
            val adjacency = HashMap<Int, HashMap<Pair<Int, String>, EdgeBuilder>>()

            val byTrip = stopTimesIndex.asSequence()
                .flatMap { (stop, times) -> times.asSequence().map { it to stop } }
                .groupBy({ it.first.tripId }, { it.first })

            for ((tripId, times) in byTrip) {
                val trip = trips[tripId] ?: continue
                val line = routes[trip.routeId]?.shortName ?: continue
                val ordered = times.sortedBy { it.stopSequence }
                for (i in 0 until ordered.size - 1) {
                    val from = ordered[i]
                    val to = ordered[i + 1]
                    val seconds = (to.arrivalSeconds - from.departureSeconds).coerceAtLeast(0)
                    val builder = adjacency.getOrPut(from.stopId) { HashMap() }
                        .getOrPut(to.stopId to line) { EdgeBuilder(seconds) }
                    builder.observe(seconds, trip.headsign)
                }
            }

            val result = HashMap<Int, List<RideEdge>>(adjacency.size)
            for ((from, edges) in adjacency) {
                result[from] = edges.map { (toLine, builder) ->
                    RideEdge(
                        toStop = toLine.first,
                        line = toLine.second,
                        seconds = builder.minSeconds,
                        headsignCounts = builder.headsignCounts
                    )
                }.sortedWith(compareBy({ it.toStop }, { it.line }))
            }
            return MetroGraph(result)
        }
    }

    /** Accumulates the minimum seconds and headsign counts of one segment. */
    private class EdgeBuilder(initialSeconds: Int) {
        var minSeconds = initialSeconds
        val headsignCounts = HashMap<String, Int>()

        fun observe(seconds: Int, headsign: String) {
            if (seconds < minSeconds) minSeconds = seconds
            headsignCounts[headsign] = (headsignCounts[headsign] ?: 0) + 1
        }
    }
}
