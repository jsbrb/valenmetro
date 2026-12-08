package com.gosplan.valenmetro

import android.content.Context
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withParent
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.gosplan.valenmetro.data.TrainRepository
import com.gosplan.valenmetro.data.datasource.TrainDataSource
import com.gosplan.valenmetro.data.incidencias.IncidenciasCache
import com.gosplan.valenmetro.data.incidencias.IncidenciasDisplay
import com.gosplan.valenmetro.data.incidencias.IncidenciasRepository
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import com.gosplan.valenmetro.network.MetroApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import org.hamcrest.CoreMatchers.not
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Espresso instrumented tests for [MainActivity] UI state.
 *
 * Verifies two key UI behaviors:
 * 1. **Provenance badge toggling** — "EN VIVO" for [TrainResult.RealTime],
 *    "PROGRAMADO" for [TrainResult.Scheduled].
 * 2. **Incident banner visibility** — hidden when there are no active incidents,
 *    visible when a global-banner-classified incident exists.
 *
 * ## Testing approach
 *
 * The app uses a manual service-locator DI ([AppContainer]). Tests override the
 * factory lambdas in `@Before` to inject fake data sources that return controlled
 * [TrainResult] and [IncidenciasDisplay] values. This avoids real network calls
 * and makes tests deterministic.
 *
 * ## Async handling
 *
 * MainActivity loads data via `lifecycleScope` coroutines that switch to
 * `Dispatchers.IO`. Espresso only tracks the main-thread message queue, not IO
 * dispatchers. Since the fake data sources return instantly (no I/O), a short
 * sleep after `ActivityScenario.launch` is sufficient for coroutine scheduling
 * to complete and the UI to be updated on the main thread.
 *
 * ## Production code changes for testability
 *
 * - [AppContainer] gained `@VisibleForTesting` factory override fields.
 * - [IncidenciasRepository] was made `open` so tests can subclass it.
 *
 * Both changes are zero-impact in production (overrides default to null, the
 * `open` keyword only allows subclassing).
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class MainActivityUiTest {

    companion object {
        // Reference the production contract directly: if a value ever changes,
        // the test setup would silently target the wrong prefs file.
        private const val PREFS_NAME = SettingsManager.PREFS_NAME
        private const val PREF_STOP_ID = SettingsManager.PREF_STOP_ID
        private const val PREF_STOP_NAME = SettingsManager.PREF_STOP_NAME

        private const val TEST_STOP_ID = 42
        private const val TEST_STOP_NAME = "Test Station"

        /**
         * Wait time (ms) for coroutine scheduling after activity launch.
         *
         * Fake data sources return instantly, so this only covers the overhead
         * of coroutine dispatch + context switch from IO back to Main.
         * 500 ms is generous; typical completion is under 50 ms.
         */
        private const val ASYNC_SETTLE_MS = 500L
    }

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    // ── Setup / Teardown ────────────────────────────────────────────────

    @Before
    fun setUp() {
        clearStationPrefs()
    }

    @After
    fun tearDown() {
        // Restore production behavior — MUST clear overrides so subsequent
        // test classes (or the app itself) get real repositories.
        AppContainer.trainRepositoryFactory = null
        AppContainer.incidenciasRepositoryFactory = null
        clearStationPrefs()
    }

    // ── Provenance Badge Tests ──────────────────────────────────────────

    /**
     * When the repository returns [TrainResult.RealTime], the provenance badge
     * must be visible and display "EN VIVO".
     */
    @Test
    fun provenanceBadge_showsEnVivo_whenRealTimeData() {
        setupStationSelected(
            trainResult = TrainResult.RealTime(
                listOf(
                    Train(
                        line = "1",
                        destination = "Castelló",
                        minutes = 5,
                        arrivalTime = "14:05"
                    )
                )
            )
        )

        ActivityScenario.launch(MainActivity::class.java)
        waitForAsync()

        onView(withId(R.id.provenanceIndicator))
            .check(matches(isDisplayed()))
        onView(withId(R.id.provenanceIndicator))
            .check(matches(withText(targetContext.getString(R.string.provenance_live))))
    }

    /**
     * When the repository returns [TrainResult.Scheduled], the provenance badge
     * must be visible and display "PROGRAMADO".
     */
    @Test
    fun provenanceBadge_showsProgramado_whenScheduledData() {
        setupStationSelected(
            trainResult = TrainResult.Scheduled(
                listOf(
                    Train(
                        line = "3",
                        destination = "Rafelbunyol",
                        minutes = 12,
                        arrivalTime = "14:12"
                    )
                )
            )
        )

        ActivityScenario.launch(MainActivity::class.java)
        waitForAsync()

        onView(withId(R.id.provenanceIndicator))
            .check(matches(isDisplayed()))
        onView(withId(R.id.provenanceIndicator))
            .check(matches(withText(targetContext.getString(R.string.provenance_scheduled))))
    }

    // ── Incident Banner Tests ───────────────────────────────────────────

    /**
     * When there are no active incidents, the incidencias banner must be
     * hidden (visibility = GONE).
     *
     * This test launches with no station selected — the app shows the
     * "select station" prompt and never starts the incidencias refresh loop.
     * The banner remains at its XML default (visibility = gone).
     */
    @Test
    fun incidenciasBanner_isGone_byDefault() {
        setupNoStation()

        ActivityScenario.launch(MainActivity::class.java)
        waitForAsync()

        onView(withId(R.id.incidenciasBanner))
            .check(matches(notDisplayed()))
    }

    /**
     * When a global-banner-classified incident exists, the incidencias banner
     * must be visible and contain the incident text.
     *
     * The fake [IncidenciasRepository] returns an [IncidenciasDisplay] with a
     * single global incident (stopped service on multiple lines). The banner
     * should become VISIBLE and render a TextView containing "AVISO".
     */
    @Test
    fun incidenciasBanner_isVisible_whenGlobalIncident() {
        val globalIncident = Incidencia(
            active = true,
            stopped = true,
            delayed = false,
            affectedLines = listOf("L1", "L3", "L5"),
            incidentTypes = listOf("Circulación Interrumpida"),
            text = "Service interrupted on lines 1, 3, and 5",
            sources = listOf("FGV"),
            startTimestamp = null,
            aiClassification = null
        )

        setupStationSelected(
            trainResult = TrainResult.Scheduled(emptyList()),
            incidenciasDisplay = IncidenciasDisplay(
                globalBanner = listOf(globalIncident),
                perStop = emptyList()
            )
        )

        ActivityScenario.launch(MainActivity::class.java)
        waitForAsync()

        // Banner itself must be visible
        onView(withId(R.id.incidenciasBanner))
            .check(matches(isDisplayed()))

        // A child TextView inside the banner must contain the "AVISO" prefix
        onView(
            allOf(
                withText(containsString("AVISO")),
                isChildOfBanner()
            )
        ).check(matches(isDisplayed()))
    }

    // ── Setup Helpers ───────────────────────────────────────────────────

    /**
     * Configures AppContainer overrides for a test where a station IS selected.
     *
     * - Writes the test station to SharedPreferences so MainActivity restores it
     *   in `onCreate` and immediately calls `refreshTrainList()`.
     * - Sets [trainRepositoryFactory] to return a repository wired with a
     *   [FakeTrainDataSource] that returns [trainResult].
     * - Sets [incidenciasRepositoryFactory] to return a [FakeIncidenciasRepository]
     *   that returns [incidenciasDisplay], or null if not provided.
     *
     * @param trainResult       The [TrainResult] to return from `getNextTrains`.
     * @param incidenciasDisplay The [IncidenciasDisplay] to return from
     *                           `getIncidencias`, or null to disable incidencias.
     */
    private fun setupStationSelected(
        trainResult: TrainResult,
        incidenciasDisplay: IncidenciasDisplay? = null
    ) {
        // Persist station selection so onCreate restores it and calls refreshTrainList
        targetContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(PREF_STOP_ID, TEST_STOP_ID)
            .putString(PREF_STOP_NAME, TEST_STOP_NAME)
            .commit()

        // Override train repository with fake data source
        val fakeDataSource = FakeTrainDataSource(
            result = trainResult,
            stops = listOf(Stop(TEST_STOP_ID, TEST_STOP_NAME)),
            lines = setOf("1")
        )
        AppContainer.trainRepositoryFactory = { _ ->
            TrainRepository(remote = null, local = fakeDataSource)
        }

        // Override incidencias repository (or disable if null)
        AppContainer.incidenciasRepositoryFactory = { context ->
            incidenciasDisplay?.let { display ->
                FakeIncidenciasRepository(context, display)
            }
        }
    }

    /**
     * Configures AppContainer overrides for a test where NO station is selected.
     *
     * - Clears SharedPreferences so `currentStopId` defaults to `NO_STATION`.
     * - Sets [trainRepositoryFactory] to return a repository with an empty-stop
     *   fake data source.
     * - Sets [incidenciasRepositoryFactory] to return null (no incidencias UI).
     */
    private fun setupNoStation() {
        clearStationPrefs()

        val fakeDataSource = FakeTrainDataSource(
            result = TrainResult.Scheduled(emptyList()),
            stops = emptyList(),
            lines = emptySet()
        )
        AppContainer.trainRepositoryFactory = { _ ->
            TrainRepository(remote = null, local = fakeDataSource)
        }
        AppContainer.incidenciasRepositoryFactory = { _ -> null }
    }

    /**
     * Clears the station selection from SharedPreferences.
     */
    private fun clearStationPrefs() {
        targetContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    /**
     * Waits for async data loading to complete.
     *
     * Fake data sources return instantly, so this sleep only covers coroutine
     * scheduling overhead (dispatch + IO → Main context switch).
     */
    private fun waitForAsync() {
        Thread.sleep(ASYNC_SETTLE_MS)
    }

    // ── Custom Matchers ─────────────────────────────────────────────────

    /**
     * Matches views whose direct parent is the `incidenciasBanner` LinearLayout.
     *
     * The banner adds TextViews as direct children via `addView`, so
     * `withParent` is sufficient — no recursive descendant search needed.
     */
    private fun isChildOfBanner(): Matcher<View> =
        withParent(withId(R.id.incidenciasBanner))

    /**
     * Matches views that are NOT displayed on screen (GONE, INVISIBLE,
     * or zero-area). Used to verify the banner is hidden.
     */
    private fun notDisplayed(): Matcher<View> = not(isDisplayed())

    // ── Fake Implementations ────────────────────────────────────────────

    /**
     * Fake [TrainDataSource] that returns pre-configured results without any
     * I/O or network calls.
     *
     * Used as the `local` source in a [TrainRepository] — the `remote` source
     * is set to null so the repository returns the fake result directly.
     *
     * @param result The [TrainResult] to return from [getNextTrains].
     * @param stops  The stop list to return from [getStops].
     * @param lines  The line set to return from [getLinesForStop].
     */
    private class FakeTrainDataSource(
        private val result: TrainResult,
        private val stops: List<Stop> = emptyList(),
        private val lines: Set<String> = emptySet()
    ) : TrainDataSource {

        override suspend fun loadData() {
            // No-op — no GTFS data to preload
        }

        override suspend fun getStops(): List<Stop> = stops

        override suspend fun getNextTrains(stopId: Int, limit: Int): TrainResult {
            return result
        }

        override suspend fun getLinesForStop(stopId: Int): Set<String> = lines
    }

    /**
     * Fake [IncidenciasRepository] that returns a pre-configured
     * [IncidenciasDisplay] without any network calls.
     *
     * The super-constructor receives dummy [MetroApi] and [IncidenciasCache]
     * instances that are never used — [getIncidencias] is fully overridden.
     *
     * @param context Android context for creating a dummy [IncidenciasCache].
     * @param display The [IncidenciasDisplay] to return from [getIncidencias].
     */
    private class FakeIncidenciasRepository(
        context: Context,
        private val display: IncidenciasDisplay
    ) : IncidenciasRepository(
        api = MetroApi(HttpClient(OkHttp), "http://test"),
        cache = IncidenciasCache(
            context.getSharedPreferences("test_incidencias_cache", Context.MODE_PRIVATE)
        )
    ) {
        override suspend fun getIncidencias(activeStopLines: Set<String>): IncidenciasDisplay {
            return display
        }
    }
}
