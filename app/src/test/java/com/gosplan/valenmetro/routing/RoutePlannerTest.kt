package com.gosplan.valenmetro.routing

import com.gosplan.valenmetro.model.Route
import com.gosplan.valenmetro.model.StopTime
import com.gosplan.valenmetro.model.Trip
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * JVM tests for [RoutePlanner] over synthetic GTFS graphs.
 *
 * Graph fixtures are tiny and hand-computed so every assertion below has an
 * independent expected value (test-first arithmetic, not implementation
 * echo).
 */
class RoutePlannerTest {

    // ── Fixture builders ─────────────────────────────────────────────────

    private fun route(id: String) = Route(id = id, shortName = id, longName = "", color = "")

    private fun trip(tripId: String, lineId: String, headsign: String) =
        Trip(id = tripId, routeId = lineId, serviceId = "S", headsign = headsign)

    /**
     * Builds a stop_times index (grouped by stop, like the real parser) from
     * per-trip ordered segments: each entry is (tripId, [stop ids...]).
     */
    private fun index(vararg tripStops: Pair<String, List<Int>>): Map<Int, List<StopTime>> {
        val times = mutableListOf<StopTime>()
        for ((tripId, stops) in tripStops) {
            stops.forEachIndexed { i, stop ->
                times.add(
                    StopTime(
                        tripId = tripId,
                        arrivalSeconds = 3600 + i * 60,
                        departureSeconds = 3600 + i * 60,
                        stopId = stop,
                        stopSequence = i
                    )
                )
            }
        }
        return times.groupBy { it.stopId }
    }

    private fun planner(
        vararg tripStops: Pair<String, List<Int>>,
        lines: List<String>,
        penalty: Int = 0
    ): RoutePlanner {
        val routes = lines.associateWith { route(it) }
        val trips = tripStops.associate { (tripId, _) ->
            tripId to trip(tripId, tripId.substringBefore("-"), "H$tripId")
        }
        return RoutePlanner(MetroGraph.fromGtfs(routes, trips, index(*tripStops)), penalty)
    }

    // ── Behaviour ────────────────────────────────────────────────────────

    @Test
    fun `direct journey on one line collapses into a single leg`() {
        // L1: A(1) → B(2) → C(3), 60 s per hop → 120 s total.
        val result = planner(
            "L1-t1" to listOf(1, 2, 3),
            lines = listOf("L1")
        ).plan(1, 3)

        assertThat(result).isNotNull()
        assertThat(result!!.legs).hasSize(1)
        val leg = result.legs.single()
        assertThat(leg.line).isEqualTo("L1")
        assertThat(leg.fromStopId).isEqualTo(1)
        assertThat(leg.toStopId).isEqualTo(3)
        assertThat(leg.seconds).isEqualTo(120)
        assertThat(result.totalSeconds).isEqualTo(120)
        assertThat(result.transfers).isEqualTo(0)
    }

    @Test
    fun `leg keeps the headsigns of all trips serving its segments`() {
        // Two L1 trips through A→B→C with different headsigns.
        val routes = mapOf("L1" to route("L1"))
        val trips = mapOf(
            "t1" to trip("t1", "L1", "Nord"),
            "t2" to trip("t2", "L1", "Harbour")
        )
        val graph = MetroGraph.fromGtfs(
            routes, trips,
            index("t1" to listOf(1, 2, 3), "t2" to listOf(1, 2, 3))
        )
        val leg = RoutePlanner(graph).plan(1, 3)!!.legs.single()

        // Both headsigns serve the leg; the most frequent one is primary
        // (tie → maxByOrNull keeps first max, deterministic by insertion).
        assertThat(leg.headsignCounts.keys).containsExactly("Nord", "Harbour")
        assertThat(leg.primaryHeadsign).isAnyOf("Nord", "Harbour")
    }

    @Test
    fun `line change costs the transfer penalty exactly once`() {
        // L1: A(1)→B(2); L2: B(2)→C(3). Penalty 100 → 60+100+60 = 220.
        val result = planner(
            "L1-t1" to listOf(1, 2),
            "L2-t2" to listOf(2, 3),
            lines = listOf("L1", "L2"),
            penalty = 100
        ).plan(1, 3)

        assertThat(result!!.transfers).isEqualTo(1)
        assertThat(result.totalSeconds).isEqualTo(220)
        assertThat(result.legs.map { it.line }).containsExactly("L1", "L2").inOrder()
    }

    @Test
    fun `staying on the same line through a shared stop pays no penalty`() {
        // L1: A(1)→B(2)→C(3). B also served by L2 (dead end) — the planner
        // must not be tricked into "changing" at B.
        val result = planner(
            "L1-t1" to listOf(1, 2, 3),
            "L2-t2" to listOf(2, 9),
            lines = listOf("L1", "L2"),
            penalty = 500
        ).plan(1, 3)

        assertThat(result!!.transfers).isEqualTo(0)
        assertThat(result.totalSeconds).isEqualTo(120)
    }

    @Test
    fun `a fast transfer route beats a slow direct route`() {
        // Direct L1: A(1)→B(2)→C(3)→D(4) at 300 s per hop = 900 s.
        // Transfer: L1 A→B (60 s) + L2 B→D (60 s) + penalty 100 = 220 s.
        val routes = mapOf("L1" to route("L1"), "L2" to route("L2"))
        val trips = mapOf(
            "slow" to trip("slow", "L1", "SlowSide"),
            "fastA" to trip("fastA", "L1", "FastSide"),
            "fastB" to trip("fastB", "L2", "FastSide")
        )
        val slowIndex = listOf("slow" to listOf(1, 2, 3, 4))
        // 300 s per hop: arrival 3600, 3900, 4200, 4500.
        val slowTimes = slowIndex.first().second.mapIndexed { i, stop ->
            StopTime("slow", 3600 + i * 300, 3600 + i * 300, stop, i)
        }
        val fastTimes = buildList {
            listOf(1, 2).forEachIndexed { i, stop ->
                add(StopTime("fastA", 3600 + i * 60, 3600 + i * 60, stop, i))
            }
            listOf(2, 4).forEachIndexed { i, stop ->
                add(StopTime("fastB", 3600 + i * 60, 3600 + i * 60, stop, i))
            }
        }
        val graph = MetroGraph.fromGtfs(
            routes, trips, (slowTimes + fastTimes).groupBy { it.stopId }
        )
        val result = RoutePlanner(graph, 100).plan(1, 4)

        assertThat(result!!.transfers).isEqualTo(1)
        assertThat(result.legs.map { it.line }).containsExactly("L1", "L2").inOrder()
        assertThat(result.totalSeconds).isEqualTo(220)
    }

    @Test
    fun `unreachable destination returns null`() {
        val result = planner(
            "L1-t1" to listOf(1, 2),
            "L2-t2" to listOf(8, 9),
            lines = listOf("L1", "L2")
        ).plan(1, 9)

        assertThat(result).isNull()
    }

    @Test
    fun `origin equal to destination returns an empty journey`() {
        val result = planner("L1-t1" to listOf(1, 2), lines = listOf("L1")).plan(1, 1)

        assertThat(result).isNotNull()
        assertThat(result!!.legs).isEmpty()
        assertThat(result.totalSeconds).isEqualTo(0)
    }

    @Test
    fun `planning is deterministic across repeated runs`() {
        val planner = planner(
            "L1-t1" to listOf(1, 2, 3),
            "L2-t2" to listOf(2, 4),
            lines = listOf("L1", "L2"),
            penalty = 50
        )
        val first = planner.plan(1, 4)!!
        val second = planner.plan(1, 4)!!

        assertThat(second).isEqualTo(first)
    }
}
