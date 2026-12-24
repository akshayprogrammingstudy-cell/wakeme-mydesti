package com.wakeme.app.domain.model

enum class TransportMode(val label: String) {
    WALKING("Walking"),
    CYCLING("Cycling"),
    CAR("Car"),
    BUS("Bus"),
    TRAIN("Train / metro"),
    OTHER("Other")
}

fun TransportMode.suggestedRadiusMeters(): Int = when (this) {
    TransportMode.WALKING -> 250
    TransportMode.CYCLING -> 400
    TransportMode.CAR -> 750
    TransportMode.BUS -> 1000
    TransportMode.TRAIN -> 1500
    TransportMode.OTHER -> 500
}
