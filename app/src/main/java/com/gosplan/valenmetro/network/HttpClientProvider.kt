package com.gosplan.valenmetro.network

import com.gosplan.valenmetro.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.DefaultRequest
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * Application User-Agent sent with every MetroAPI request.
 *
 * Format: `appName/version (platform; contact=email)` per the spec.
 * The app name matches the product (ValenMetro); verified against the
 * live API that the server accepts any well-formed User-Agent.
 */
private val USER_AGENT = "ValenMetro/${BuildConfig.VERSION_NAME} (Android; contact=dev@thenorthcode.es)"

/**
 * Creates and configures the single Ktor [HttpClient] used for all MetroAPI
 * communication.
 *
 * ## Configuration summary
 *
 * | Aspect             | Value                                                        |
 * |--------------------|-------------------------------------------------------------|
 * | Engine             | OkHttp (stable on Android, matches design decision)         |
 * | User-Agent         | Mandatory interceptor — injected on every request            |
 * | Bearer auth        | Optional — sent only when [BuildConfig.METROAPI_KEY] is set  |
 * | Content negotiation| kotlinx.serialization JSON, lenient (unknown keys ignored)   |
 * | Connect timeout    | 10 seconds                                                  |
 * | Request timeout    | 15 seconds                                                  |
 * | Socket timeout     | 15 seconds                                                  |
 * | Logging            | HEADERS level in debug builds, NONE in release              |
 *
 * ## Lenient JSON parsing
 *
 * The JSON config sets:
 * - `ignoreUnknownKeys = true` — extra fields from API additions are skipped
 * - `isLenient = true` — tolerates non-spec JSON quirks
 * - `coerceInputValues = true` — invalid enum values fall back to defaults
 * - `explicitNulls = false` — null fields omitted when encoding (cleaner cache)
 *
 * @return A configured [HttpClient]. The caller is responsible for its
 *         lifecycle (closing when the app shuts down — typically never for a
 *         process-scoped singleton).
 */
@OptIn(ExperimentalSerializationApi::class)
fun createMetroApiClient(): HttpClient = HttpClient(OkHttp) {

    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        })
    }

    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = 15_000
        socketTimeoutMillis = 15_000
    }

    install(Logging) {
        level = if (BuildConfig.DEBUG) LogLevel.HEADERS else LogLevel.NONE
        logger = object : Logger {
            override fun log(message: String) {
                android.util.Log.d("MetroApi", message)
            }
        }
    }

    install(DefaultRequest) {
        header(HttpHeaders.UserAgent, USER_AGENT)
        if (BuildConfig.METROAPI_KEY.isNotBlank()) {
            header(HttpHeaders.Authorization, "Bearer ${BuildConfig.METROAPI_KEY}")
        }
        contentType(ContentType.Application.Json)
        accept(ContentType.Application.Json)
    }
}
