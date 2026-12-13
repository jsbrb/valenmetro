package com.gosplan.valenmetro

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.data.TrainRepository
import com.gosplan.valenmetro.data.datasource.TrainDataSource
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import com.gosplan.valenmetro.routing.TripLeg
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * Regression tests for the planner → board station handoff.
 *
 * Bug being pinned: "VER TRENES" persisted the boarding stop only via
 * SharedPreferences (read exclusively in onCreate), but MainActivity is
 * singleTask — when the board was already alive the tap arrived through
 * onNewIntent, which applied the trip filter but never switched stations,
 * so the board kept showing whatever station was open before (often the
 * destination the user had just been looking at).
 *
 * Contract now: the boarding stop travels as intent extras
 * (EXTRA_BOARD_STOP_ID / EXTRA_BOARD_STOP_NAME) and is consumed on BOTH
 * entry paths — onCreate (preferred over prefs) and onNewIntent. A handoff
 * without stop extras must NOT move the station (plain opens keep it).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardStopHandoffTest {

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

    private fun drain() = shadowOf(Looper.getMainLooper()).runToEndOfTasks()

    private fun header(): TextView =
        controller!!.get().findViewById(R.id.stationName)

    private fun banner(): TextView =
        controller!!.get().findViewById(R.id.tripFilterBanner)

    private fun handoffIntent(stopId: Int, stopName: String): Intent =
        Intent(application, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_TRIP_FILTER_LINE, "1")
            putStringArrayListExtra(
                MainActivity.EXTRA_TRIP_FILTER_HEADSIGNS,
                arrayListOf("Rafelbunyol")
            )
            putExtra(MainActivity.EXTRA_BOARD_STOP_ID, stopId)
            putExtra(MainActivity.EXTRA_BOARD_STOP_NAME, stopName)
        }

    @Test
    fun `live board switches to the boarding station when VER TRENES arrives via onNewIntent`() {
        prefs().edit()
            .putInt("selected_stop_id", 20)
            .putString("selected_stop_name", "Alboraya Palmaret")
            .apply()

        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = ctrl
        drain()
        assertThat(header().text.toString()).isEqualTo("ALBORAYA PALMARET")

        ctrl.newIntent(handoffIntent(stopId = 10, stopName = "TORRENT"))
        drain()

        // The boarding stop must win over the previously shown station.
        assertThat(header().text.toString()).isEqualTo("TORRENT")
        assertThat(banner().visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun `plain open without stop extras keeps the current station and clears the filter`() {
        prefs().edit()
            .putInt("selected_stop_id", 10)
            .putString("selected_stop_name", "Torrent")
            .apply()

        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = ctrl
        drain()

        ctrl.newIntent(handoffIntent(stopId = 30, stopName = "PICASSENT"))
        drain()
        assertThat(header().text.toString()).isEqualTo("PICASSENT")

        // Plain board open (e.g. from Home): filter resets, station stays.
        ctrl.newIntent(Intent(application, MainActivity::class.java))
        drain()
        assertThat(header().text.toString()).isEqualTo("PICASSENT")
        assertThat(banner().visibility).isEqualTo(View.GONE)
    }

    @Test
    fun `cold start consumes boarding stop extras over the persisted station`() {
        prefs().edit()
            .putInt("selected_stop_id", 20)
            .putString("selected_stop_name", "Alboraya Palmaret")
            .apply()

        val ctrl = Robolectric.buildActivity(
            MainActivity::class.java,
            handoffIntent(stopId = 30, stopName = "PICASSENT")
        ).setup()
        controller = ctrl
        drain()

        assertThat(header().text.toString()).isEqualTo("PICASSENT")
        assertThat(banner().visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun `planner boardIntent carries line headsigns and boarding stop extras`() {
        val leg = TripLeg(
            line = "1",
            fromStopId = 10,
            toStopId = 30,
            headsignCounts = mapOf("Rafelbunyol" to 4, "Mas del Rosari" to 1),
            seconds = 600
        )

        val intent = TripPlannerActivity.boardIntent(application, leg, "TORRENT")

        assertThat(intent.component?.className).isEqualTo(MainActivity::class.java.name)
        assertThat(intent.getStringExtra(MainActivity.EXTRA_TRIP_FILTER_LINE)).isEqualTo("1")
        assertThat(
            intent.getStringArrayListExtra(MainActivity.EXTRA_TRIP_FILTER_HEADSIGNS)
        ).containsExactly("Rafelbunyol", "Mas del Rosari").inOrder()
        assertThat(intent.getIntExtra(MainActivity.EXTRA_BOARD_STOP_ID, -1)).isEqualTo(10)
        assertThat(intent.getStringExtra(MainActivity.EXTRA_BOARD_STOP_NAME)).isEqualTo("TORRENT")
    }

    @Test
    fun `cold-start handoff is consumed once and not replayed on recreation`() {
        // Production flow: openBoardForLeg writes prefs (boarding stop as the
        // later default) and hands over the extras. Mirror both so a
        // recreation restores the same station through prefs.
        prefs().edit()
            .putInt("selected_stop_id", 30)
            .putString("selected_stop_name", "Picassent")
            .apply()

        val ctrl = Robolectric.buildActivity(
            MainActivity::class.java,
            handoffIntent(stopId = 30, stopName = "PICASSENT")
        ).setup()
        controller = ctrl
        drain()
        assertThat(header().text.toString()).isEqualTo("PICASSENT")
        assertThat(banner().visibility).isEqualTo(View.VISIBLE)

        // Consumption: the live activity intent must no longer carry the handoff.
        val liveIntent = ctrl.get().intent
        assertThat(liveIntent.getIntExtra(MainActivity.EXTRA_BOARD_STOP_ID, -1)).isEqualTo(-1)
        assertThat(liveIntent.getStringExtra(MainActivity.EXTRA_TRIP_FILTER_LINE)).isNull()

        // Recreation (language switch → recreate, system recreation) must NOT
        // resurrect the banner: no banner = no filter.
        controller = ctrl.recreate()
        drain()
        assertThat(banner().visibility).isEqualTo(View.GONE)
        assertThat(header().text.toString()).isEqualTo("PICASSENT")
    }

    @Test
    fun `live handoff via onNewIntent is also consumed once`() {
        prefs().edit()
            .putInt("selected_stop_id", 10)
            .putString("selected_stop_name", "Torrent")
            .apply()

        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = ctrl
        drain()
        assertThat(header().text.toString()).isEqualTo("TORRENT")

        prefs().edit()
            .putInt("selected_stop_id", 30)
            .putString("selected_stop_name", "Picassent")
            .apply()
        ctrl.newIntent(handoffIntent(stopId = 30, stopName = "PICASSENT"))
        drain()
        assertThat(header().text.toString()).isEqualTo("PICASSENT")
        assertThat(banner().visibility).isEqualTo(View.VISIBLE)
        assertThat(ctrl.get().intent.getIntExtra(MainActivity.EXTRA_BOARD_STOP_ID, -1)).isEqualTo(-1)

        controller = ctrl.recreate()
        drain()
        assertThat(banner().visibility).isEqualTo(View.GONE)
        assertThat(header().text.toString()).isEqualTo("PICASSENT")
    }
}
