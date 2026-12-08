package com.gosplan.valenmetro.network

import com.gosplan.valenmetro.BuildConfig
import com.gosplan.valenmetro.network.dto.EstadoParadaDto
import com.gosplan.valenmetro.network.dto.IncidenciasParseResponseDto
import com.gosplan.valenmetro.network.dto.IncidenciasV2ResponseDto
import com.gosplan.valenmetro.network.dto.PrevisionResponseDto
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import io.ktor.serialization.JsonConvertException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Ktor-based MetroAPI service.
 *
 * Exposes coroutine-native suspend functions for the four MetroAPI endpoints
 * used by this app. All functions throw typed [MetroApiError] on transport
 * failures — the repository layer (Phase 3) catches these and translates them
 * into [com.gosplan.valenmetro.model.TrainResult.Error] or triggers the GTFS
 * fallback.
 *
 * ## Endpoints
 *
 * | Method | Path                         | Purpose                          |
 * |--------|------------------------------|----------------------------------|
 * | GET    | `/prevision/{id}/estado`    | Health-check gate (station open?)|
 * | GET    | `/prevision/{id}/parse`     | Live train predictions           |
 * | GET    | `/v2/incidencias`           | Primary incidencias endpoint     |
 * | GET    | `/incidencias/parse`        | Fallback incidencias endpoint    |
 *
 * The deprecated `/tweets/incidencias` endpoint is NOT defined here.
 *
 * @param client  The configured Ktor [HttpClient] from [createMetroApiClient].
 * @param baseUrl Base URL (defaults to [BuildConfig.METROAPI_BASE_URL]).
 */
class MetroApi(
    private val client: HttpClient,
    private val baseUrl: String = BuildConfig.METROAPI_BASE_URL
) {

    /**
     * Health-check gate: returns station status (open/closed) and metadata.
     *
     * Called before [getPrevisiones] to determine whether live data is
     * available. When `abierta == false` or `prediccionesCount == 0`, the
     * caller skips the predictions fetch and falls back to GTFS.
     *
     * @param paradaId MetroAPI station id (from [com.gosplan.valenmetro.data.StopIdMapper]).
     */
    suspend fun getEstado(paradaId: Int): EstadoParadaDto =
        getDto("/prevision/$paradaId/estado")

    /**
     * Live train predictions for the given station.
     *
     * Should only be called after [getEstado] confirms the station is open.
     *
     * @param paradaId MetroAPI station id.
     */
    suspend fun getPrevisiones(paradaId: Int): PrevisionResponseDto =
        getDto("/prevision/$paradaId/parse")

    /**
     * Primary incidencias endpoint (structured v2 format with boolean flags).
     *
     * This is the first-choice endpoint. On failure, the caller falls back to
     * [getIncidenciasParse].
     */
    suspend fun getIncidenciasV2(): IncidenciasV2ResponseDto =
        getDto("/v2/incidencias")

    /**
     * Fallback incidencias endpoint (simpler legacy format).
     *
     * Used when [getIncidenciasV2] fails (HTTP error, empty, or parse error).
     */
    suspend fun getIncidenciasParse(): IncidenciasParseResponseDto =
        getDto("/incidencias/parse")

    // ───────────────────────────────────────────────────────────────────────
    // Internal: typed-error request wrapper
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Executes a GET request and deserializes the response into [T], converting
     * transport and parse failures into typed [MetroApiError] variants.
     *
     * Error mapping:
     * - HTTP >= 400              → [MetroApiError.HttpError]
     * - Socket/request timeout   → [MetroApiError.Timeout]
     * - DNS / host unreachable   → [MetroApiError.NoConnectivity]
     * - Deserialization failure  → [MetroApiError.ParseError]
     *   (Ktor wraps serialization failures in [JsonConvertException], which is
     *   NOT a [SerializationException] — both are mapped, verified by MetroApiTest)
     * - Anything else            → [MetroApiError.Unknown]
     *
     * Already-typed [MetroApiError] exceptions are re-thrown as-is.
     * [CancellationException] is explicitly re-thrown to preserve structured
     * concurrency — coroutine cancellation MUST NOT be swallowed.
     */
    private suspend inline fun <reified T> getDto(path: String): T {
        return try {
            val response = client.get("$baseUrl$path")
            if (!response.status.isSuccess()) {
                throw MetroApiError.HttpError(path, response.status.value, response.body<String>())
            }
            response.body<T>()
        } catch (e: MetroApiError) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            throw MetroApiError.Timeout(path)
        } catch (e: SocketTimeoutException) {
            throw MetroApiError.Timeout(path)
        } catch (e: UnknownHostException) {
            throw MetroApiError.NoConnectivity(path, e)
        } catch (e: SerializationException) {
            throw MetroApiError.ParseError(path, e)
        } catch (e: JsonConvertException) {
            // Ktor content-negotiation wraps body-deserialization failures in
            // JsonConvertException; semantically identical to a parse error.
            throw MetroApiError.ParseError(path, e)
        } catch (e: CancellationException) {
            // MUST re-throw — swallowing CancellationException breaks structured concurrency
            throw e
        } catch (e: Exception) {
            throw MetroApiError.Unknown(path, e)
        }
    }
}
