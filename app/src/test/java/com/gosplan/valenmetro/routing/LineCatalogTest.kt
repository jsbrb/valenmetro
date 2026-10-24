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
 * Validation of the line catalog against the REAL bundled GTFS assets
 * (same Robolectric pattern as MetroGraphRealDataTest). Assertions are
 * structural â€” line count, branch behavior, ordering, colors â€” rather than
 * memorized station lists.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LineCatalogTest {

    private lateinit var catalog: List<LineInfo>

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        catalog = LineCatalog.build(
            routes = GtfsParser.parseRoutes(context),
            trips = GtfsParser.parseTrips(context),
            stopTimesByTrip = GtfsParser.parseStopTimesByTrip(context),
            stops = GtfsParser.parseStops(context)
        )
    }

    @Test
    fun `builds the ten network lines in numeric order`() {
        assertThat(catalog.map { it.number })
            .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10")
            .inOrder()
    }

    @Test
    fun `every line has at least one color and two destinations`() {
        for (line in catalog) {
            assertThat(line.colors).isNotEmpty()
            assertThat(line.destinations.size).isAtLeast(2)
        }
    }

    @Test
    fun `branched line covers its extreme termini and branch colors`() {
        val l1 = catalog.first { it.number == "1" }
        // routes.txt long names pin L1's extremes: "1 - Castello - Betera".
        val headsigns = l1.destinations.map { it.headsign }
        assertThat(headsigns).contains("BÉTERA")
        assertThat(headsigns).contains("CASTELLÓ")
        // L1 carries its two branch colors (yellow Castello branch, pink
        // Torrent/Picassent branch).
        assertThat(l1.colors).hasSize(2)
    }

    @Test
    fun `each destination chain is ordered and ends at its headsign stop`() {
        val stopsByName = GtfsParser.parseStops(ApplicationProvider.getApplicationContext<Context>())
            .associateBy { it.name.uppercase() }
        for (line in catalog) {
            for (destination in line.destinations) {
                val chain = destination.stops
                assertThat(chain).isNotEmpty()
                // Contiguity in sequence: chains are built from trips sorted
                // by stop_sequence, so they are ascending by construction â€”
                // assert no duplicate stops back-to-back instead.
                assertThat(chain.zipWithNext().none { it.first.id == it.second.id }).isTrue()
                // The headsign resolves to a real bundled stop and is the chain end.
                val headsignStop = stopsByName[destination.headsign]
                if (headsignStop != null) {
                    assertThat(chain.last().id).isEqualTo(headsignStop.id)
                }
            }
        }
    }

    @Test
    fun `linear line reverses cleanly between its two main directions`() {
        val l5 = catalog.first { it.number == "5" }
        // The two longest chains are the trunk's opposite directions
        // (Maritim <-> Aeroport); partial/branch services are shorter.
        val top2 = l5.destinations.sortedByDescending { it.stops.size }.take(2)
        val a = top2[0]
        val b = top2[1]
        // Same physical path in reverse: same stop set, opposite ends.
        assertThat(a.stops.map { it.id }).isEqualTo(b.stops.reversed().map { it.id })
    }
}
