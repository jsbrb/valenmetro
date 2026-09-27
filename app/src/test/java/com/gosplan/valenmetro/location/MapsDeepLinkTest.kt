package com.gosplan.valenmetro.location

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import java.util.Locale

/**
 * JVM tests for the Google Maps deep-link builder. The URL contract is
 * documented at developers.google.com/maps/documentation/urls/get-started.
 */
class MapsDeepLinkTest {

    /** Captured before each test (JUnit4 creates a fresh instance per test). */
    private val originalLocale = Locale.getDefault()

    @After
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `builds the universal walking directions url`() {
        val url = MapsDeepLink.walkingDirectionsUrl(
            fromLat = 39.4346466, fromLon = -0.4609861,
            toLat = 39.4662018, toLon = -0.3816333
        )

        assertThat(url).isEqualTo(
            "https://www.google.com/maps/dir/?api=1" +
                "&origin=39.434647,-0.460986" +
                "&destination=39.466202,-0.381633" +
                "&travelmode=walking"
        )
    }

    @Test
    fun `keeps url-safe decimal dots under a comma-decimal locale`() {
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("es-ES"))

        val url = MapsDeepLink.walkingDirectionsUrl(
            fromLat = 1.5, fromLon = 2.25,
            toLat = 3.125, toLon = -4.0625
        )

        // Decimal separators must be dots even under es-ES; the comma that
        // appears is ONLY the lat/lon separator inside each parameter.
        // Exact-substring asserts prove the dot formatting: a comma-decimal
        // locale bug would produce "origin=1,500000,2,250000".
        assertThat(url).contains("origin=1.500000,2.250000")
        assertThat(url).contains("destination=3.125000,-4.062500")
    }
}
