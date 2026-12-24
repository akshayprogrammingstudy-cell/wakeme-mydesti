package com.wakeme.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainLogicTest {

    @Test
    fun haversineReturnsZeroForSameCoordinates() {
        val dist = DistanceCalculator.haversineMeters(12.9716, 77.5946, 12.9716, 77.5946)
        assertEquals(0.0, dist, 0.01)
    }

    @Test
    fun haversineApproximatesKnownDistance() {
        // ~1.11 km per 0.01 deg latitude near equator
        val dist = DistanceCalculator.haversineMeters(0.0, 0.0, 0.01, 0.0)
        assertTrue("Expected ~1112m, got $dist", dist in 1100.0..1125.0)
    }

    @Test
    fun parseCoordinatesHandlesValidAndInvalidInputs() {
        val valid = DistanceCalculator.parseCoordinates("37.7749, -122.4194")
        assertNotNull(valid)
        assertEquals(37.7749, valid!!.first, 0.0001)
        assertEquals(-122.4194, valid.second, 0.0001)

        assertNull(DistanceCalculator.parseCoordinates("95.0, 10.0"))
        assertNull(DistanceCalculator.parseCoordinates("10.0, 190.0"))
        assertNull(DistanceCalculator.parseCoordinates("not coordinates"))
    }

    @Test
    fun arrivalPolicyRespectsRecencyAndSkew() {
        assertTrue(DestinationArrivalPolicy.isRecent(0L))
        assertTrue(DestinationArrivalPolicy.isRecent(30_000L))
        assertTrue(DestinationArrivalPolicy.isRecent(-2_000L))
        assertFalse(DestinationArrivalPolicy.isRecent(61_000L))
        assertFalse(DestinationArrivalPolicy.isRecent(-10_000L))
    }

    @Test
    fun arrivalPolicyRequiresSufficientAccuracy() {
        assertTrue(DestinationArrivalPolicy.shouldWake(distanceMeters = 200.0, radiusMeters = 500, accuracyMeters = 50f))
        assertFalse(DestinationArrivalPolicy.shouldWake(distanceMeters = 200.0, radiusMeters = 500, accuracyMeters = 600f))
        assertFalse(DestinationArrivalPolicy.shouldWake(distanceMeters = 200.0, radiusMeters = 500, accuracyMeters = null))
        assertFalse(DestinationArrivalPolicy.shouldWake(distanceMeters = 200.0, radiusMeters = 500, accuracyMeters = 0f))
        assertFalse(DestinationArrivalPolicy.shouldWake(distanceMeters = 550.0, radiusMeters = 500, accuracyMeters = 10f))
    }

    @Test
    fun locationTypeSuggestionsMatchKeywords() {
        assertEquals(LocationType.METRO_STATION, suggestLocationType("Central Metro Station"))
        assertEquals(LocationType.TRAIN_STATION, suggestLocationType("Union Railway Terminal"))
        assertEquals(LocationType.BUS_STOP, suggestLocationType("Main Bus Stand"))
        assertNull(suggestLocationType("Coffee Shop"))
    }

    @Test
    fun pollingPolicyFavorsFastTransit() {
        val bus = LocationPollingPolicy.forTransportModes(listOf(TransportMode.BUS), highPrecision = false)
        assertEquals(3_000L, bus.intervalMillis)

        val walk = LocationPollingPolicy.forTransportModes(listOf(TransportMode.WALKING), highPrecision = false)
        assertEquals(5_000L, walk.intervalMillis)

        val otherLow = LocationPollingPolicy.forTransportModes(listOf(TransportMode.OTHER), highPrecision = false)
        assertEquals(10_000L, otherLow.intervalMillis)
    }

    @Test
    fun snoozeScheduleAddsMinutesWithMinimumOne() {
        assertEquals(600_000L, SnoozeSchedule.triggerAtMillis(0L, 10))
        assertEquals(60_000L, SnoozeSchedule.triggerAtMillis(0L, 0))
    }
}
