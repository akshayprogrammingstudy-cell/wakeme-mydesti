package com.wakeme.app.domain.model

/** A fix must be recent and sufficiently precise for the chosen wake radius. */
object DestinationArrivalPolicy {
    private const val MAX_FIX_AGE_MILLIS = 60_000L
    private const val MAX_FUTURE_SKEW_MILLIS = -5_000L

    fun isRecent(ageMillis: Long): Boolean = ageMillis in MAX_FUTURE_SKEW_MILLIS..MAX_FIX_AGE_MILLIS

    fun shouldWake(distanceMeters: Double, radiusMeters: Int, accuracyMeters: Float?): Boolean =
        accuracyMeters != null && accuracyMeters.isFinite() && accuracyMeters > 0f &&
            accuracyMeters <= radiusMeters &&
            DistanceCalculator.isWithinRadius(distanceMeters, radiusMeters)
}
