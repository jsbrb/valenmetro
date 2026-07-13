package com.gosplan.valenmetro.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response wrapper for the fallback endpoint `GET /incidencias/parse`.
 *
 * This is the simpler legacy format used when `/v2/incidencias` fails (HTTP
 * error, empty, or parse error). The inner list was empty during Phase 0
 * testing (no active incidents at scan time). The structure is defined per API
 * documentation and lenient parsing tolerates any field additions.
 *
 * @see <a href="engram:discovery/metroapi-incidencias-dto">Phase 0 verified shape</a>
 */
@Serializable
data class IncidenciasParseResponseDto(
    @SerialName("incidencias_alexbadi") val incidenciasAlexbadi: List<IncidenciaParseDto> = emptyList()
)

/**
 * Single incidencia from the `/incidencias/parse` fallback endpoint.
 *
 * Unlike [IncidenciaV2Dto], this format provides localized titles and
 * descriptions rather than structured boolean flags. The mapping to the domain
 * model extracts what it can; fields not present here default to safe values.
 */
@Serializable
data class IncidenciaParseDto(
    @SerialName("id") val id: String? = null,
    @SerialName("langs") val langs: IncidenciaParseLangsDto? = null,
    @SerialName("linea_fgv") val lineaFgv: String? = null,
    @SerialName("linea_id") val lineaId: Int? = null
)

/**
 * Localized content for an incidencia (Spanish / English / Catalan).
 */
@Serializable
data class IncidenciaParseLangsDto(
    @SerialName("ES") val es: IncidenciaParseLangContentDto? = null,
    @SerialName("EN") val en: IncidenciaParseLangContentDto? = null,
    @SerialName("CA") val ca: IncidenciaParseLangContentDto? = null
)

/**
 * Localized title and description for a single language.
 */
@Serializable
data class IncidenciaParseLangContentDto(
    @SerialName("descripcion") val descripcion: String? = null,
    @SerialName("titulo") val titulo: String? = null
)
