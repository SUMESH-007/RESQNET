package com.resqnet.location

import com.resqnet.data.preferences.AppPreferences

/**
 * The decisions that turn live sharing on or off, kept free of Android types so they can be
 * tested on a normal JVM.
 */
object LiveShareRules {

    /** No more than one automatic update per minute. */
    const val INTERVAL_MS = 60_000L

    /** A fix must move this far before an update is sent again inside the interval. */
    const val MIN_MOVE_METERS = 25.0

    /** Sharing needs the user's explicit Settings switch; the location permission is checked separately. */
    fun canShare(preferences: AppPreferences): Boolean = preferences.shareLocation

    /**
     * True when an update should be sent: the first fix, a fix that moved at least
     * [minMoveMeters], or one that comes at least [intervalMs] after the last send.
     */
    fun shouldSend(
        latitude: Double,
        longitude: Double,
        lastLatitude: Double?,
        lastLongitude: Double?,
        lastSentAt: Long,
        now: Long,
        intervalMs: Long = INTERVAL_MS,
        minMoveMeters: Double = MIN_MOVE_METERS
    ): Boolean {
        if (lastLatitude == null || lastLongitude == null) return true
        val moved = GeoMath.distanceMeters(lastLatitude, lastLongitude, latitude, longitude)
            ?: return true
        if (moved >= minMoveMeters) return true
        return now - lastSentAt >= intervalMs
    }
}
