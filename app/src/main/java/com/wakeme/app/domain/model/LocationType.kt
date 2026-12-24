package com.wakeme.app.domain.model

enum class LocationType(val label: String) {
    TRAIN_STATION("Train station"),
    BUS_STOP("Bus stop"),
    METRO_STATION("Metro station"),
    AIRPORT("Airport"),
    SCHOOL("School / college"),
    WORKPLACE("Workplace"),
    HOSPITAL("Hospital / clinic"),
    HOME("Home"),
    SHOPPING("Shopping / mall"),
    LANDMARK("Landmark"),
    CUSTOM("Other")
}

fun suggestLocationType(query: String): LocationType? {
    val text = query.trim().lowercase()
    if (text.isBlank()) return null
    fun containsWord(vararg words: String): Boolean = words.any { word ->
        Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(text)
    }
    return when {
        containsWord("metro", "subway", "underground") -> LocationType.METRO_STATION
        containsWord("train", "railway", "rail", "platform") -> LocationType.TRAIN_STATION
        containsWord("bus", "coach") -> LocationType.BUS_STOP
        containsWord("airport", "terminal", "flight") -> LocationType.AIRPORT
        containsWord("school", "college", "university", "campus") -> LocationType.SCHOOL
        containsWord("office", "workplace", "work") -> LocationType.WORKPLACE
        containsWord("hospital", "clinic") -> LocationType.HOSPITAL
        containsWord("home", "house", "apartment") -> LocationType.HOME
        containsWord("mall", "market", "shopping") -> LocationType.SHOPPING
        containsWord("museum", "park", "temple", "landmark") -> LocationType.LANDMARK
        else -> null
    }
}
