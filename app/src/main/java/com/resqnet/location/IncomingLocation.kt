package com.resqnet.location

/**
 * A location as received from another device, after validation.
 *
 * Every field is optional on purpose: an invalid latitude, longitude, accuracy or timestamp is
 * dropped instead of being stored, so a malformed message can never place a marker at 0,0 or show a
 * fixed point as a current position.
 */
data class IncomingLocation(
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val fixTime: Long?,
    val markedStale: Boolean
) {
    /** False when the pair is not a real coordinate, so nothing may be drawn on a map. */
    val hasCoordinates: Boolean get() = GeoMath.isValid(latitude, longitude)
}

/** Validation applied to every location that arrives from the mesh. */
object IncomingLocationRules {

    /** A fix timestamp further in the future than this is treated as a clock error. */
    const val FUTURE_TOLERANCE_MS = 5 * 60 * 1000L

    /**
     * Sanitizes a received location.
     *
     * Latitude and longitude are kept only when both are finite and in range. Accuracy is kept only
     * when it is a positive number. A timestamp is kept only when it is positive and not more than
     * [FUTURE_TOLERANCE_MS] ahead of [now].
     */
    fun sanitize(
        latitude: Double?,
        longitude: Double?,
        accuracyMeters: Float?,
        fixTime: Long?,
        markedStale: Boolean,
        now: Long = System.currentTimeMillis()
    ): IncomingLocation {
        val valid = GeoMath.isValid(latitude, longitude)
        return IncomingLocation(
            latitude = if (valid) latitude else null,
            longitude = if (valid) longitude else null,
            accuracyMeters = accuracyMeters?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0f },
            fixTime = fixTime?.takeIf { it > 0L && it <= now + FUTURE_TOLERANCE_MS },
            markedStale = markedStale
        )
    }

    /**
     * True when [candidateFixTime] is newer than [currentFixTime], so a late, older update must not
     * replace the value already stored. A missing current value never blocks an update.
     */
    fun isNewerFix(candidateFixTime: Long?, currentFixTime: Long?): Boolean {
        if (candidateFixTime == null || candidateFixTime <= 0L) return false
        if (currentFixTime == null || currentFixTime <= 0L) return true
        return candidateFixTime > currentFixTime
    }
}
