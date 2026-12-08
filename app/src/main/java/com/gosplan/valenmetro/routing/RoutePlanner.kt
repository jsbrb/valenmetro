package com.gosplan.valenmetro.routing

import java.util.PriorityQueue

/**
 * One rideable leg of a planned journey: stay on [line] from [fromStopId]
 * to [toStopId].
 *
 * [headsignCounts] aggregates every headsign of trips traversing the leg's
 * segments — any train on [line] showing one of those destinations serves
 * the leg. The display picks the most frequent one; the filtered board
 * (T5) accepts the whole set.
 */
data class TripLeg(
    val line: String,
    val fromStopId: Int,
    val toStopId: Int,
    val headsignCounts: Map<String, Int>,
    val seconds: Int
) {
    /**
     * Most observed headsign — the human-facing "dirección X".
     *
     * Explicit tie-break (review finding R3-headsign-tie-unspecified):
     * highest count first, then lexicographically largest name. Without a
     * rule, HashMap iteration order could flip the displayed direction
     * between runs when two destinations serve a leg equally often.
     */
    val primaryHeadsign: String?
        get() = headsignCounts.entries.maxWithOrNull(
            compareBy({ it.value }, { it.key })
        )?.key
}

/**
 * A complete planned journey.
 *
 * [totalSeconds] includes transfer penalties; it is a lower-bound estimate
 * (per-segment minimum times), not a departure-time-aware prediction.
 */
data class RouteResult(
    val legs: List<TripLeg>,
    val totalSeconds: Int
) {
    val transfers: Int get() = (legs.size - 1).coerceAtLeast(0)
}

/**
 * Fastest-journey planner over [MetroGraph] — Dijkstra over (stop, line)
 * states. Changing lines at a stop costs [transferPenaltySeconds]; riding
 * consecutive edges of the same line costs nothing extra.
 *
 * Pure Kotlin, no Android dependencies. Stability: equal-cost route
 * alternatives resolve through queue/iteration order, which is stable for
 * identical inputs on one runtime but is not pinned by an explicit rule —
 * totals are always minimal and equal, the choice among equal-cost
 * alternatives may differ across runtimes (review finding
 * R3-determinism-claim-unbacked).
 */
class RoutePlanner(
    private val graph: MetroGraph,
    private val transferPenaltySeconds: Int = DEFAULT_TRANSFER_PENALTY_SECONDS
) {

    companion object {
        /**
         * Interchange cost within one station: platform change + average
         * waiting time. Metrovalencia interchanges are compact; 4 minutes
         * is a reasonable planning constant.
         */
        const val DEFAULT_TRANSFER_PENALTY_SECONDS = 240
    }

    /** Dijkstra state: the stop, plus the line used to arrive at it. */
    private data class State(val stop: Int, val line: String?)

    /** A taken step during reconstruction. */
    private data class Step(val fromState: State, val fromStop: Int, val edge: RideEdge)

    /**
     * Plans the fastest journey between two stops.
     *
     * @return the best [RouteResult], or null when the destination is not
     *         reachable. Origin == destination returns an empty journey.
     */
    fun plan(origin: Int, destination: Int): RouteResult? {
        if (origin == destination) return RouteResult(emptyList(), 0)

        val start = State(origin, null)
        val dist = HashMap<State, Long>()
        val prev = HashMap<State, Step>()
        val settled = HashSet<State>()
        val queue = PriorityQueue<Pair<State, Long>>(compareBy { it.second })

        dist[start] = 0L
        queue.add(start to 0L)

        var goal: State? = null
        while (queue.isNotEmpty()) {
            val (state, cost) = queue.poll()
            if (!settled.add(state)) continue
            if (state.stop == destination) {
                goal = state
                break
            }
            for (edge in graph.adjacency[state.stop].orEmpty()) {
                val next = State(edge.toStop, edge.line)
                if (next in settled) continue
                val transfer = if (state.line != null && state.line != edge.line)
                    transferPenaltySeconds.toLong() else 0L
                val nextCost = cost + edge.seconds + transfer
                if (nextCost < dist.getOrDefault(next, Long.MAX_VALUE)) {
                    dist[next] = nextCost
                    prev[next] = Step(state, state.stop, edge)
                    queue.add(next to nextCost)
                }
            }
        }

        val end = goal ?: return null

        // Reconstruct the step chain origin → destination.
        val steps = ArrayDeque<Step>()
        var cursor: State = end
        while (cursor != start) {
            val step = prev[cursor] ?: return null
            steps.addFirst(step)
            cursor = step.fromState
        }

        // Collapse consecutive same-line steps into legs.
        val legs = mutableListOf<TripLeg>()
        for (step in steps) {
            val edge = step.edge
            val last = legs.lastOrNull()
            if (last != null && last.line == edge.line) {
                legs[legs.lastIndex] = last.copy(
                    toStopId = edge.toStop,
                    seconds = last.seconds + edge.seconds,
                    headsignCounts = mergeHeadsigns(last.headsignCounts, edge.headsignCounts)
                )
            } else {
                legs.add(
                    TripLeg(
                        line = edge.line,
                        fromStopId = step.fromStop,
                        toStopId = edge.toStop,
                        headsignCounts = edge.headsignCounts,
                        seconds = edge.seconds
                    )
                )
            }
        }

        // `end` was settled through the dist-populating relax loop above,
        // so its distance entry always exists (the old `?:` fallback also
        // ignored transfer penalties — it was dead and wrong-by-contract).
        return RouteResult(legs, dist.getValue(end).toInt())
    }

    private fun mergeHeadsigns(
        a: Map<String, Int>,
        b: Map<String, Int>
    ): Map<String, Int> {
        val merged = HashMap(a)
        for ((headsign, count) in b) {
            merged[headsign] = (merged[headsign] ?: 0) + count
        }
        return merged
    }
}
