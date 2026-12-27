package com.resqnet.location

/**
 * Pure rules for the emergency location packet and the SOS tracking loop.
 *
 * Everything here is free of Android types so it can be tested on a normal JVM. Nothing fabricates
 * a position: a missing or invalid value stays null and the caller shows "unavailable".
 */
object EmergencyLocationRules {

    /** Current version of the structured emergency location packet. */
    const val PACKET_VERSION = 1

    /** Highest packet version this build understands. */
    const val MAX_SUPPORTED_VERSION = 1

    /** A fix older than this is not accepted as a current emergency position. */
    const val MAX_FIX_AGE_MS = 5 * 60 * 1000L

    /** A fix timestamp further ahead than this is treated as a clock error. */
    const val FUTURE_TOLERANCE_MS = 5 * 60 * 1000L

    /** Movement that counts as "meaningful" while an SOS is active. */
    const val MOVE_THRESHOLD_METERS = 25.0

    /** Longest gap between updates while an SOS is active, even when standing still. */
    const val MAX_UPDATE_INTERVAL_MS = 120_000L

    /** Shortest gap between two updates, so tracking never floods the mesh. */
    const val MIN_UPDATE_INTERVAL_MS = 10_000L

    fun isSupportedVersion(version: Int): Boolean = version in 1..MAX_SUPPORTED_VERSION

    /** True when the pair is a real coordinate. */
    fun hasValidCoordinates(latitude: Double?, longitude: Double?): Boolean =
        GeoMath.isValid(latitude, longitude)

    /**
     * True when a fix is fresh enough and valid to send as an emergency position.
     * A stale fix is kept as "last known" but never sent as a new live position.
     */
    fun isAcceptableFix(
        latitude: Double?,
        longitude: Double?,
        fixTime: Long?,
        accuracyMeters: Float? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (!GeoMath.isValid(latitude, longitude)) return false
        if (fixTime == null || fixTime <= 0L) return false
        if (fixTime > now + FUTURE_TOLERANCE_MS) return false
        if (now - fixTime > MAX_FIX_AGE_MS) return false
        if (accuracyMeters != null && (accuracyMeters.isNaN() || accuracyMeters.isInfinite() || accuracyMeters <= 0f)) {
            return false
        }
        return true
    }

    /**
     * True when a candidate location may replace the stored one.
     *
     * The sequence number wins; on the same sequence the newer fix timestamp wins. A strictly older
     * sequence or timestamp is rejected so a late, longer-path update can never move a position
     * backwards or replace a newer fix with an older one.
     */
    fun isNewerLocation(
        candidateFixTime: Long?,
        candidateSequence: Long,
        currentFixTime: Long?,
        currentSequence: Long
    ): Boolean {
        if (candidateFixTime == null || candidateFixTime <= 0L) return false
        if (candidateSequence > currentSequence) return true
        if (candidateSequence < currentSequence) return false
        val current = currentFixTime ?: 0L
        return candidateFixTime > current
    }

    /**
     * True when the tracking loop should publish an updated position:
     *  - first accepted position after the alert (or the previous fix was lost),
     *  - movement of at least [moveThresholdMeters] since the last sent point,
     *  - or [maxIntervalMs] passed since the last update.
     * [minIntervalMs] throttles updates so a noisy GPS cannot flood the mesh.
     */
    fun shouldSendUpdate(
        lastLatitude: Double?,
        lastLongitude: Double?,
        lastSentAt: Long,
        latitude: Double,
        longitude: Double,
        now: Long,
        minIntervalMs: Long = MIN_UPDATE_INTERVAL_MS,
        maxIntervalMs: Long = MAX_UPDATE_INTERVAL_MS,
        moveThresholdMeters: Double = MOVE_THRESHOLD_METERS
    ): Boolean {
        if (!GeoMath.isValid(latitude, longitude)) return false
        if (lastLatitude == null || lastLongitude == null || lastSentAt <= 0L) return true
        if (now - lastSentAt < minIntervalMs) return false
        val moved = GeoMath.distanceMeters(lastLatitude, lastLongitude, latitude, longitude)
        if (moved != null && moved >= moveThresholdMeters) return true
        return now - lastSentAt >= maxIntervalMs
    }

    /** Battery percentage kept only when it is a real value between 0 and 100. */
    fun sanitizeBatteryPercent(value: Int?): Int? =
        value?.takeIf { it in 0..100 }

    fun sanitizeAltitude(value: Double?): Double? =
        value?.takeIf { it.isFinite() && it in -500.0..20_000.0 }

    fun sanitizeVerticalAccuracy(value: Float?): Float? =
        value?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0f }

    fun sanitizeSpeed(value: Float?): Float? =
        value?.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0f }

    fun sanitizeBearing(value: Float?): Float? {
        if (value == null || value.isNaN() || value.isInfinite()) return null
        return ((value % 360f) + 360f) % 360f
    }

    /** Clear label for the GPS signal state shown next to an emergency. */
    fun gpsSignalLabel(gpsAvailable: Boolean?, hasFix: Boolean, fixFresh: Boolean): String = when {
        !hasFix -> "No location fix yet"
        gpsAvailable == false -> "GPS signal lost — last known location"
        !fixFresh -> "Location fix is old — last known location"
        else -> "GPS fix available"
    }

    /** Short text for altitude, or an explicit unavailable value. */
    fun formatAltitude(meters: Double?): String =
        if (meters == null) "not reported" else String.format(java.util.Locale.US, "%.0f m", meters)

    fun formatSpeed(metersPerSecond: Float?): String =
        if (metersPerSecond == null) "not reported"
        else String.format(java.util.Locale.US, "%.1f m/s (%.0f km/h)", metersPerSecond, metersPerSecond * 3.6f)

    fun formatBearing(degrees: Float?): String {
        if (degrees == null) return "not reported"
        return String.format(java.util.Locale.US, "%.0f° %s", degrees, GeoMath.compassLabel(degrees.toDouble()))
    }

    fun formatBattery(percent: Int?): String =
        if (percent == null) "not reported" else "$percent%"
}
