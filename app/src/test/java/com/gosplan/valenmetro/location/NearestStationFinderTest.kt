package com.gosplan.valenmetro.location

import com.gosplan.valenmetro.model.Stop
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import java.util.Locale

/**
 * JVM tests for the pure nearest-station ranking and distance formatting.
 *
 * Reference coordinates come from GTFS stops.txt (Torrent id 17,
 * Torrent Avinguda id 107, Pl. Espanya id 24).
 */
class NearestStationFinderTest {

    /** Captured before each test (JUnit4 creates a fresh instance per test). */
    private val originalLocale = Locale.getDefault()

    @After
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    private val torrent = Stop(id = 17, name = "Torrent", lat = 39.4346466064, lon = -0.4609861076)
    private val torrentAv = Stop(id = 107, name = "Torrent Avinguda", lat = 39.4380, lon = -0.4660)
    private val espanya = Stop(id = 24, name = "Pl. Espanya", lat = 39.4662017822, lon = -0.3816333413)
    private val noCoords = Stop(id = 999, name = "Malformed", lat = 0.0, lon = 0.0)

    @Test
    fun `ranks stops by distance ascending`() {
        // A point right next to Torrent Avinguda.
        val ranked = NearestStationFinder.nearestStops(
            listOf(espanya, torrent, torrentAv),
            lat = 39.4379, lon = -0.4661
        )

        assertThat(ranked.map { it.stop.id }).containsExactly(107, 17, 24).inOrder()
    }

    @Test
    fun `respects the limit`() {
        val ranked = NearestStationFinder.nearestStops(
            listOf(espanya, torrent, torrentAv),
            lat = 39.4379, lon = -0.4661,
            limit = 2
        )

        assertThat(ranked).hasSize(2)
    }

    @Test
    fun `excludes stops without coordinates`() {
        val ranked = NearestStationFinder.nearestStops(
            listOf(noCoords, torrent),
            lat = 39.4346, lon = -0.4610
        )

        assertThat(ranked.map { it.stop.id }).containsExactly(17)
    }

    @Test
    fun `distance is zero for the exact station point`() {
        val ranked = NearestStationFinder.nearestStops(listOf(torrent), torrent.lat, torrent.lon)

        assertThat(ranked.single().distanceMeters).isEqualTo(0.0)
    }

    @Test
    fun `formatDistance uses meters below one kilometer`() {
        assertThat(NearestStationFinder.formatDistance(640.4)).isEqualTo("640 m")
        assertThat(NearestStationFinder.formatDistance(0.0)).isEqualTo("0 m")
    }

    @Test
    fun `formatDistance uses kilometers with one decimal above one kilometer`() {
        Locale.setDefault(Locale.forLanguageTag("es-ES"))

        assertThat(NearestStationFinder.formatDistance(2437.0)).isEqualTo("2,4 km")
    }
}
