package com.resqnet.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class LocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val timestamp: Long,
    val provider: String,
    val isStale: Boolean,
    /** Movement direction from the platform, or null when the fix has no reliable heading. */
    val headingDegrees: Float? = null,
    /** Altitude above the WGS84 ellipsoid when the platform reported one, else null. */
    val altitudeMeters: Double? = null,
    /** Vertical accuracy in metres when the platform reported one, else null. */
    val verticalAccuracyMeters: Float? = null,
    /** Ground speed in metres per second when the platform reported one, else null. */
    val speedMps: Float? = null
) {
    val ageMs: Long get() = System.currentTimeMillis() - timestamp

    /** Bearing (direction of travel) in degrees, when the platform reported one. */
    val bearingDegrees: Float? get() = headingDegrees
}

/**
 * Wraps [LocationManager] directly (no Google Play Services dependency, which keeps the app usable
 * on de-Googled and low-end devices). Locations are never invented: when no fix is available the
 * caller receives null and the UI shows "location unavailable".
 *
 * No function here throws. A missing permission, a disabled provider, a provider that never answers
 * or an exception from the platform all produce null, because a location is optional information and
 * must never take a screen — or the app — down with it.
 */
@Singleton
class LocationProvider @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Approximate or precise location is allowed. */
    fun hasPermission(): Boolean = runCatching {
        isGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)
    }.getOrDefault(false)

    /** Precise location is allowed; required for the GPS provider. */
    fun hasFinePermission(): Boolean =
        runCatching { isGranted(Manifest.permission.ACCESS_FINE_LOCATION) }.getOrDefault(false)

    fun isLocationServiceEnabled(): Boolean = runCatching {
        val manager = locationManager ?: return false
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ||
            fusedProviderAvailable()
    }.getOrDefault(false)

    /** True when the GPS provider is switched on; used for the SOS GPS status text. */
    fun isGpsEnabled(): Boolean = runCatching {
        locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
    }.getOrDefault(false)

    /**
     * Android 12+ exposes a platform fused provider on many devices. It is used when present,
     * without any Google Play Services dependency; otherwise GPS and network providers are used.
     */
    fun fusedProviderAvailable(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val manager = locationManager ?: return false
        manager.allProviders.contains(FUSED_PROVIDER_NAME)
    }.getOrDefault(false)

    /**
     * The newest fix the platform still has cached, or null. Every provider is read in isolation, so
     * one denied provider does not hide the result of the other.
     */
    // The permission is checked before any provider is read, the GPS cache is only read with the
    // precise permission, and each call is guarded: lint cannot see that from the call site.
    @SuppressLint("MissingPermission")
    fun lastKnownLocation(): LocationSnapshot? {
        if (!hasPermission()) return null
        val manager = locationManager ?: return null
        val fine = hasFinePermission()
        val cached = LocationRequestRules.providerCandidates(fine).mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }
        return cached.maxByOrNull { it.time }?.toSnapshot()
    }

    /**
     * One fix, bounded by [timeoutMs], or the newest cached fix when the request ends without an
     * answer. Returns null when neither exists. Never throws and never blocks the caller forever.
     */
    suspend fun currentLocation(
        timeoutMs: Long = LocationRequestRules.DEFAULT_TIMEOUT_MS
    ): LocationSnapshot? = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext null
        val manager = locationManager ?: return@withContext null
        val providers = runCatching {
            LocationRequestRules.providerSequence(
                gpsEnabled = manager.isProviderEnabled(LocationManager.GPS_PROVIDER),
                networkEnabled = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER),
                fineGranted = hasFinePermission(),
                fusedAvailable = fusedProviderAvailable()
            )
        }.getOrDefault(emptyList())
        if (providers.isEmpty()) return@withContext lastKnownLocation()

        // One total time budget covers every provider, so a GPS timeout cannot double the wait.
        val deadline = SystemClock.elapsedRealtime() + LocationRequestRules.clampTimeout(timeoutMs)
        var fresh: Location? = null
        for ((index, provider) in providers.withIndex()) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            // The fused provider only gets a share of the budget while other providers remain, so
            // the Android LocationManager GPS fallback always gets a real attempt.
            val slice = LocationRequestRules.providerBudgetMs(
                remainingMs = remaining,
                providersLeft = providers.size - index,
                isFused = provider == LocationProviderKind.FUSED
            )
            fresh = runCatching {
                withTimeoutOrNull(slice) { requestOnce(manager, provider.androidName) }
            }.getOrNull()
            if (fresh != null) break
        }
        fresh?.toSnapshot() ?: lastKnownLocation()
    }

    /** Why no position can be shown, for the screens that have to explain it. */
    fun unavailableReason(): String = LocationRequestRules.unavailableReason(
        permissionGranted = hasPermission(),
        fineGranted = hasFinePermission(),
        locationServiceEnabled = isLocationServiceEnabled()
    )

    @SuppressLint("MissingPermission")
    private suspend fun requestOnce(manager: LocationManager, provider: String): Location? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { runCatching { signal.cancel() } }
                try {
                    manager.getCurrentLocation(provider, signal, Executor { it.run() }) { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                } catch (error: Exception) {
                    // A provider that refuses the request must not escape as a crash.
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        } else {
            suspendCancellableCoroutine { continuation ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(location)
                    }

                    @Deprecated("Required by the platform interface")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit

                    override fun onProviderEnabled(provider: String) = Unit

                    override fun onProviderDisabled(provider: String) = Unit
                }
                try {
                    manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resume(null)
                }
                continuation.invokeOnCancellation { runCatching { manager.removeUpdates(listener) } }
            }
        }
    } catch (error: Exception) {
        null
    }

    private fun Location.toSnapshot(): LocationSnapshot = LocationSnapshot(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy() && accuracy > 0f && accuracy.isFinite()) accuracy else null,
        timestamp = time,
        provider = provider ?: "unknown",
        isStale = System.currentTimeMillis() - time > STALE_AFTER_MS,
        headingDegrees = if (hasBearing() && bearing.isFinite()) bearing else null,
        altitudeMeters = if (hasAltitude() && altitude.isFinite()) altitude else null,
        verticalAccuracyMeters = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            hasVerticalAccuracy() && verticalAccuracyMeters > 0f && verticalAccuracyMeters.isFinite()
        ) {
            verticalAccuracyMeters
        } else {
            null
        },
        speedMps = if (hasSpeed() && speed >= 0f && speed.isFinite()) speed else null
    )

    companion object {
        /** A fix older than this is presented as "last known" with a warning, never as current. */
        const val STALE_AFTER_MS = 5 * 60 * 1000L

        /** Platform fused provider name on Android 12+. */
        const val FUSED_PROVIDER_NAME = "fused"
    }
}
