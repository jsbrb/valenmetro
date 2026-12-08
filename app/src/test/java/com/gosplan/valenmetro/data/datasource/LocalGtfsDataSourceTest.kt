package com.gosplan.valenmetro.data.datasource

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.ErrorReason
import com.gosplan.valenmetro.model.TrainResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric integration tests for [LocalGtfsDataSource] using the real
 * bundled GTFS assets in `app/src/main/assets/gtfs/`.
 *
 * Unlike the MockK-based unit tests for [RemoteMetroApiDataSource] and
 * [TrainRepository], these tests exercise the full GTFS parsing pipeline —
 * from asset file I/O through [com.gosplan.valenmetro.parser.GtfsParser] to
 * [TrainResult.Scheduled].
 *
 * Tests are split into two categories:
 *
 * 1. **Deterministic** — always pass regardless of wall-clock time: static
 *    reads, error paths, pre-`loadData` state, and the injected-`clock` tests
 *    that freeze the instant (STALE_DATA expiry, fixed mid-morning service).
 *
 * 2. **Time-dependent** — gated by [assumeTrue] on `TrainResult.Scheduled`.
 *    These run against the DEFAULT wall clock, so outside the ~06:00–23:30
 *    operating window they skip instead of failing. The injected-clock tests
 *    above cover the same ground deterministically; the assume-gated pair
 *    remains as proof the default clock path still behaves.
 *
 * **SDK note**: Robolectric 4.11.1 supports up to SDK 34. The project targets
 * SDK 35, so `@Config(sdk = [34])` is required to avoid an
 * "Unable to resolve SDK 35" error.
 *
 * **Discovery**: When no upcoming trains are found, [LocalGtfsDataSource]
 * returns [TrainResult.Error] — NOT [TrainResult.Scheduled] with an empty
 * list. The "empty list within Scheduled" scenario from the task spec does
 * not match the implementation. The `limit = 0` test below exercises this
 * path deterministically.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalGtfsDataSourceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var dataSource: LocalGtfsDataSource

    @Before
    fun setUp() = runBlocking {
        dataSource = LocalGtfsDataSource(context)
        dataSource.loadData()
    }

    // ─── getStops: deterministic ─────────────────────────────────────────

    @Test
    fun `getStops returns all 144 stops from GTFS`() = runTest {
        val stops = dataSource.getStops()

        assertThat(stops).hasSize(144)
    }

    @Test
    fun `getStops returns stops sorted alphabetically by name`() = runTest {
        val stops = dataSource.getStops()

        // GtfsParser.parseStops sorts by name.lowercase()
        for (i in 1 until stops.size) {
            assertThat(stops[i].name.lowercase())
                .isAtLeast(stops[i - 1].name.lowercase())
        }
    }

    @Test
    fun `getStops contains known stop Torrent with id 17`() = runTest {
        val stops = dataSource.getStops()

        val torrent = stops.find { it.id == 17 }
        assertThat(torrent).isNotNull()
        assertThat(torrent!!.name).isEqualTo("Torrent")
    }

    @Test
    fun `getStops returns empty list before loadData`() = runTest {
        val unloadedSource = LocalGtfsDataSource(context)

        assertThat(unloadedSource.getStops()).isEmpty()
    }

    // ─── getNextTrains: error cases (deterministic) ──────────────────────

    /**
     * Builds a fully loaded source whose wall clock is frozen to [epochMillis].
     * The bundled feed's calendar_dates cover 20261001–20261227 (all service
     * additions); if the GTFS assets are regenerated, keep the fixed dates
     * below inside the new window.
     */
    private fun sourcedAtLocalDateTime(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int = 0
    ): LocalGtfsDataSource {
        val millis = java.time.LocalDate.of(year, month, day)
            .atTime(hour, minute)
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        return LocalGtfsDataSource(context, clock = { millis })
    }

    @Test
    fun `getNextTrains returns STALE_DATA when injected clock is past the feed window`() = runTest {
        // Deterministic thanks to the injected clock: 2027 is beyond the bundled
        // calendar's max date (20261227), so expiry fires regardless of wall time.
        val staleSource = sourcedAtLocalDateTime(2027, 6, 15, 12)
        staleSource.loadData()

        val result = staleSource.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        assertThat((result as TrainResult.Error).errorType).isEqualTo(ErrorReason.STALE_DATA)
    }

    @Test
    fun `getNextTrains returns scheduled trains at a fixed mid-morning instant`() = runTest {
        // 2026-10-01 is a service-addition day in the bundled feed; service
        // 2711 runs ~400 trains through stop 70 (Colón) that day, so 08:00 is
        // a deterministic in-service instant — no assumeTrue needed.
        val daySource = sourcedAtLocalDateTime(2026, 10, 1, 8)
        daySource.loadData()

        val result = daySource.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Scheduled::class.java)
        val trains = (result as TrainResult.Scheduled).trains
        assertThat(trains).hasSize(10)
        for (i in 1 until trains.size) {
            assertThat(trains[i].minutes).isAtLeast(trains[i - 1].minutes)
        }
        // All arrivals are at or after the frozen 08:00 clock.
        for (train in trains) {
            assertThat(train.arrivalTime)
                .isAtLeast("08:00")  // HH:MM strings compare lexicographically
        }
    }

    @Test
    fun `getNextTrains returns Error before loadData`() = runTest {
        val unloadedSource = LocalGtfsDataSource(context)

        val result = unloadedSource.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        val error = result as TrainResult.Error
        assertThat(error.reason).isEqualTo("GTFS data not loaded")
        assertThat(error.errorType).isEqualTo(ErrorReason.NETWORK_ERROR)
    }

    @Test
    fun `getNextTrains returns Error for unknown stop id`() = runTest {
        // Stop 99999 does not exist in stops.txt — no stop_times will match.
        // The result is Error on any date; the REASON depends on the feed's
        // calendar (see [expectedWhenNoTrains]).
        val result = dataSource.getNextTrains(stopId = 99999, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        assertThat((result as TrainResult.Error).errorType).isEqualTo(expectedWhenNoTrains())
    }

    @Test
    fun `getNextTrains with limit 0 returns Error`() = runTest {
        // take(0) always produces an empty list, which the implementation
        // converts to Error. This deterministically exercises the
        // empty-result path regardless of the calendar.
        val result = dataSource.getNextTrains(stopId = 70, limit = 0)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        assertThat((result as TrainResult.Error).errorType).isEqualTo(expectedWhenNoTrains())
    }

    /**
     * The bundled calendar_dates.txt covers a SUBSET of dates (87 additions
     * between 2026-10-01 and 2026-12-27; intermediate days can be absent).
     * "No trains" tests must expect the reason today's calendar
     * actually produces:
     * - today listed with active service → the empty-result path (NO_DATA);
     * - today listed but explicitly removed → SERVICE_ENDED;
     * - today completely absent from the feed → CALENDAR_GAP.
     */
    private fun expectedWhenNoTrains(): ErrorReason {
        val today = java.time.LocalDate.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
        val entries = com.gosplan.valenmetro.parser.GtfsParser.parseCalendarDates(context)
        return when {
            entries.any { it.date == today && it.exceptionType == 1 } -> ErrorReason.NO_DATA
            entries.any { it.date == today } -> ErrorReason.SERVICE_ENDED
            else -> ErrorReason.CALENDAR_GAP
        }
    }

    // ─── getNextTrains: success cases (time-dependent, assume-gated) ─────

    @Test
    fun `getNextTrains returns Scheduled for valid stop during operating hours`() = runTest {
        // Stop 70 = Colón — a major interchange served by lines 3, 5, 7, 9.
        val result = dataSource.getNextTrains(stopId = 70, limit = 10)

        // Skip if outside operating hours (no future stop_times exist).
        assumeTrue("Outside operating hours — skipping", result is TrainResult.Scheduled)

        val trains = (result as TrainResult.Scheduled).trains
        assertThat(trains).isNotEmpty()
    }

    @Test
    fun `getNextTrains respects limit parameter`() = runTest {
        val result = dataSource.getNextTrains(stopId = 70, limit = 3)

        assumeTrue("Outside operating hours — skipping", result is TrainResult.Scheduled)

        val trains = (result as TrainResult.Scheduled).trains
        assertThat(trains.size).isAtMost(3)
    }

    @Test
    fun `getNextTrains returns trains with correct field mappings`() = runTest {
        val result = dataSource.getNextTrains(stopId = 70, limit = 5)

        assumeTrue("Outside operating hours — skipping", result is TrainResult.Scheduled)

        val trains = (result as TrainResult.Scheduled).trains
        for (train in trains) {
            // line = route short name (e.g. "1", "3", "9")
            assertThat(train.line).isNotEmpty()
            // destination = trip headsign (e.g. "Rafelbunyol", "Marítim")
            assertThat(train.destination).isNotEmpty()
            // arrivalTime = "HH:MM" formatted from GTFS seconds-since-midnight
            assertThat(train.arrivalTime).matches("\\d{2}:\\d{2}")
            // minutes = (arrivalSeconds - nowSeconds) / 60, filtered >= 0
            assertThat(train.minutes).isAtLeast(0)
            // GTFS data has no real-time train unit number
            assertThat(train.trainId).isNull()
            // GTFS routes.txt provides hex colors (e.g. "E3AD43", "D2438C")
            assertThat(train.routeColor).isNotEmpty()
        }
    }

    @Test
    fun `getNextTrains returns trains sorted by minutes ascending`() = runTest {
        val result = dataSource.getNextTrains(stopId = 70, limit = 10)

        assumeTrue("Outside operating hours — skipping", result is TrainResult.Scheduled)

        val trains = (result as TrainResult.Scheduled).trains
        // Implementation sorts by compareBy({ minutes }, { arrivalTime })
        for (i in 1 until trains.size) {
            assertThat(trains[i].minutes).isAtLeast(trains[i - 1].minutes)
        }
    }

    // ─── getLinesForStop: deterministic ──────────────────────────────────

    @Test
    fun `getLinesForStop returns non-empty set for major station`() = runTest {
        // Colón (stop 70) is served by multiple lines — the set must be non-empty.
        // getLinesForStop scans ALL stop_times for this stop regardless of date,
        // so it is not time-dependent.
        val lines = dataSource.getLinesForStop(70)

        assertThat(lines).isNotEmpty()
    }

    @Test
    fun `getLinesForStop returns empty set for unknown stop`() = runTest {
        val lines = dataSource.getLinesForStop(99999)

        assertThat(lines).isEmpty()
    }

    @Test
    fun `getLinesForStop returns empty set before loadData`() = runTest {
        val unloadedSource = LocalGtfsDataSource(context)

        val lines = unloadedSource.getLinesForStop(70)

        assertThat(lines).isEmpty()
    }
}
