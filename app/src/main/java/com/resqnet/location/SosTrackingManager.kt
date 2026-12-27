package com.resqnet.location

import com.resqnet.core.TimeUtil
import com.resqnet.data.repository.SosRepository
import com.resqnet.mesh.MeshNetworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Visible state of the SOS location tracking loop. */
data class SosTrackingState(
    val tracking: Boolean = false,
    val alertId: String? = null,
    /** True when the last attempt had no usable fix. The last known coordinates are kept. */
    val gpsLost: Boolean = false,
    /** Wall-clock time of the last successfully published position update. */
    val lastSuccessfulUpdateAt: Long? = null,
    /** Time of the fix that was last published. */
    val lastFixTimestamp: Long? = null,
    val lastAccuracyMeters: Float? = null,
    val statusText: String = "SOS location tracking is off"
)

/**
 * Keeps the position of an active SOS up to date without user action.
 *
 * While an SOS raised on this device is open, the loop asks for a real fix at a bounded interval,
 * sends a signed update only when the position moved meaningfully or the heartbeat interval passed,
 * and keeps the last known coordinates when GPS is unavailable. It stops as soon as the alert is
 * cancelled, resolved or no longer stored, and it never invents a position.
 */
@Singleton
class SosTrackingManager @Inject constructor(
    private val sosRepository: SosRepository,
    private val mesh: MeshNetworkManager,
    private val locationProvider: LocationProvider,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(SosTrackingState())
    val state: StateFlow<SosTrackingState> = _state.asStateFlow()

    private var job: Job? = null
    private var lastSentAt: Long = 0L
    private var lastLatitude: Double? = null
    private var lastLongitude: Double? = null
    private var lastSignalLostSent: Boolean = false

    /** Starts (or keeps) tracking for [alertId]. Safe to call more than once. */
    fun start(alertId: String) {
        if (job?.isActive == true && _state.value.alertId == alertId) return
        job?.cancel()
        lastSentAt = 0L
        lastLatitude = null
        lastLongitude = null
        lastSignalLostSent = false
        _state.value = SosTrackingState(
            tracking = true,
            alertId = alertId,
            statusText = "SOS location tracking active"
        )
        job = scope.launch {
            while (isActive) {
                val keepGoing = runCatching { tick(alertId) }.getOrDefault(false)
                if (!keepGoing) break
                delay(TICK_INTERVAL_MS)
            }
            val ended = runCatching { sosRepository.getById(alertId) }.getOrNull()
            val status = when {
                ended == null -> "SOS tracking ended: alert is no longer stored"
                ended.status.isFinal -> "SOS tracking stopped: alert is ${ended.status.label.lowercase()}"
                else -> "SOS tracking ended"
            }
            _state.update { current ->
                if (current.alertId == alertId) {
                    current.copy(tracking = false, alertId = null, statusText = status)
                } else {
                    current
                }
            }
        }
    }

    /** Stops tracking immediately (SOS cancelled or resolved, or the user stopped it). */
    fun stop() {
        job?.cancel()
        job = null
        _state.update {
            it.copy(tracking = false, alertId = null, statusText = "SOS location tracking stopped")
        }
    }

    /**
     * Resumes tracking for the open SOS raised on this device, if there is one. Called when the
     * foreground service starts or the app process is recreated, so an interrupted process does
     * not silently stop location updates.
     */
    suspend fun resumeIfActive() {
        val active = runCatching {
            sosRepository.all().firstOrNull { it.isMine && it.status.isOpen }
        }.getOrNull()
        if (active != null) {
            start(active.id)
        } else {
            stop()
        }
    }

    /** One tracking step. Returns false when the alert is closed, gone or not ours. */
    internal suspend fun tick(alertId: String): Boolean {
        val alert = sosRepository.getById(alertId) ?: return false
        if (!alert.isMine || alert.status.isFinal) return false

        if (!locationProvider.hasPermission() || !locationProvider.isLocationServiceEnabled()) {
            val status = if (!locationProvider.hasPermission()) {
                "Location permission is not granted — last known location is kept"
            } else {
                "GPS is off — last known location is kept"
            }
            _state.update { it.copy(gpsLost = true, statusText = status) }
            if (!lastSignalLostSent) {
                lastSignalLostSent = true
                runCatching { mesh.publishSosLocationUpdate(alertId, null, null, null, null, gpsAvailable = false) }
            }
            return true
        }

        val fix = runCatching { locationProvider.currentLocation(LOCATION_TIMEOUT_MS) }.getOrNull()
        val now = System.currentTimeMillis()
        val usable = fix != null && EmergencyLocationRules.isAcceptableFix(
            latitude = fix.latitude,
            longitude = fix.longitude,
            fixTime = fix.timestamp,
            accuracyMeters = fix.accuracyMeters,
            now = now
        )
        if (usable && fix != null) {
            val wasLost = _state.value.gpsLost
            val send = wasLost || EmergencyLocationRules.shouldSendUpdate(
                lastLatitude = lastLatitude,
                lastLongitude = lastLongitude,
                lastSentAt = lastSentAt,
                latitude = fix.latitude,
                longitude = fix.longitude,
                now = now
            )
            if (!send) {
                _state.update { it.copy(gpsLost = false) }
                return true
            }
            val result = mesh.publishSosLocationUpdate(
                alertId = alertId,
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyMeters = fix.accuracyMeters,
                fixTime = fix.timestamp,
                altitudeMeters = fix.altitudeMeters,
                verticalAccuracyMeters = fix.verticalAccuracyMeters,
                speedMps = fix.speedMps,
                bearingDegrees = fix.bearingDegrees,
                gpsAvailable = true,
                stale = fix.isStale
            )
            if (result.isSuccess) {
                lastSentAt = now
                lastLatitude = fix.latitude
                lastLongitude = fix.longitude
                lastSignalLostSent = false
                _state.update {
                    it.copy(
                        gpsLost = false,
                        lastSuccessfulUpdateAt = now,
                        lastFixTimestamp = fix.timestamp,
                        lastAccuracyMeters = fix.accuracyMeters,
                        statusText = "Last location update ${TimeUtil.relative(now)}"
                    )
                }
            } else {
                _state.update {
                    it.copy(statusText = "Location update could not be queued; retrying")
                }
            }
            return true
        }

        _state.update {
            it.copy(
                gpsLost = true,
                statusText = "GPS signal lost — last known location is kept"
            )
        }
        if (!lastSignalLostSent) {
            lastSignalLostSent = true
            runCatching { mesh.publishSosLocationUpdate(alertId, null, null, null, null, gpsAvailable = false) }
        }
        return true
    }

    companion object {
        /** One fix attempt every 15 seconds while an SOS is active: fresh enough, battery-friendly. */
        const val TICK_INTERVAL_MS = 15_000L

        /** Upper bound for one fix request inside the tracking loop. */
        const val LOCATION_TIMEOUT_MS = 10_000L
    }
}
