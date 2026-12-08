package com.gosplan.valenmetro.network.dto

import com.gosplan.valenmetro.model.AiClassification
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.Train

/**
 * DTO-to-domain mapper extensions for MetroAPI data transfer objects.
 *
 * These functions convert the raw API DTOs into clean domain models defined in
 * `com.gosplan.valenmetro.model`. They are pure functions with no side effects,
 * making them trivially testable.
 *
 * ## Line format normalization
 *
 * MetroAPI has an inconsistency: incidencias use the "L" prefix ("L1") while
 * previsions use bare ints (3). The domain [Train.line] is stored as a bare
 * string ("3"); incidencia [Incidencia.affectedLines] preserves the API's "L"
 * prefix and is normalized at comparison time inside [classifyIncidencia].
 */

// ──────────────────────────────────────────────────────────────────────────
// Previsions → Train
// ──────────────────────────────────────────────────────────────────────────

/**
 * Converts a [PrevisionDto] (single real-time prediction) into a domain [Train].
 *
 * - [line][PrevisionDto.line] (bare int) → [Train.line] (string without "L").
 * - [seconds][PrevisionDto.seconds] → [Train.minutes] (integer division, floored).
 * - [seconds][PrevisionDto.seconds] → [Train.seconds] (raw value, for client-side countdown).
 * - [vehicle][PrevisionDto.vehicle] → [Train.trainId] (nullable).
 * - [routeColor][Train.routeColor] is empty — real-time data carries no color;
 *   the UI layer resolves it from GTFS routes.
 */
fun PrevisionDto.toTrain(): Train =
    Train(
        line = line.toString(),
        destination = destino,
        minutes = if (seconds > 0) seconds / 60 else 0,
        seconds = seconds,
        arrivalTime = hora,
        trainId = vehicle
    )

/**
 * Converts a list of [PrevisionDto] into domain [Train]s, preserving order.
 */
fun List<PrevisionDto>.toTrains(): List<Train> =
    map { it.toTrain() }

/**
 * Convenience: extracts predictions from a [PrevisionResponseDto] as domain [Train]s.
 */
fun PrevisionResponseDto.toTrains(): List<Train> =
    previsiones.toTrains()

// ──────────────────────────────────────────────────────────────────────────
// Incidencias V2 → Incidencia
// ──────────────────────────────────────────────────────────────────────────

/**
 * Converts an [IncidenciaV2Dto] into a domain [Incidencia].
 *
 * The incident text is sourced from the originating [start][IncidenciaV2Dto.start]
 * event, falling back to the latest update if the start text is empty. This
 * ensures the UI always has a description to show.
 *
 * [aiClassification] is mapped through: live verification (docs/TECHNICAL_CONTEXT.md)
 * showed it is populated for SOME `/v2/incidencias` weather alerts and null
 * elsewhere, so the mapper preserves whatever the API sends.
 */
fun IncidenciaV2Dto.toIncidencia(): Incidencia = Incidencia(
    active = active,
    stopped = stopped,
    delayed = delayed,
    affectedLines = affectedLines,
    incidentTypes = incidentTypes,
    text = start?.text?.ifBlank { null } ?: updates.lastOrNull()?.text ?: "",
    sources = sources,
    startTimestamp = start?.createdAt,
    aiClassification = aiClassification?.toAiClassification()
)

/**
 * Converts a list of [IncidenciaV2Dto] into domain [Incidencia]s, preserving order.
 */
fun List<IncidenciaV2Dto>.toIncidencias(): List<Incidencia> =
    map { it.toIncidencia() }

/**
 * Convenience: extracts all incidents from the v2 response as domain [Incidencia]s.
 */
fun IncidenciasV2ResponseDto.toIncidencias(): List<Incidencia> =
    data.byIncidents.toIncidencias()

/**
 * Converts [AiClassificationDto] into the domain [AiClassification].
 *
 * Populated for some `/v2/incidencias` weather alerts; null for the rest —
 * see the Phase 0 discovery notes revised in docs/TECHNICAL_CONTEXT.md.
 */
fun AiClassificationDto.toAiClassification(): AiClassification = AiClassification(
    isIncident = isIncident,
    severity = severity,
    severityText = severityText,
    keywords = keywords
)

// ──────────────────────────────────────────────────────────────────────────
// Incidencias Parse (fallback) → Incidencia
// ──────────────────────────────────────────────────────────────────────────

/**
 * Converts an [IncidenciaParseDto] (fallback endpoint format) into a domain
 * [Incidencia].
 *
 * The parse endpoint provides localized titles and descriptions rather than
 * the structured boolean flags of the v2 endpoint. The mapping extracts what
 * it can:
 * - [active][Incidencia.active] defaults to true (the endpoint only returns
 *   active incidents).
 * - [stopped][Incidencia.stopped] and [delayed][Incidencia.delayed] default to
 *   false — the parse format does not distinguish these states.
 * - [affectedLines][Incidencia.affectedLines] uses [lineaFgv][IncidenciaParseDto.lineaFgv]
 *   if present.
 * - [text][Incidencia.text] combines the Spanish title and description.
 */
fun IncidenciaParseDto.toIncidencia(): Incidencia {
    val esContent = langs?.es
    val combinedText = listOfNotNull(esContent?.titulo, esContent?.descripcion)
        .filter { it.isNotBlank() }
        .joinToString(": ")

    return Incidencia(
        active = true,
        stopped = false,
        delayed = false,
        affectedLines = listOfNotNull(lineaFgv),
        incidentTypes = emptyList(),
        text = combinedText,
        sources = emptyList(),
        startTimestamp = null
    )
}

/**
 * Converts a list of [IncidenciaParseDto] into domain [Incidencia]s, preserving order.
 */
fun List<IncidenciaParseDto>.toIncidenciasFromParse(): List<Incidencia> =
    map { it.toIncidencia() }

/**
 * Convenience: extracts all incidents from the parse response as domain [Incidencia]s.
 */
fun IncidenciasParseResponseDto.toIncidencias(): List<Incidencia> =
    incidenciasAlexbadi.toIncidenciasFromParse()
