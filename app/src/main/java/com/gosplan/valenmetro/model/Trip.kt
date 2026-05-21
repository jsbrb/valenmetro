package com.gosplan.valenmetro.model

data class Trip(
    val id: String,
    val routeId: String,
    val serviceId: String,
    val headsign: String
)
