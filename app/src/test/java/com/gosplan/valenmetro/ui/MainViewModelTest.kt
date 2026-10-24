package com.gosplan.valenmetro.ui

import com.gosplan.valenmetro.data.TrainRepository
import com.gosplan.valenmetro.data.incidencias.IncidenciasDisplay
import com.gosplan.valenmetro.data.incidencias.IncidenciasRepository
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * JVM unit tests for [MainViewModel].
 *
 * All dispatchers are virtual (the injected IO dispatcher is the test
 * dispatcher), so the 75s/120s polling loops are verified deterministically
 * by advancing virtual time — no real waiting, no flakiness.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val trainRepo = mockk<TrainRepository>()
    private val incidenciasRepo = mockk<IncidenciasRepository>()

    private val stops = listOf(
        Stop(id = 2, name = "Angel Guimerà"),
        Stop(id = 1, name = "Torrent")
    )
    private val trains = listOf(
        Train(line = "1", destination = "Bétera", minutes = 5, seconds = 300, arrivalTime = "12:05")
    )

    /** Non-empty incidencia used to prove the station-switch reset. */
    private val incidencia = Incidencia(
        active = true,
        stopped = false,
        delayed = true,
        affectedLines = listOf("1"),
        incidentTypes = listOf("Retrasos"),
        text = "Retrasos de 15 minutos en línea 1",
        sources = listOf("twitter"),
        startTimestamp = null
    )

    private var trainFetchCount = 0
    private var incidenciasFetchCount = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        trainFetchCount = 0
        incidenciasFetchCount = 0

        coEvery { trainRepo.loadData() } returns Unit
        coEvery { trainRepo.getStops() } returns stops
        coEvery { trainRepo.getLinesForStop(any()) } returns setOf("1", "2")
        coEvery { trainRepo.getNextTrains(any(), any()) } answers {
            trainFetchCount++
            TrainResult.RealTime(trains)
        }
        coEvery { incidenciasRepo.getIncidencias(any()) } answers {
            incidenciasFetchCount++
            IncidenciasDisplay.EMPTY
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createVm(incidencias: IncidenciasRepository? = incidenciasRepo) =
        MainViewModel(trainRepo, incidencias, ioDispatcher = testDispatcher)

    // ── Initial state ────────────────────────────────────────────────────

    @Test
    fun `initial train state is Loading and incidencias Disabled when repository is null`() =
        runTest(testDispatcher) {
            val vm = createVm(incidencias = null)

            assertEquals(TrainUiState.Loading, vm.trainState.value)
            assertEquals(IncidenciasUiState.Disabled, vm.incidenciasState.value)
            assertTrue(vm.stops.value.isEmpty())
        }

    @Test
    fun `start loads stops and emits NoStationSelected when no stop was saved`() =
        runTest(testDispatcher) {
            val vm = createVm()

            vm.start()
            runCurrent()

            assertEquals(TrainUiState.NoStationSelected, vm.trainState.value)
            // Stops are emitted (sorted with the Spanish collator: "Angel Guimerà" first)
            assertEquals(stops, vm.stops.value)
            // No station → no train fetch, no polling
            assertEquals(0, trainFetchCount)
            coVerify(exactly = 0) { trainRepo.getNextTrains(any(), any()) }
        }

    // ── Cold start with a saved stop ─────────────────────────────────────

    @Test
    fun `start with a preselected stop fetches trains and incidencias immediately`() =
        runTest(testDispatcher) {
            val vm = createVm()

            // Mirrors MainActivity.onCreate: selectStop(savedStopId) then start()
            vm.selectStop(1)
            vm.start()
            runCurrent()

            val state = vm.trainState.value
            assertTrue(state is TrainUiState.Data)
            val result = (state as TrainUiState.Data).result
            assertTrue(result is TrainResult.RealTime)
            assertEquals(trains, (result as TrainResult.RealTime).trains)
            assertEquals(1, trainFetchCount)
            assertEquals(1, incidenciasFetchCount)

            val incidenciasState = vm.incidenciasState.value
            assertTrue(incidenciasState is IncidenciasUiState.Active)
            assertEquals(IncidenciasDisplay.EMPTY, (incidenciasState as IncidenciasUiState.Active).display)

            // The lines serving the selected stop feed incidencias classification
            coVerify(exactly = 1) { trainRepo.getLinesForStop(1) }

            // Cancel the infinite polling loops: runTest advances virtual time
            // until the scheduler is idle after the body, which never happens
            // while a delay() loop is scheduled.
            vm.onHidden()
        }

    @Test
    fun `error result is surfaced as Data with TrainResult Error`() =
        runTest(testDispatcher) {
            coEvery { trainRepo.getNextTrains(any(), any()) } answers {
                trainFetchCount++
                TrainResult.Error("boom")
            }
            val vm = createVm()

            vm.selectStop(1)
            vm.start()
            runCurrent()

            val state = vm.trainState.value
            assertTrue(state is TrainUiState.Data)
            assertTrue((state as TrainUiState.Data).result is TrainResult.Error)

            vm.onHidden() // cancel the polling loops before runTest drains the scheduler
        }

    // ── Polling loops ────────────────────────────────────────────────────

    @Test
    fun `previsions poll every 75s and incidencias every 120s with immediate first fetch`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()

            // Immediate first fetch of both loops
            assertEquals(1, trainFetchCount)
            assertEquals(1, incidenciasFetchCount)

            // Advance 150s virtual time:
            // - previsions tick at 75s and 150s → 2 extra fetches (total 3)
            // - incidencias tick at 120s → 1 extra fetch (total 2)
            advanceTimeBy(150_000)
            runCurrent()

            assertEquals(3, trainFetchCount)
            assertEquals(2, incidenciasFetchCount)

            vm.onHidden() // stop loops before test end
        }

    @Test
    fun `onHidden cancels both polling loops`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()
            assertEquals(1, trainFetchCount)

            vm.onHidden()
            advanceTimeBy(600_000)
            runCurrent()

            assertEquals(1, trainFetchCount)
            assertEquals(1, incidenciasFetchCount)
        }

    @Test
    fun `onVisible restarts the loops with an immediate refresh`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()
            assertEquals(1, trainFetchCount)

            vm.onHidden()
            vm.onVisible()
            runCurrent()

            // The immediate refresh on resume fired exactly one more fetch
            assertEquals(2, trainFetchCount)
            assertEquals(2, incidenciasFetchCount)

            vm.onHidden()
        }

    @Test
    fun `onVisible before data is loaded is a no-op`() =
        runTest(testDispatcher) {
            val vm = createVm()

            vm.onVisible() // start() not called yet → dataLoaded is false
            runCurrent()

            assertEquals(0, trainFetchCount)
        }

    // ── Station selection ────────────────────────────────────────────────

    @Test
    fun `selectStop after initial load without station starts polling and fetches immediately`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.start()
            runCurrent()
            assertEquals(TrainUiState.NoStationSelected, vm.trainState.value)
            assertEquals(0, trainFetchCount)

            vm.selectStop(2)
            runCurrent()

            assertEquals(2, vm.selectedStopId.value)
            assertEquals(1, trainFetchCount)
            assertEquals(1, incidenciasFetchCount)

            vm.onHidden()
        }

    @Test
    fun `reselecting a different stop updates the selection and refetches`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()

            vm.selectStop(2)
            runCurrent()

            assertEquals(2, vm.selectedStopId.value)
            // Immediate fetch from the reselect (plus the original first fetch)
            assertEquals(2, trainFetchCount)
            coVerify(exactly = 1) { trainRepo.getLinesForStop(2) }

            vm.onHidden()
        }

    // ── Station change loading state ─────────────────────────────────────

    @Test
    fun `switching stations drops stale trains and incidencias while loading`() =
        runTest(testDispatcher) {
            coEvery { incidenciasRepo.getIncidencias(any()) } answers {
                incidenciasFetchCount++
                if (incidenciasFetchCount == 1) {
                    IncidenciasDisplay(emptyList(), listOf(incidencia))
                } else {
                    IncidenciasDisplay.EMPTY
                }
            }
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()
            assertTrue(vm.trainState.value is TrainUiState.Data)
            assertEquals(
                1,
                (vm.incidenciasState.value as IncidenciasUiState.Active).display.perStop.size
            )

            vm.selectStop(2)
            // Emitted synchronously, before the fetch coroutine runs: the
            // old station's data is gone the moment the selection changes
            assertEquals(TrainUiState.Loading, vm.trainState.value)
            assertEquals(
                IncidenciasDisplay.EMPTY,
                (vm.incidenciasState.value as IncidenciasUiState.Active).display
            )

            runCurrent()
            assertTrue(vm.trainState.value is TrainUiState.Data)
            assertEquals(2, trainFetchCount)

            vm.onHidden()
        }

    @Test
    fun `reselecting the same station does not flash the loading state`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()
            assertTrue(vm.trainState.value is TrainUiState.Data)

            // Rotation path: onCreate calls selectStop(savedStopId) again —
            // same stop must keep the current state synchronously
            vm.selectStop(1)
            assertTrue(vm.trainState.value is TrainUiState.Data)

            runCurrent()
            assertTrue(vm.trainState.value is TrainUiState.Data)

            vm.onHidden()
        }

    @Test
    fun `polling refresh keeps the previous data without loading state`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()
            assertTrue(vm.trainState.value is TrainUiState.Data)

            advanceTimeBy(75_000L)
            runCurrent()

            assertEquals(2, trainFetchCount)
            assertTrue(vm.trainState.value is TrainUiState.Data)

            vm.onHidden()
        }

    // ── Feature flag off (null incidencias repository) ───────────────────

    @Test
    fun `null incidencias repository keeps state Disabled and never fetches incidencias`() =
        runTest(testDispatcher) {
            val vm = createVm(incidencias = null)
            vm.selectStop(1)
            vm.start()
            runCurrent()
            advanceTimeBy(300_000)
            runCurrent()

            assertEquals(IncidenciasUiState.Disabled, vm.incidenciasState.value)
            assertEquals(0, incidenciasFetchCount)
            // Trains still flow normally with the flag off
            assertEquals(TrainResult.RealTime(trains), (vm.trainState.value as TrainUiState.Data).result)

            vm.onHidden()
        }

    // ── Trip filter (planner handoff) ────────────────────────────────────

    private val mixedTrains = listOf(
        Train(line = "1", destination = "Bétera", minutes = 5, seconds = 300, arrivalTime = "12:05"),
        Train(line = "1", destination = "Castelló", minutes = 8, seconds = 480, arrivalTime = "12:08"),
        Train(line = "3", destination = "Rafelbunyol", minutes = 3, seconds = 180, arrivalTime = "12:03")
    )

    @Test
    fun `trip filter narrows the board to matching line and direction`() =
        runTest(testDispatcher) {
            coEvery { trainRepo.getNextTrains(any(), any()) } answers {
                trainFetchCount++
                TrainResult.RealTime(mixedTrains)
            }
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()

            vm.setTripFilter(line = "1", headsigns = listOf("Bétera"))
            runCurrent()

            val result = (vm.trainState.value as TrainUiState.Data).result
            assertTrue(result is TrainResult.RealTime)
            assertEquals(listOf("Bétera"), (result as TrainResult.RealTime).trains.map { it.destination })

            vm.onHidden()
        }

    @Test
    fun `trip filter matches accents-insensitively in both directions`() =
        runTest(testDispatcher) {
            coEvery { trainRepo.getNextTrains(any(), any()) } answers {
                trainFetchCount++
                TrainResult.RealTime(mixedTrains)
            }
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()

            // Planner sends "Betera" (no accent, as the real-time API does);
            // GTFS serves "Bétera" — the filter must still match.
            vm.setTripFilter(line = "1", headsigns = listOf("Betera"))
            runCurrent()

            val result = (vm.trainState.value as TrainUiState.Data).result
            assertEquals(listOf("Bétera"), (result as TrainResult.RealTime).trains.map { it.destination })

            vm.onHidden()
        }

    @Test
    fun `clearing the trip filter restores the full board`() =
        runTest(testDispatcher) {
            coEvery { trainRepo.getNextTrains(any(), any()) } answers {
                trainFetchCount++
                TrainResult.RealTime(mixedTrains)
            }
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()

            vm.setTripFilter(line = "3", headsigns = listOf("Rafelbunyol"))
            runCurrent()
            assertEquals(
                listOf("Rafelbunyol"),
                ((vm.trainState.value as TrainUiState.Data).result as TrainResult.RealTime)
                    .trains.map { it.destination }
            )

            vm.clearTripFilter()
            runCurrent()
            assertEquals(
                mixedTrains,
                ((vm.trainState.value as TrainUiState.Data).result as TrainResult.RealTime).trains
            )

            vm.onHidden()
        }

    @Test
    fun `active filter widens the fetch window`() =
        runTest(testDispatcher) {
            val vm = createVm()
            vm.selectStop(1)
            vm.start()
            runCurrent()
            coVerify(atLeast = 1) { trainRepo.getNextTrains(any(), 10) }
            coVerify(exactly = 0) { trainRepo.getNextTrains(any(), 30) }

            vm.setTripFilter(line = "1", headsigns = listOf("Bétera"))
            runCurrent()
            coVerify(atLeast = 1) { trainRepo.getNextTrains(any(), 30) }

            vm.onHidden()
        }
}
