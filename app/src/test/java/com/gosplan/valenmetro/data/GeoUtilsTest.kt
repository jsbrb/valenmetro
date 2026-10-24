package com.gosplan.valenmetro.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Unit tests for [GeoUtils.distanceMeters] (haversine great-circle distance).
 *
 * Reference values were computed independently with Earth radius
 * 6371008.8 m before writing the implementation:
 * - Torrent → Pl. Espanya (GTFS coords): 7663.8 m
 * - 1° of latitude along a meridian: R * pi/180 = 111195.1 m (exact for
 *   haversine, since latitudes 0° and 1° share a longitude).
 */
class GeoUtilsTest {

    private val tolerance = 0.02 // ±2%

    @Test
    fun `distance from Torrent to Pl Espanya is about 7,66 km`() {
        val d = GeoUtils.distanceMeters(
            /* Torrent   */ 39.4346466064, -0.4609861076,
            /* Pl.Espanya*/ 39.4662017822, -0.3816333413
        )

        assertThat(d).isWithin(7663.8 * tolerance).of(7663.8)
    }

    @Test
    fun `one degree of latitude is about 111195 meters`() {
        val d = GeoUtils.distanceMeters(0.0, 0.0, 1.0, 0.0)

        assertThat(d).isWithin(111195.1 * 0.001).of(111195.1)
    }

    @Test
    fun `identical points have zero distance`() {
        val d = GeoUtils.distanceMeters(39.4346, -0.4610, 39.4346, -0.4610)

        assertThat(d).isEqualTo(0.0)
    }

    @Test
    fun `distance is symmetric`() {
        val torrent = 39.4346 to -0.4610
        val espanya = 39.4662 to -0.3816

        val ab = GeoUtils.distanceMeters(torrent.first, torrent.second, espanya.first, espanya.second)
        val ba = GeoUtils.distanceMeters(espanya.first, espanya.second, torrent.first, torrent.second)

        assertThat(ab).isEqualTo(ba)
    }
}
