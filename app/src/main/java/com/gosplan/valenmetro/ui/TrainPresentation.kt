package com.gosplan.valenmetro.ui

import com.gosplan.valenmetro.model.Train
import java.text.Normalizer

/**
 * Pure presentation helpers for the train list, extracted from
 * `MainActivity` so they can be verified on the JVM without a device
 * (same pattern as `data/incidencias/IncidenciaDisplayText.kt`).
 */

/**
 * Static line → hex-color map for resolving badge colors on real-time
 * trains, which carry no route color from the API.
 * Mirrors GTFS routes.txt official FGV colors.
 */
val LINE_COLORS: Map<String, String> = mapOf(
    "1" to "E3AD43",
    "2" to "D2438C",
    "3" to "C31F3D",
    "4" to "054F8C",
    "5" to "008D62",
    "6" to "8466A9",
    "7" to "DA852C",
    "8" to "39B4C9",
    "9" to "A47852",
    "10" to "1B3967"
)

/**
 * Resolves the route color hex string for a train.
 *
 * GTFS data carries the color from routes.txt; real-time data does not,
 * so we fall back to the static [LINE_COLORS] map by line number.
 *
 * @return Hex color WITHOUT leading '#' (e.g. "E3AD43"), or an empty
 *         string when no color is known.
 */
fun resolveRouteColor(train: Train): String {
    return train.routeColor.ifEmpty { LINE_COLORS[train.line] ?: "" }
}

/**
 * Formats minutes for display:
 * - 0 min → [arrivingLabel] (train arriving now, e.g. ">>>")
 * - 1+ min → number
 *
 * @param arrivingLabel Already-resolved label for the "arriving now" case
 *                      (caller resolves the Android string resource).
 */
fun formatMinutes(minutes: Int, arrivingLabel: String): String {
    return if (minutes <= 0) {
        arrivingLabel
    } else {
        minutes.toString()
    }
}

/**
 * Normalizes a station/line/direction name for matching: lowercase,
 * trimmed, accents stripped ("Bétera" → "betera").
 *
 * Critical for the trip filter: GTFS headsigns and MetroAPI `destino`
 * values describe the same stations with different diacritics and casing
 * ("Bétera" vs "Betera", "Castelló" vs "Castello"), so the filtered board
 * must compare normalized forms or it would silently drop valid trains.
 */
fun normalizeStationName(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .trim()
        .lowercase()
