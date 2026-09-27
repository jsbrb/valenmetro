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

    companion object {
        /**
         * Built once and cached: the graph is pure data with no Android
         * references, so it survives Robolectric's per-test environment
         * resets. @BeforeClass cannot be used because Robolectric only
         * provides the application context around each test method.
         */
        @Volatile
        private var cachedPlanner: RoutePlanner? = null
    }

    private lateinit var planner: RoutePlanner

    @Before
    fun setUp() {
        planner = cachedPlanner ?: RoutePlanner(
            MetroGraph.fromGtfs(
                GtfsParser.parseRoutes(context),
                GtfsParser.parseTrips(context),
                GtfsParser.parseStopTimesIndex(context)
            )
        ).also { cachedPlanner = it }
    }

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `Torrent to Aeroport yields a coherent journey`() {
        val result = planner.plan(origin = 17, destination = 182)

        assertThat(result).isNotNull()
        val journey = result!!

        // Endpoints.
        assertThat(journey.legs.first().fromStopId).isEqualTo(17)
        assertThat(journey.legs.last().toStopId).isEqualTo(182)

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
        // Torrent (17) and Patraix (22) both sit on the L1/L2 corridor.
        val result = planner.plan(origin = 17, destination = 22)

        assertThat(result).isNotNull()
        assertThat(result!!.transfers).isEqualTo(0)
        assertThat(result.legs).hasSize(1)
        assertThat(result.legs.single().line).isAnyOf("1", "2")
    }

    @Test
    fun `unreachable stop id returns null`() {
        assertThat(planner.plan(origin = 17, destination = 99999)).isNull()
    }
}
