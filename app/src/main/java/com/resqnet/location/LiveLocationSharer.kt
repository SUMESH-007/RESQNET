package com.resqnet.location

import com.resqnet.data.preferences.UserPreferences
import com.resqnet.mesh.MeshNetworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * User-controlled live location sharing over the existing mesh transport.
 *
 * While sharing is on, the phone sends its own verified fix as a normal encrypted chat payload to
 * all nearby RESQNET devices. It sends at most once every [INTERVAL_MS], and only when the position
 * changed by at least [MIN_MOVE_METERS]. Sharing stops immediately when the user turns off the
 * location sharing switch in Settings. No update is sent without a real fix.
 */
@Singleton
class LiveLocationSharer @Inject constructor(
    private val locationProvider: LocationProvider,
    private val mesh: MeshNetworkManager,
    private val prefs: UserPreferences,
    private val scope: CoroutineScope
) {
    private val _sharing = MutableStateFlow(false)
    val sharing: StateFlow<Boolean> = _sharing

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** Time of the last accepted live update, or null while nothing has been sent or sharing is off. */
    private val _lastSentTime = MutableStateFlow<Long?>(null)
    val lastSentTime: StateFlow<Long?> = _lastSentTime

    private var job: Job? = null
    private var lastLatitude: Double? = null
    private var lastLongitude: Double? = null
    private var lastSentAt: Long = 0L

    /** Counter carried in the payload, so receivers can drop a late or duplicate update. */
    private var sequence: Long = 0L

    fun start() {
        if (job?.isActive == true) return
        _sharing.value = true
        _lastSentTime.value = null
        _message.value = "Live location sharing is on. Updates are sent to nearby devices only."
        job = scope.launch {
            while (isActive) {
                tick()
                delay(INTERVAL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _sharing.value = false
        _lastSentTime.value = null
        _message.value = "Live location sharing is off."
    }

    fun clearMessage() {
        _message.value = null
    }

    /** One update attempt. Public so a resumed session can send immediately. */
    suspend fun tick(now: Long = System.currentTimeMillis()) {
        val preferences = prefs.current()
        if (!LiveShareRules.canShare(preferences)) {
            stop()
            _message.value =
                "Live location sharing stopped because location sharing is disabled in Settings."
            return
        }
        if (!locationProvider.hasPermission()) {
            stop()
            _message.value = "Live location sharing stopped: the location permission is not granted."
            return
        }
        val fix = locationProvider.currentLocation(15_000) ?: return
        if (fix.isStale) return
        val lastLat = lastLatitude
        val lastLon = lastLongitude
        if (!LiveShareRules.shouldSend(
                latitude = fix.latitude,
                longitude = fix.longitude,
                lastLatitude = lastLat,
                lastLongitude = lastLon,
                lastSentAt = lastSentAt,
                now = now
            )
        ) {
            return
        }
        sequence += 1L
        val result = mesh.sendChat(
            recipientId = null,
            text = LIVE_TEXT,
            location = fix,
            liveLocation = true,
            locationSequence = sequence
        )
        if (result.isSuccess) {
            lastLatitude = fix.latitude
            lastLongitude = fix.longitude
            lastSentAt = now
            _lastSentTime.value = now
            _message.value = "Live location sent to nearby devices."
        } else {
            _message.value =
                "Live location could not be sent. Check that the mesh and a nearby device are on."
        }
    }

    /** True when the new fix is far enough from the last sent point for an update. */
    fun movedEnough(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Boolean {
        val moved = GeoMath.distanceMeters(fromLat, fromLon, toLat, toLon) ?: return true
        return moved >= MIN_MOVE_METERS
    }

    companion object {
        /** Text of the automatic update. Receivers use the payload flag, not this text. */
        const val LIVE_TEXT = "Live location"

        /** No more than one automatic update per minute. */
        const val INTERVAL_MS = LiveShareRules.INTERVAL_MS

        /** A fix must move this far before an update is sent again. */
        const val MIN_MOVE_METERS = LiveShareRules.MIN_MOVE_METERS
    }
}
