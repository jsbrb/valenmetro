package com.gosplan.valenmetro.data

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.data.datasource.TrainDataSource
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Unit tests for [TrainRepository]'s online-first fallback chain.
 *
 * Covers all four spec scenarios:
 * - Remote success → RealTime
 * - Remote fails → Scheduled fallback
 * - Both fail → Error
 * - Feature flag off (remote=null) → pure local
 *
 * Uses MockK to mock [TrainDataSource] interfaces — no real network or GTFS
 * data involved.
 */
class TrainRepositoryFallbackTest {

    private val remote = mockk<TrainDataSource>()
    private val local = mockk<TrainDataSource>()

    private val sampleTrains = listOf(
        Train(line = "3", destination = "Rafelbunyol", minutes = 5, arrivalTime = "14:05"),
        Train(line = "5", destination = "Marítim", minutes = 12, arrivalTime = "14:12")
    )

    // ─── Scenario: Remote success → RealTime ──────────────────────────────

    @Test
    fun `remote succeeds returns RealTime without calling local`() = runTest {
        coEvery { remote.getNextTrains(any(), any()) } returns TrainResult.RealTime(sampleTrains)

        val repo = TrainRepository(remote = remote, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.RealTime::class.java)
        val realTime = result as TrainResult.RealTime
        assertThat(realTime.trains).hasSize(2)
        assertThat(realTime.trains[0].line).isEqualTo("3")
        // Local MUST NOT be called when remote succeeds
        coVerify(exactly = 0) { local.getNextTrains(any(), any()) }
    }

    // ─── Scenario: Remote fails → Scheduled fallback ──────────────────────

    @Test
    fun `remote throws exception falls back to local Scheduled`() = runTest {
        coEvery { remote.getNextTrains(any(), any()) } throws RuntimeException("Network error")
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Scheduled(sampleTrains)

        val repo = TrainRepository(remote = remote, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Scheduled::class.java)
        assertThat((result as TrainResult.Scheduled).trains).hasSize(2)
        coVerify(exactly = 1) { local.getNextTrains(any(), any()) }
    }

    @Test
    fun `remote returns Error falls back to local`() = runTest {
        coEvery { remote.getNextTrains(any(), any()) } returns TrainResult.Error("Station closed")
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Scheduled(sampleTrains)

        val repo = TrainRepository(remote = remote, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Scheduled::class.java)
        coVerify(exactly = 1) { local.getNextTrains(any(), any()) }
    }

    @Test
    fun `remote returns Error does not propagate the error to caller when local succeeds`() = runTest {
        coEvery { remote.getNextTrains(any(), any()) } returns TrainResult.Error("No predictions")
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Scheduled(sampleTrains)

        val repo = TrainRepository(remote = remote, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        // The result should be Scheduled, not Error
        assertThat(result).isInstanceOf(TrainResult.Scheduled::class.java)
    }

    // ─── Scenario: Both fail → Error ──────────────────────────────────────

    @Test
    fun `both sources fail returns Error`() = runTest {
        coEvery { remote.getNextTrains(any(), any()) } throws RuntimeException("Network error")
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Error("No GTFS data")

        val repo = TrainRepository(remote = remote, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        assertThat((result as TrainResult.Error).reason).isEqualTo("No GTFS data")
    }

    @Test
    fun `both sources return Error returns Error`() = runTest {
        coEvery { remote.getNextTrains(any(), any()) } returns TrainResult.Error("Remote down")
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Error("No GTFS data")

        val repo = TrainRepository(remote = remote, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
    }

    // ─── Scenario: Feature flag off (remote=null) → pure local ────────────

    @Test
    fun `remote cancellation propagates and must not fall back to local`() = runTest {
        // Regression lock: swallowing CancellationException here would break
        // structured concurrency (screen-recreation leaks of the old job).
        coEvery { remote.getNextTrains(any(), any()) } throws
            CancellationException("scope cancelled")
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Scheduled(sampleTrains)

        val repo = TrainRepository(remote = remote, local = local)
        var caught: Throwable? = null
        try {
            repo.getNextTrains(stopId = 70, limit = 10)
        } catch (e: Throwable) {
            caught = e
        }

        assertThat(caught).isInstanceOf(CancellationException::class.java)
        coVerify(exactly = 0) { local.getNextTrains(any(), any()) }
    }

    @Test
    fun `remote null uses local directly`() = runTest {
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Scheduled(sampleTrains)

        val repo = TrainRepository(remote = null, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Scheduled::class.java)
    }

    @Test
    fun `remote null does not attempt any remote call`() = runTest {
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Scheduled(sampleTrains)

        val repo = TrainRepository(remote = null, local = local)
        repo.getNextTrains(stopId = 70, limit = 10)

        // Only local should be called — exactly once
        coVerify(exactly = 1) { local.getNextTrains(any(), any()) }
    }

    @Test
    fun `remote null local fails returns Error`() = runTest {
        coEvery { local.getNextTrains(any(), any()) } returns TrainResult.Error("No data")

        val repo = TrainRepository(remote = null, local = local)
        val result = repo.getNextTrains(stopId = 70, limit = 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
    }

    // ─── Delegation tests ─────────────────────────────────────────────────

    @Test
    fun `getStops delegates to local`() = runTest {
        coEvery { local.getStops() } returns emptyList()

        val repo = TrainRepository(remote = remote, local = local)
        repo.getStops()

        coVerify(exactly = 1) { local.getStops() }
    }

    @Test
    fun `loadData delegates to local`() = runTest {
        coEvery { local.loadData() } returns Unit

        val repo = TrainRepository(remote = remote, local = local)
        repo.loadData()

        coVerify(exactly = 1) { local.loadData() }
    }

    @Test
    fun `getLinesForStop delegates to local`() = runTest {
        coEvery { local.getLinesForStop(any()) } returns setOf("1", "3")

        val repo = TrainRepository(remote = remote, local = local)
        val lines = repo.getLinesForStop(70)

        assertThat(lines).containsExactly("1", "3")
        coVerify(exactly = 1) { local.getLinesForStop(70) }
    }
}
