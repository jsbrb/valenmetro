package com.gosplan.valenmetro.network

import com.google.common.truth.Truth.assertThat
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Unit tests for [MetroApi.getDto] typed-error mapping using Ktor MockEngine.
 *
 * The transport-to-[MetroApiError] table was previously untested: higher layers
 * mocked the API and threw pre-constructed errors, so the actual catch/convert
 * logic in production never ran under test. This file pins every branch:
 * success parse, HTTP >= 400, socket timeout, DNS failure, malformed JSON,
 * cancellation re-throw, and the unknown fallback.
 *
 * No Android dependencies involved — pure JVM.
 */
class MetroApiTest {

    private val baseUrl = "https://api.test"

    private fun apiResponding(
        status: HttpStatusCode,
        body: String,
        requestedPaths: MutableList<String> = mutableListOf()
    ): MetroApi {
        val engine = MockEngine { request ->
            requestedPaths.add(request.url.encodedPath)
            respond(
                content = body,
                status = status,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }
        return MetroApi(client(engine), baseUrl)
    }

    private fun apiThrowing(t: Throwable): MetroApi {
        val engine = MockEngine { throw t }
        return MetroApi(client(engine), baseUrl)
    }

    private fun client(engine: MockEngine): HttpClient =
        HttpClient(engine) { install(ContentNegotiation) { json(appJson) } }

    private val estadoJson = """
        {
          "abierta": true,
          "estado": "Abierta",
          "id_parada": "33",
          "predicciones_count": 5,
          "parada": { "id": "33", "nombre": "Torrent", "lineas": ["1"], "zonas": ["A"] }
        }
    """.trimIndent()

    // ─── Success ─────────────────────────────────────────────────────────────

    @Test
    fun `getEstado parses the open-station payload and hits the right path`() = runTest {
        val paths = mutableListOf<String>()
        val api = apiResponding(HttpStatusCode.OK, estadoJson, paths)

        val dto = api.getEstado(33)

        assertThat(dto.abierta).isTrue()
        assertThat(dto.prediccionesCount).isEqualTo(5)
        assertThat(dto.parada?.nombre).isEqualTo("Torrent")
        assertThat(paths).containsExactly("/prevision/33/estado")
    }

    // ─── HTTP >= 400 → HttpError ─────────────────────────────────────────────

    @Test
    fun `server error maps to HttpError carrying path status and body`() = runTest {
        val api = apiResponding(HttpStatusCode.InternalServerError, "boom")

        var caught: Throwable? = null
        try { api.getEstado(33) } catch (e: Throwable) { caught = e }

        assertThat(caught).isInstanceOf(MetroApiError.HttpError::class.java)
        val error = caught as MetroApiError.HttpError
        assertThat(error.path).isEqualTo("/prevision/33/estado")
        assertThat(error.statusCode).isEqualTo(500)
        assertThat(error.body).isEqualTo("boom")
    }

    // ─── Timeouts → Timeout ──────────────────────────────────────────────────

    @Test
    fun `socket timeout maps to Timeout`() = runTest {
        val api = apiThrowing(SocketTimeoutException("read timed out"))

        var caught: Throwable? = null
        try { api.getIncidenciasV2() } catch (e: Throwable) { caught = e }

        assertThat(caught).isInstanceOf(MetroApiError.Timeout::class.java)
    }

    // ─── DNS / unreachable host → NoConnectivity ─────────────────────────────

    @Test
    fun `unknown host maps to NoConnectivity`() = runTest {
        val api = apiThrowing(UnknownHostException("metroapi.alexbadi.es"))

        var caught: Throwable? = null
        try { api.getIncidenciasParse() } catch (e: Throwable) { caught = e }

        assertThat(caught).isInstanceOf(MetroApiError.NoConnectivity::class.java)
    }

    // ─── Malformed JSON → ParseError ─────────────────────────────────────────

    @Test
    fun `undecodable body maps to ParseError`() = runTest {
        // "null" is valid JSON but cannot deserialize into the target class,
        // even with the lenient policy — a real SerializationException case.
        val api = apiResponding(HttpStatusCode.OK, "null")

        var caught: Throwable? = null
        try { api.getEstado(33) } catch (e: Throwable) { caught = e }

        assertThat(caught).isInstanceOf(MetroApiError.ParseError::class.java)
    }

    // ─── Cancellation re-throw (structured concurrency contract) ─────────────

    @Test
    fun `cancellation is re-thrown unchanged and not wrapped`() = runTest {
        val api = apiThrowing(CancellationException("scope cancelled"))

        var caught: Throwable? = null
        try { api.getEstado(33) } catch (e: Throwable) { caught = e }

        assertThat(caught).isInstanceOf(CancellationException::class.java)
        assertThat(caught).isNotInstanceOf(MetroApiError::class.java)
    }

    // ─── Anything else → Unknown ─────────────────────────────────────────────

    @Test
    fun `unexpected exception maps to Unknown`() = runTest {
        val api = apiThrowing(IllegalStateException("engine weirdness"))

        var caught: Throwable? = null
        try { api.getEstado(33) } catch (e: Throwable) { caught = e }

        assertThat(caught).isInstanceOf(MetroApiError.Unknown::class.java)
    }
}
