package com.gosplan.valenmetro.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * DTO for the health-check endpoint `GET /prevision/{id}/estado`.
 *
 * This endpoint acts as a gate: predictions from `/parse` are only fetched when
 * [abierta] is true and [prediccionesCount] > 0. When the station is closed,
 * [parada] is null.
 *
 * @see <a href="engram:discovery/metroapi-previsions-dto">Phase 0 verified shape</a>
 */
@Serializable
data class EstadoParadaDto(
    @SerialName("abierta") val abierta: Boolean = false,
    @SerialName("estado") val estado: String = "",
    @SerialName("id_parada") val idParada: String? = null,
    @SerialName("parada") val parada: ParadaDto? = null,
    @SerialName("predicciones_count") val prediccionesCount: Int = 0
)

/**
 * Station metadata embedded inside [EstadoParadaDto] when the station is open.
 *
 * @property id     API station id as a string (e.g. "20").
 * @property lineas Line codes serving this station (e.g. ["3", "5", "9"]).
 * @property nombre Station display name.
 * @property zonas  Fare zones (e.g. ["A", "B"]).
 */
@Serializable
data class ParadaDto(
    @SerialName("id") val id: String? = null,
    @SerialName("lineas") val lineas: List<String> = emptyList(),
    @SerialName("nombre") val nombre: String = "",
    @SerialName("zonas") val zonas: List<String> = emptyList()
)
