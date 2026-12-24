package com.wakeme.app.domain.model

/**
 * Defines the dismissal interaction required to silence a ringing alarm.
 */
enum class ChallengeType(val displayName: String, val description: String) {
    NONE("Standard", "Tap or slide to dismiss"),
    MATH("Math Problem", "Solve a quick arithmetic question"),
    SHAKE("Shake Phone", "Shake your device 12 times")
}
