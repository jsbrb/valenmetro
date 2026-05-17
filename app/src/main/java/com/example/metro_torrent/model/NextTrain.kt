package com.example.metro_torrent.model

/**
 * UI model representing the next train to display on the LED panel.
 */
data class NextTrain(
    val line: String,
    val destination: String,
    val minutes: Int,
    val routeColor: String,
    val arrivalTimeFormatted: String
)
