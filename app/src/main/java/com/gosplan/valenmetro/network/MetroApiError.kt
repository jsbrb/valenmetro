package com.gosplan.valenmetro.network

/**
 * Typed transport errors for MetroAPI network operations.
 *
 * The spec requires that network failures, HTTP status >= 400, and
 * deserialization errors surface as typed errors to the caller — NOT as
 * uncaught exceptions. The repository layer (Phase 3) catches these and
 * translates them into [com.gosplan.valenmetro.model.TrainResult.Error] or
 * triggers the GTFS fallback.
 *
 * All variants extend [Exception] so they can be thrown from suspend functions
 * and caught with standard Kotlin try-catch, while still carrying structured
 * information for logging and debugging.
 */
sealed class MetroApiError(message: String) : Exception(message) {

    /**
     * The request timed out (connect timeout, socket timeout, or request timeout).
     *
     * @property path The API path that timed out (e.g. "/prevision/20/estado").
     */
    data class Timeout(val path: String) :
        MetroApiError("Request timed out: $path")

    /**
     * No network connectivity or unable to resolve the server host.
     *
     * @property path The API path that was attempted.
     * @property original The underlying network exception.
     */
    data class NoConnectivity(val path: String, val original: Throwable) :
        MetroApiError("No connectivity: $path — ${original.message}")

    /**
     * The server returned an HTTP status code >= 400.
     *
     * @property path       The API path that returned the error.
     * @property statusCode The HTTP status code (e.g. 404, 500).
     * @property body       The raw response body text (for debugging).
     */
    data class HttpError(val path: String, val statusCode: Int, val body: String) :
        MetroApiError("HTTP $statusCode on $path")

    /**
     * The response body could not be deserialized into the expected DTO.
     *
     * @property path  The API path that returned unparseable data.
     * @property original The underlying serialization exception.
     */
    data class ParseError(val path: String, val original: Throwable) :
        MetroApiError("Parse error on $path — ${original.message}")

    /**
     * Any other unexpected transport error not covered by the variants above.
     *
     * @property path  The API path that was attempted.
     * @property original The underlying exception.
     */
    data class Unknown(val path: String, val original: Throwable) :
        MetroApiError("Unknown error on $path — ${original.message}")
}
