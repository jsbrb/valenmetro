package com.gosplan.valenmetro.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * JVM tests for the pure presentation helpers in TrainPresentation.kt.
 */
class TrainPresentationTest {

    @Test
    fun `normalizeStationName strips accents and lowercases`() {
        assertThat(normalizeStationName("Bétera")).isEqualTo("betera")
        assertThat(normalizeStationName("Castelló")).isEqualTo("castello")
        assertThat(normalizeStationName("L'Alcúdia")).isEqualTo("l'alcudia")
        assertThat(normalizeStationName("Àngel Guimerà")).isEqualTo("angel guimera")
    }

    @Test
    fun `normalizeStationName trims surrounding whitespace`() {
        assertThat(normalizeStationName("  Torrent ")).isEqualTo("torrent")
    }

    @Test
    fun `normalizeStationName is idempotent`() {
        val once = normalizeStationName("Pl. Espanya")
        assertThat(normalizeStationName(once)).isEqualTo(once)
    }

    @Test
    fun `normalizeStationName keeps dots and apostrophes intact`() {
        assertThat(normalizeStationName("Pl. Espanya")).isEqualTo("pl. espanya")
    }
}
