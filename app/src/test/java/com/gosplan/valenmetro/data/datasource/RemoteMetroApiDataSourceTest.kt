package com.gosplan.valenmetro.data.datasource

import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.ErrorReason
import com.gosplan.valenmetro.model.TrainResult
import com.gosplan.valenmetro.network.MetroApi
import com.gosplan.valenmetro.network.MetroApiError
import com.gosplan.valenmetro.network.dto.AforoBloqueadoDto
import com.gosplan.valenmetro.network.dto.EstadoParadaDto
import com.gosplan.valenmetro.network.dto.ParadaDto
import com.gosplan.valenmetro.network.dto.PrevisionDto
import com.gosplan.valenmetro.network.dto.PrevisionResponseDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Unit tests for [RemoteMetroApiDataSource] — the health-check gate pattern.
 *
 * Validates:
 * - Unmapped GTFS stop → Error (no API call, triggers GTFS fallback)
 * - Station closed (abierta=false) → Error
 * - Zero predictions → Error
 * - Station open with predictions → RealTime
 * - API transport errors propagate (not swallowed)
 * - Limit truncates predictions
 */
class RemoteMetroApiDataSourceTest {

    private val api = mockk<MetroApi>()
    private val dataSource = RemoteMetroApiDataSource(api)

    private val openEstado = EstadoParadaDto(
        abierta = true,
        estado = "OK",
        idParada = "15",
        prediccionesCount = 5,
        parada = ParadaDto(id = "15", nombre = "Colón", lineas = listOf("3", "5", "9"), zonas = listOf("A"))
    )

    private val samplePrevisiones = PrevisionResponseDto(
        aforoBloqueado = AforoBloqueadoDto(),
        previsiones = listOf(
            PrevisionDto(line = 3, destino = "Rafelbunyol", seconds = 180, hora = "14:03"),
            PrevisionDto(line = 5, destino = "Marítim", seconds = 600, hora = "14:10"),
            PrevisionDto(line = 9, destino = "Alboraya", seconds = 900, hora = "14:15")
        )
    )

    // ─── Unmapped stop ────────────────────────────────────────────────────

    @Test
    fun `unmapped GTFS stop returns Error without calling API`() = runTest {
        // Stop ID 999 is not in StopIdMapper
        val result = dataSource.getNextTrains(999, 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        assertThat((result as TrainResult.Error).errorType).isEqualTo(ErrorReason.UNKNOWN)
        coVerify(exactly = 0) { api.getEstado(any()) }
        coVerify(exactly = 0) { api.getPrevisiones(any()) }
    }

    // ─── Station closed ───────────────────────────────────────────────────

    @Test
    fun `mapped stop station closed returns Error`() = runTest {
        coEvery { api.getEstado(any()) } returns openEstado.copy(abierta = false)

        val result = dataSource.getNextTrains(70, 10) // GTFS 70 → API 15

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        assertThat((result as TrainResult.Error).errorType).isEqualTo(ErrorReason.STATION_CLOSED)
        coVerify(exactly = 0) { api.getPrevisiones(any()) }
    }

    // ─── Zero predictions ─────────────────────────────────────────────────

    @Test
    fun `mapped stop zero predictions returns Error`() = runTest {
        coEvery { api.getEstado(any()) } returns openEstado.copy(prediccionesCount = 0)

        val result = dataSource.getNextTrains(70, 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
        assertThat((result as TrainResult.Error).errorType).isEqualTo(ErrorReason.NO_DATA)
        coVerify(exactly = 0) { api.getPrevisiones(any()) }
    }

    // ─── Success ──────────────────────────────────────────────────────────

    @Test
    fun `mapped open station with predictions returns RealTime`() = runTest {
        coEvery { api.getEstado(any()) } returns openEstado
        coEvery { api.getPrevisiones(any()) } returns samplePrevisiones

        val result = dataSource.getNextTrains(70, 10)

        assertThat(result).isInstanceOf(TrainResult.RealTime::class.java)
        val trains = (result as TrainResult.RealTime).trains
        assertThat(trains).hasSize(3)
        assertThat(trains[0].line).isEqualTo("3")
        assertThat(trains[0].destination).isEqualTo("Rafelbunyol")
        assertThat(trains[0].minutes).isEqualTo(3) // 180/60
        assertThat(trains[1].line).isEqualTo("5")
        assertThat(trains[2].line).isEqualTo("9")
    }

    @Test
    fun `limit truncates predictions to requested count`() = runTest {
        coEvery { api.getEstado(any()) } returns openEstado
        coEvery { api.getPrevisiones(any()) } returns samplePrevisiones // 3 predictions

        val result = dataSource.getNextTrains(70, 2)

        assertThat(result).isInstanceOf(TrainResult.RealTime::class.java)
        assertThat((result as TrainResult.RealTime).trains).hasSize(2)
    }

    @Test
    fun `open station but empty predictions list returns Error`() = runTest {
        coEvery { api.getEstado(any()) } returns openEstado // count > 0 in estado
        coEvery { api.getPrevisiones(any()) } returns
            PrevisionResponseDto(previsiones = emptyList()) // but parse returns empty

        val result = dataSource.getNextTrains(70, 10)

        assertThat(result).isInstanceOf(TrainResult.Error::class.java)
    }

    // ─── API exception propagation ────────────────────────────────────────

    @Test
    fun `estado API exception propagates without being caught`() = runTest {
        coEvery { api.getEstado(any()) } throws
            MetroApiError.NoConnectivity("/prevision/15/estado", RuntimeException("No network"))

        // The datasource should NOT catch transport errors — the repository does.
        var caught: Exception? = null
        try {
            dataSource.getNextTrains(70, 10)
        } catch (e: Exception) {
            caught = e
        }
        assertThat(caught).isInstanceOf(MetroApiError.NoConnectivity::class.java)
    }

    @Test
    fun `previsions API exception propagates without being caught`() = runTest {
        coEvery { api.getEstado(any()) } returns openEstado
        coEvery { api.getPrevisiones(any()) } throws
            MetroApiError.Timeout("/prevision/15/parse")

        var caught: Exception? = null
        try {
            dataSource.getNextTrains(70, 10)
        } catch (e: Exception) {
            caught = e
        }
        assertThat(caught).isInstanceOf(MetroApiError.Timeout::class.java)
    }

    @Test
    fun `http error propagates without being caught`() = runTest {
        coEvery { api.getEstado(any()) } throws
            MetroApiError.HttpError("/prevision/15/estado", 500, "Internal Server Error")

        var caught: Exception? = null
        try {
            dataSource.getNextTrains(70, 10)
        } catch (e: Exception) {
            caught = e
        }
        assertThat(caught).isInstanceOf(MetroApiError.HttpError::class.java)
    }

    // NOTE: the old `getStops returns empty list` test was removed with the
    // ISP split — RemoteMetroApiDataSource now implements only
    // TrainPredictionSource, so "remote is not a station directory" is
    // enforced by the type system instead of a runtime stub + test.
}
