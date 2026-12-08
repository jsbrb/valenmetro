package com.gosplan.valenmetro.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Unit tests for [StopIdMapper] — the GTFS stop_id → MetroAPI :parada lookup table.
 *
 * The mapping was built by matching GTFS `stops.txt` against MetroAPI
 * `/metrodata/paradas` by exact lat/lon coordinate (both sources share
 * identical coordinates for the same physical station). Of 144 GTFS stops,
 * 141 have a MetroAPI counterpart; the three without one (GTFS 100 Fira
 * València, 121 Amistat, 122 Ayora) are asserted to resolve to null.
 */
class StopIdMapperTest {

    /** Every GTFS stop_id that has a verified MetroAPI counterpart (141 total). */
    private val allMappedGtfsIds: List<Int> = listOf(
            1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16,
            17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32,
            33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47, 48,
            49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63, 64,
            65, 66, 67, 68, 69, 70, 71, 73, 74, 75, 76, 77, 78, 79, 80, 81,
            82, 83, 84, 85, 86, 87, 88, 90, 91, 92, 93, 94, 95, 96, 97, 98,
            99, 102, 103, 104, 105, 107, 108, 110, 111, 112, 113, 114, 115, 119, 120, 123,
            124, 125, 126, 127, 128, 129, 130, 131, 132, 177, 178, 179, 180, 181, 182, 183,
            184, 185, 186, 188, 190, 191, 192, 193, 194, 195, 196, 197, 198
    )

    // ─── Known mappings ───────────────────────────────────────────────────

    @Test
    fun `known GTFS id returns correct API id`() {
        // Spot-check several mappings from the lookup table
        assertThat(StopIdMapper.toApiId(64)).isEqualTo(1)   // Rafelbunyol
        assertThat(StopIdMapper.toApiId(63)).isEqualTo(2)   // La Pobla de Farnals
        assertThat(StopIdMapper.toApiId(70)).isEqualTo(15)  // Colón
        assertThat(StopIdMapper.toApiId(71)).isEqualTo(16)  // Xàtiva
        assertThat(StopIdMapper.toApiId(25)).isEqualTo(17)  // Àngel Guimerà
        assertThat(StopIdMapper.toApiId(17)).isEqualTo(33)  // Torrent
        assertThat(StopIdMapper.toApiId(1)).isEqualTo(35)   // Castelló
        assertThat(StopIdMapper.toApiId(33)).isEqualTo(75)  // Rocafort
        assertThat(StopIdMapper.toApiId(53)).isEqualTo(70)  // Benaguasil
        assertThat(StopIdMapper.toApiId(198)).isEqualTo(198) // Font del Barranc
        assertThat(StopIdMapper.toApiId(119)).isEqualTo(201) // Gallipont - Torre del Virrei
    }

    @Test
    fun `known GTFS id isMapped returns true`() {
        assertThat(StopIdMapper.isMapped(64)).isTrue()
        assertThat(StopIdMapper.isMapped(70)).isTrue()
        assertThat(StopIdMapper.isMapped(17)).isTrue()
        assertThat(StopIdMapper.isMapped(198)).isTrue()
    }

    // ─── Unknown / unmapped ──────────────────────────────────────────────

    @Test
    fun `unmapped GTFS id returns null`() {
        // GTFS stops that exist but have NO MetroAPI counterpart
        assertThat(StopIdMapper.toApiId(100)).isNull() // Fira València
        assertThat(StopIdMapper.toApiId(121)).isNull() // Amistat
        assertThat(StopIdMapper.toApiId(122)).isNull() // Ayora
        // Ids that do not exist in GTFS stops.txt at all
        assertThat(StopIdMapper.toApiId(999)).isNull()
        assertThat(StopIdMapper.toApiId(72)).isNull()  // gap: stops.txt jumps 71 → 73
        assertThat(StopIdMapper.toApiId(0)).isNull()
        assertThat(StopIdMapper.toApiId(-1)).isNull()
    }

    @Test
    fun `unmapped GTFS id isMapped returns false`() {
        assertThat(StopIdMapper.isMapped(121)).isFalse() // Amistat
        assertThat(StopIdMapper.isMapped(122)).isFalse() // Ayora
        assertThat(StopIdMapper.isMapped(999)).isFalse()
        assertThat(StopIdMapper.isMapped(100)).isFalse()
    }

    // ─── Completeness ─────────────────────────────────────────────────────

    @Test
    fun `all mapped GTFS ids resolve to non-null API ids`() {
        for (id in allMappedGtfsIds) {
            val apiId = StopIdMapper.toApiId(id)
            assertThat(apiId).isNotNull()
            assertThat(StopIdMapper.isMapped(id)).isTrue()
        }
    }

    @Test
    fun `no two GTFS ids map to the same API id`() {
        val apiIds = allMappedGtfsIds.mapNotNull { StopIdMapper.toApiId(it) }
        assertThat(apiIds.toSet()).hasSize(apiIds.size) // no duplicate targets
    }

    @Test
    fun `mappedCount matches actual entry count`() {
        // 141 of 144 GTFS stops have a counterpart (Fira València, Amistat & Ayora do not)
        assertThat(StopIdMapper.mappedCount).isEqualTo(141)
        assertThat(StopIdMapper.mappedCount).isEqualTo(allMappedGtfsIds.size)
    }
}
