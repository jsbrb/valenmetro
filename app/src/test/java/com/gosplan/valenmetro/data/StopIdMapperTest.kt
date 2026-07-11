package com.gosplan.valenmetro.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Unit tests for [StopIdMapper] — the GTFS stop_id → MetroAPI :parada lookup table.
 *
 * Validates the Phase 0 discovery finding that GTFS and MetroAPI use completely
 * independent numbering schemes, making a static lookup table mandatory.
 */
class StopIdMapperTest {

    // ─── Known mappings ───────────────────────────────────────────────────

    @Test
    fun `known GTFS id returns correct API id`() {
        // Spot-check several mappings from the lookup table
        assertThat(StopIdMapper.toApiId(64)).isEqualTo(1)   // Rafelbunyol
        assertThat(StopIdMapper.toApiId(63)).isEqualTo(2)   // Massalfassar
        assertThat(StopIdMapper.toApiId(70)).isEqualTo(15)  // Colón
        assertThat(StopIdMapper.toApiId(71)).isEqualTo(16)  // Xàtiva
        assertThat(StopIdMapper.toApiId(25)).isEqualTo(17)  // Àngel Guimerà
        assertThat(StopIdMapper.toApiId(17)).isEqualTo(33)  // Torrent
        assertThat(StopIdMapper.toApiId(1)).isEqualTo(35)   // L'Alcúdia
        assertThat(StopIdMapper.toApiId(33)).isEqualTo(75)  // Rocafort
        assertThat(StopIdMapper.toApiId(53)).isEqualTo(70)  // Benaguasil
    }

    @Test
    fun `known GTFS id isMapped returns true`() {
        assertThat(StopIdMapper.isMapped(64)).isTrue()
        assertThat(StopIdMapper.isMapped(70)).isTrue()
        assertThat(StopIdMapper.isMapped(17)).isTrue()
    }

    // ─── Unknown mappings ─────────────────────────────────────────────────

    @Test
    fun `unknown GTFS id returns null`() {
        // Stops not in the mapping (closed at scan time)
        assertThat(StopIdMapper.toApiId(999)).isNull()
        assertThat(StopIdMapper.toApiId(100)).isNull()
        assertThat(StopIdMapper.toApiId(50)).isNull()
        assertThat(StopIdMapper.toApiId(0)).isNull()
        assertThat(StopIdMapper.toApiId(-1)).isNull()
    }

    @Test
    fun `unknown GTFS id isMapped returns false`() {
        assertThat(StopIdMapper.isMapped(999)).isFalse()
        assertThat(StopIdMapper.isMapped(100)).isFalse()
    }

    // ─── Completeness ─────────────────────────────────────────────────────

    @Test
    fun `all mapped GTFS ids resolve to non-null API ids`() {
        // Every GTFS stop_id that isMapped should produce a non-null toApiId
        val allGtfsIds = listOf(
            // L3 North corridor
            64, 63, 62, 61, 60, 59, 58, 57, 79, 66, 67, 68, 69, 70, 71,
            // Central hub
            25, 73,
            // L3/L5/L9 West corridor
            75, 76,
            // L1/L2/L7 Southwest corridor
            23, 22, 21, 78, 20, 19, 18, 17, 107, 1, 2, 3, 4, 5, 6, 7, 8, 9,
            // Other lines
            53, 33
        )
        for (id in allGtfsIds) {
            val apiId = StopIdMapper.toApiId(id)
            assertThat(apiId).isNotNull()
            assertThat(StopIdMapper.isMapped(id)).isTrue()
        }
    }

    @Test
    fun `no two GTFS ids map to the same API id`() {
        // Collect all mappings and verify no collisions (unique target ids)
        val allGtfsIds = listOf(
            64, 63, 62, 61, 60, 59, 58, 57, 79, 66, 67, 68, 69, 70, 71,
            25, 73, 75, 76, 23, 22, 21, 78, 20, 19, 18, 17, 107, 1, 2,
            3, 4, 5, 6, 7, 8, 9, 53, 33
        )
        val apiIds = allGtfsIds.mapNotNull { StopIdMapper.toApiId(it) }
        assertThat(apiIds.toSet()).hasSize(apiIds.size) // no duplicates
    }

    @Test
    fun `mappedCount matches actual entry count`() {
        // The lookup table has 39 verified entries from Phase 0 discovery
        assertThat(StopIdMapper.mappedCount).isEqualTo(39)
    }
}
