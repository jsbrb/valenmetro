package com.gosplan.valenmetro.model

data class StopTime(
    val tripId: String,
    val arrivalSeconds: Int,
    val departureSeconds: Int,
    val stopId: Int,
    val stopSequence: Int
)
