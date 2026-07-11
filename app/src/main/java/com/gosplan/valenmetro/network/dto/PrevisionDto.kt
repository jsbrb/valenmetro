package com.gosplan.valenmetro.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response wrapper for the predictions endpoint `GET /prevision/{id}/parse`.
 *
 * @see <a href="engram:discovery/metroapi-previsions-dto">Phase 0 verified shape</a>
 */
@Serializable
data class PrevisionResponseDto(
    @SerialName("aforo_bloqueado") val aforoBloqueado: AforoBloqueadoDto = AforoBloqueadoDto(),
    @SerialName("previsiones") val previsiones: List<PrevisionDto> = emptyList()
)

/**
 * Crowd-control blocking window (capacity restriction). Both fields are null
 * when no restriction is active.
 */
@Serializable
data class AforoBloqueadoDto(
    @SerialName("desde") val desde: String? = null,
    @SerialName("hasta") val hasta: String? = null
)

/**
 * Single real-time train prediction from `GET /prevision/{id}/parse`.
 *
 * Key fields for domain mapping:
 * - [line] / [lineId]: bare int line code (e.g. 3). Both appear identical in
 *   observed data but are retained for forward compatibility.
 * - [destino]: headsign / destination station name.
 * - [seconds]: real-time countdown in seconds (primary signal for minutes).
 * - [hora]: scheduled arrival time as "HH:mm".
 * - [vehicle]: train unit number.
 *
 * Nullable fields ([latitude], [longitude], [meters]) were null in all observed
 * responses but may populate in the future — lenient parsing handles their
 * addition or omission gracefully.
 *
 * @see <a href="engram:discovery/metroapi-previsions-dto">Phase 0 verified shape</a>
 */
@Serializable
data class PrevisionDto(
    @SerialName("cabecera") val cabecera: Boolean = false,
    @SerialName("capacity") val capacity: Int? = null,
    @SerialName("destino") val destino: String = "",
    @SerialName("hora") val hora: String = "",
    @SerialName("latitude") val latitude: Double? = null,
    @SerialName("line") val line: Int = 0,
    @SerialName("line_id") val lineId: Int = 0,
    @SerialName("longitude") val longitude: Double? = null,
    @SerialName("meters") val meters: Double? = null,
    @SerialName("seconds") val seconds: Int = 0,
    @SerialName("trainTimestamp") val trainTimestamp: Long? = null,
    @SerialName("vehicle") val vehicle: Int? = null
)
