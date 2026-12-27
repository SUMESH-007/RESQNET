package com.resqnet.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The latest live position of each nearby device.
 *
 * Only positions that arrived through the encrypted mesh chat path reach this class, and only after
 * [IncomingLocationRules] validated them. Duplicates and older updates are dropped, so one device
 * always has exactly one marker. Entries disappear when a device stops sending for
 * [LiveLocationRules.DROP_AFTER_MS]; before that the marker is labelled as stale.
 */
@Singleton
class LiveLocationTracker @Inject constructor() {

    private val _fixes = MutableStateFlow<Map<String, LiveFix>>(emptyMap())

    /** Keyed by sender device id, so an update replaces that device's marker. */
    val fixes: StateFlow<Map<String, LiveFix>> = _fixes

    /**
     * Stores a validated fix. Returns true when the map changed.
     */
    fun accept(
        deviceId: String,
        deviceName: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        fixTime: Long,
        sentAt: Long,
        sequence: Long,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (!GeoMath.isValid(latitude, longitude)) return false
        val candidate = LiveFix(
            deviceId = deviceId,
            deviceName = deviceName,
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            fixTime = fixTime,
            sentAt = sentAt,
            sequence = sequence
        )
        var changed = false
        _fixes.update { current ->
            val kept = LiveLocationRules.prune(current, now)
            val accepted = if (LiveLocationRules.shouldAccept(candidate, kept[deviceId])) {
                changed = true
                kept + (deviceId to candidate)
            } else {
                kept
            }
            accepted
        }
        return changed
    }

    /** Removes one device, for example after it reports that sharing is off. */
    fun remove(deviceId: String) {
        _fixes.update { it - deviceId }
    }

    /** Drops every live marker. */
    fun clear() {
        _fixes.value = emptyMap()
    }
}
