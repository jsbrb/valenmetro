package com.gosplan.valenmetro.parser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for the coordinate parsing of [GtfsParser.parseStops], running
 * against the real GTFS assets bundled in `app/src/main/assets/gtfs/`
 * (same Robolectric pattern as LocalGtfsDataSourceTest).
 *
 * Expected coordinates are taken verbatim from stops.txt. StopIdMapper
 * documents that GTFS and MetroAPI coordinates match exactly, so these
 * values are the authoritative station positions used by the whole app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GtfsParserStopsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `parseStops returns all 144 stops`() {
        val stops = GtfsParser.parseStops(context)

        assertThat(stops).hasSize(144)
    }

    @Test
    fun `parseStops parses exact coordinates for Torrent`() {
        val stops = GtfsParser.parseStops(context)

        val torrent = stops.find { it.id == 17 }!!
        assertThat(torrent.name).isEqualTo("Torrent")
        // OSM-verified position (39.4360982, -0.4609260): the official feed
        // shipped Torrent ~161 m south of the real station, which made the
        // nearest-station feature report it ~150 m away while standing there.
        assertThat(torrent.lat).isEqualTo(39.4360982)
        assertThat(torrent.lon).isEqualTo(-0.4609260)
    }

    @Test
    fun `parseStops parses exact coordinates for Pl Espanya`() {
        val stops = GtfsParser.parseStops(context)

        val espanya = stops.find { it.id == 24 }!!
        assertThat(espanya.name).isEqualTo("Pl. Espanya")
        assertThat(espanya.lat).isEqualTo(39.4662017822)
        assertThat(espanya.lon).isEqualTo(-0.3816333413)
    }

    @Test
    fun `parseStops returns plausible coordinates for every stop`() {
        val stops = GtfsParser.parseStops(context)

        // All bundled stations lie within a generous bounding box around
        // Valencia (observed ranges: lat 39.084..39.623, lon -0.590..-0.326).
        // This guards against column shifts, e.g. a comma inside a name.
        for (stop in stops) {
            assertThat(stop.lat).isAtLeast(39.0)
            assertThat(stop.lat).isAtMost(39.7)
            assertThat(stop.lon).isAtLeast(-0.65)
            assertThat(stop.lon).isAtMost(-0.3)
        }
    }
}
