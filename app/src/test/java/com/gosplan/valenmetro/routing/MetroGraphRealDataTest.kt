package com.gosplan.valenmetro.routing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.parser.GtfsParser
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Validation of the routing engine against the REAL bundled GTFS assets
 * (same Robolectric pattern as LocalGtfsDataSourceTest).
 *
 * Assertions are structural (contiguity, endpoints, plausible transfer
 * count and duration) rather than hardcoded geography, so the test proves
 * the engine builds a coherent journey from real data without betting on
 * memorized line layouts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MetroGraphRealDataTest {

    private lateinit var planner: RoutePlanner
    private lateinit var graph: MetroGraph

    /** Resolves a station's stop id by name (review finding R3-realdata-magic-stop-ids). */
    private fun stopIdByName(name: String): Int =
        GtfsParser.parseStops(ApplicationProvider.getApplicationContext<Context>())
            .first { it.name == name }
            .id

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        // Robolectric reloads test classes per test method, so a static
        // cache would never hit — build per test instead (honest cost).
        graph = MetroGraph.fromGtfs(
            GtfsParser.parseRoutes(context),
            GtfsParser.parseTrips(context),
            GtfsParser.parseStopTimesIndex(context)
        )
        planner = RoutePlanner(graph)
    }

    @Test
    fun `real feed drops no trips at graph build`() {
        // The bundled GTFS is referentially complete: every stop_times
        // trip resolves to a trip with a routable line.
        assertThat(graph.droppedTripCount).isEqualTo(0)
    }

    @Test
    fun `Torrent to Aeroport yields a coherent journey`() {
        val torrent = stopIdByName("Torrent")
        val aeroport = stopIdByName("Aeroport")
        val result = planner.plan(origin = torrent, destination = aeroport)

        assertThat(result).isNotNull()
        val journey = result!!

        // Endpoints.
        assertThat(journey.legs.first().fromStopId).isEqualTo(torrent)
        assertThat(journey.legs.last().toStopId).isEqualTo(aeroport)

        // Legs are contiguous: each leg starts where the previous ended.
        for (i in 1 until journey.legs.size) {
            assertThat(journey.legs[i].fromStopId).isEqualTo(journey.legs[i - 1].toStopId)
        }

        // Valencia's network reaches the airport with at most one interchange
        // from the Torrent corridor; two would still be network-plausible,
        // more would signal a broken graph.
        assertThat(journey.transfers).isAtMost(2)

        // Plausible door-to-door metro time: 5 to 120 minutes.
        assertThat(journey.totalSeconds).isAtLeast(300)
        assertThat(journey.totalSeconds).isAtMost(7200)

        // Every leg carries the direction data the filtered board needs.
        for (leg in journey.legs) {
            assertThat(leg.primaryHeadsign).isNotNull()
            assertThat(leg.seconds).isGreaterThan(0)
        }
    }

    @Test
    fun `same-corridor trip stays on one line`() {
        // Torrent and Patraix both sit on the L1/L2 corridor.
        val torrent = stopIdByName("Torrent")
        val patraix = stopIdByName("Patraix")
        val result = planner.plan(origin = torrent, destination = patraix)

        assertThat(result).isNotNull()
        assertThat(result!!.transfers).isEqualTo(0)
        assertThat(result.legs).hasSize(1)
        assertThat(result.legs.single().line).isAnyOf("1", "2")
    }

    @Test
    fun `unreachable stop id returns null`() {
        assertThat(planner.plan(origin = stopIdByName("Torrent"), destination = 99999)).isNull()
    }
}
