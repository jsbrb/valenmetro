package com.gosplan.valenmetro

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.data.TrainRepository
import com.gosplan.valenmetro.data.datasource.TrainDataSource
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * CHARACTERIZATION tests for the station selector as implemented inside
 * [MainActivity.showStationSelector].
 *
 * These pin the observable contract BEFORE the planned extraction into a
 * dedicated class: section ordering (favorites → recents → all), accent-
 * insensitive search filtering, the empty-state message, and what a station
 * tap must persist (selected id/name + recents LRU front-insert) and trigger
 * (header label update, dialog dismiss).
 *
 * The board is launched with AppContainer test-overrides so no real GTFS or
 * network is involved. The dialog is opened deterministically by tapping the
 * station header (NOT via the auto-show path, whose trigger races collector
 * dispatch between two StateFlows and is therefore not relied upon here).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StationSelectorCharacterizationTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    private val stops = listOf(
        Stop(id = 10, name = "Torrent"),
        Stop(id = 20, name = "Alboraya Palmaret"),
        Stop(id = 30, name = "Picassent")
    )

    /** Fake full provider: instant load, fixed stop list, one scheduled train. */
    private class FakeSource(private val stops: List<Stop>) : TrainDataSource {
        override suspend fun loadData() {}
        override suspend fun getStops(): List<Stop> = stops
        override suspend fun getLinesForStop(stopId: Int): Set<String> = setOf("1")
        override suspend fun getNextTrains(stopId: Int, limit: Int): TrainResult =
            TrainResult.Scheduled(
                listOf(Train(line = "1", destination = "Rafelbunyol", minutes = 5, arrivalTime = "08:05"))
            )
    }

    private var controller: ActivityController<MainActivity>? = null

    @Before
    fun setUp() {
        AppContainer.trainRepositoryFactory = { TrainRepository(remote = null, local = FakeSource(stops)) }
        AppContainer.incidenciasRepositoryFactory = { null }
        prefs().edit()
            .remove("selected_stop_id")
            .remove("selected_stop_name")
            .remove("recent_stops")
            .remove("favorite_stops")
            .apply()
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        AppContainer.trainRepositoryFactory = null
        AppContainer.incidenciasRepositoryFactory = null
    }

    private fun prefs() = application.getSharedPreferences("metro_torrent_prefs", 0)

    /**
     * Launch the board, drain the looper and open the selector by tapping the
     * station header — deliberately NOT via the auto-show path, whose trigger
     * depends on collector dispatch order between two StateFlows (see the
     * selectorAutoShown race note; a click is the deterministic user action).
     */
    private fun launchBoardWithSelector(): AlertDialog {
        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = ctrl
        shadowOf(android.os.Looper.getMainLooper()).runToEndOfTasks()

        ctrl.get().findViewById<View>(R.id.stationNameContainer).performClick()
        shadowOf(android.os.Looper.getMainLooper()).runToEndOfTasks()

        val dialog = ShadowDialog.getLatestDialog()
        assertThat(dialog).isNotNull()
        assertThat(dialog!!.isShowing()).isTrue()
        return dialog as AlertDialog
    }

    private fun listViewIn(dialog: AlertDialog): ListView =
        findListView(dialog.findViewById(android.R.id.content) ?: error("dialog content missing"))
            ?: error("ListView missing from selector")

    private fun editTextIn(dialog: AlertDialog): EditText =
        findEditText(dialog.findViewById(android.R.id.content) ?: error("dialog content missing"))
            ?: error("search EditText missing from selector")

    private fun findListView(view: View): ListView? {
        if (view is ListView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findListView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findEditText(view: View): EditText? {
        if (view is EditText) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findEditText(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findTextView(view: View, predicate: (TextView) -> Boolean): TextView? {
        if (view is TextView && predicate(view)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findTextView(view.getChildAt(i), predicate)?.let { return it }
            }
        }
        return null
    }

    private fun rowTexts(listView: ListView): List<String> {
        val adapter = listView.adapter
        return (0 until adapter.count).map { position ->
            val view = adapter.getView(position, null, listView)
            when (val item = view) {
                is TextView -> item.text.toString()
                else -> item.findViewById<TextView>(R.id.stationName)?.text?.toString() ?: "?"
            }
        }
    }

    // ─── Sections ────────────────────────────────────────────────────────────

    @Test
    fun `selector auto-opens on first launch when no station is saved`() {
        // Regression lock for the auto-open race: MainViewModel populates the
        // stops StateFlow before emitting NoStationSelected, so reading the
        // snapshot (not a second collector's field) must always show the
        // dialog on a cold start without a saved station.
        prefs().edit().putString("favorite_stops", "[10]").putString("recent_stops", "[20]").apply()

        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(android.os.Looper.getMainLooper()).runToEndOfTasks()

        val dialog = ShadowDialog.getLatestDialog()
        assertThat(dialog).isNotNull()
        assertThat(dialog!!.isShowing()).isTrue()

        val rows = rowTexts(listViewIn(dialog as AlertDialog))
        assertThat(rows).containsExactly(
            "★ FAVORITAS", "TORRENT",
            "RECIENTES", "ALBORAYA PALMARET",
            "TODAS", "PICASSENT"
        ).inOrder()
    }

    @Test
    fun `selector lists favorites, then recents, then all stations`() {
        // Pre-configure: 10 favorite, 20 recent, 30 plain.
        prefs().edit().putString("favorite_stops", "[10]").putString("recent_stops", "[20]").apply()

        val dialog = launchBoardWithSelector()
        val rows = rowTexts(listViewIn(dialog))

        assertThat(rows).containsExactly(
            "★ FAVORITAS", "TORRENT",
            "RECIENTES", "ALBORAYA PALMARET",
            "TODAS", "PICASSENT"
        ).inOrder()
    }

    // ─── Search filtering (accent-insensitive) + empty state ─────────────────

    @Test
    fun `search filters rows and unknown query shows the empty-state message`() {
        val dialog = launchBoardWithSelector()
        val search = editTextIn(dialog)

        search.setText("picassent") // lowercase vs stored "Picassent"
        shadowOf(android.os.Looper.getMainLooper()).idle()

        assertThat(rowTexts(listViewIn(dialog))).containsExactly("TODAS", "PICASSENT").inOrder()

        search.setText("zzz-no-existe")
        shadowOf(android.os.Looper.getMainLooper()).idle()

        val empty = findTextView(dialog.findViewById(android.R.id.content)!!) { tv ->
            tv.text == application.getString(R.string.no_stations_found)
        }
        assertThat(empty).isNotNull()
        assertThat(empty!!.visibility).isEqualTo(View.VISIBLE)
    }

    // ─── Selection contract: persist + recents + header + dismiss ────────────

    @Test
    fun `tapping a station persists selection, front-inserts recents, updates header and dismisses`() {
        prefs().edit().putString("recent_stops", "[10,20]").apply()

        val dialog = launchBoardWithSelector()
        val board = controller!!.get()
        val listView = listViewIn(dialog)

        // Items: 0 HDR(RECIENTES) 1 TORRENT 2 ALBORAYA 3 HDR(TODAS) 4 PICASSENT
        val position = 4
        listView.performItemClick(listView.adapter.getView(position, null, listView), position, listView.adapter.getItemId(position))
        shadowOf(android.os.Looper.getMainLooper()).idle()

        assertThat(prefs().getInt("selected_stop_id", -1)).isEqualTo(30)
        assertThat(prefs().getString("selected_stop_name", null)).isEqualTo("Picassent")
        assertThat(prefs().getString("recent_stops", null)).isEqualTo("[30,10,20]")
        assertThat(board.findViewById<TextView>(R.id.stationName).text.toString()).isEqualTo("PICASSENT")
        assertThat(dialog.isShowing()).isFalse()
    }
}
