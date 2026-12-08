package com.gosplan.valenmetro.data

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.testing.FakeSharedPreferences
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Characterization tests for [StationSelectionStore] — pinning the exact
 * behavior extracted verbatim from MainActivity (recents LRU, favorites
 * membership, corrupt-data fallback, on-disk JSON format).
 *
 * Robolectric is required for the real org.json implementation; the store
 * itself runs against the in-memory FakeSharedPreferences.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StationSelectionStoreTest {

    private val prefs = FakeSharedPreferences()
    private val store = StationSelectionStore(prefs)

    // ─── Defaults ───────────────────────────────────────────────────────────

    @Test
    fun `fresh prefs yield empty recents and favorites`() {
        assertThat(store.getRecentStops()).isEmpty()
        assertThat(store.getFavoriteStops()).isEmpty()
    }

    // ─── Recents: LRU semantics ─────────────────────────────────────────────

    @Test
    fun `addRecentStop inserts at front`() {
        store.addRecentStop(1)
        store.addRecentStop(2)
        store.addRecentStop(3)

        assertThat(store.getRecentStops()).containsExactly(3, 2, 1).inOrder()
    }

    @Test
    fun `addRecentStop moves an existing stop to the front without duplicating`() {
        store.addRecentStop(1)
        store.addRecentStop(2)
        store.addRecentStop(3)
        store.addRecentStop(2)

        assertThat(store.getRecentStops()).containsExactly(2, 3, 1).inOrder()
    }

    @Test
    fun `addRecentStop keeps at most five entries dropping the oldest`() {
        listOf(1, 2, 3, 4, 5).forEach { store.addRecentStop(it) }
        store.addRecentStop(6)

        assertThat(store.getRecentStops()).containsExactly(6, 5, 4, 3, 2).inOrder()
    }

    // ─── Favorites: membership toggle ───────────────────────────────────────

    @Test
    fun `toggleFavoriteStop adds then removes`() {
        store.toggleFavoriteStop(17)
        assertThat(store.getFavoriteStops()).containsExactly(17)

        store.toggleFavoriteStop(17)
        assertThat(store.getFavoriteStops()).isEmpty()
    }

    @Test
    fun `toggleFavoriteStop holds multiple favorites independently`() {
        store.toggleFavoriteStop(17)
        store.toggleFavoriteStop(70)

        assertThat(store.getFavoriteStops()).containsExactly(17, 70)
    }

    // ─── Corrupt-data fallback (original behavior) ──────────────────────────

    @Test
    fun `corrupt recents payload degrades to empty list`() {
        prefs.edit().putString("recent_stops", "{not a json array").apply()

        assertThat(store.getRecentStops()).isEmpty()
    }

    @Test
    fun `corrupt favorites payload degrades to empty set`() {
        prefs.edit().putString("favorite_stops", "garbage").apply()

        assertThat(store.getFavoriteStops()).isEmpty()
    }

    @Test
    fun `null string value falls back to empty array default`() {
        prefs.edit().putString("recent_stops", null).apply()

        assertThat(store.getRecentStops()).isEmpty()
    }

    // ─── On-disk format contract (existing installs) ────────────────────────

    @Test
    fun `stored format is a JSON array under the frozen legacy keys`() {
        store.addRecentStop(17)
        store.toggleFavoriteStop(70)

        assertThat(prefs.getString("recent_stops", null)).isEqualTo("[17]")
        assertThat(prefs.getString("favorite_stops", null)).isEqualTo("[70]")
    }
}
