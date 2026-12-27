package com.resqnet.ui.screens.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.database.entity.MapPackEntity
import com.resqnet.data.database.entity.SafetyStatusEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.ConnectivityWatcher
import com.resqnet.data.model.SafetyStatus
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.data.repository.SafetyRepository
import com.resqnet.data.repository.SosRepository
import com.resqnet.location.GeoMath
import com.resqnet.location.LiveFix
import com.resqnet.location.LiveLocationRules
import com.resqnet.location.LiveLocationSharer
import com.resqnet.location.LiveLocationTracker
import com.resqnet.location.LocationProvider
import com.resqnet.location.LocationSnapshot
import com.resqnet.map.offline.BundledMapInstaller
import com.resqnet.map.offline.MapAvailability
import com.resqnet.map.offline.MapPackRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class MapMarker(
    val id: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val isSos: Boolean,
    val isMine: Boolean,
    val detail: String,
    /** True when the reported fix is old and must not be read as a current position. */
    val stale: Boolean = false,
    /** Reported horizontal accuracy, never improved. Null when the sender did not report one. */
    val accuracyMeters: Float? = null,
    /** Time the fix was recorded, or null when the record carries no fix time. */
    val fixTime: Long? = null,
    /** Name shown as the owner on the location detail screen. */
    val ownerName: String = "",
    /** True for continuous live-location updates, false for one-time shared positions. */
    val live: Boolean = false,
    /** SOS alert id when this marker is an emergency; lets the details screen follow updates. */
    val sosId: String? = null
)

data class MapUiState(
    val markers: List<MapMarker> = emptyList(),
    val myLocation: LocationSnapshot? = null,
    val shareLocation: Boolean = true,
    val permissionGranted: Boolean = false,
    val locationEnabled: Boolean = false,
    val loading: Boolean = false,
    val message: String? = null,
    /** No internet: online tiles cannot be downloaded. */
    val offline: Boolean = true,
    /** At least one checked map pack is installed on this phone. */
    val hasMapData: Boolean = false,
    /** A pack has a real tile at the focused position at a supported zoom. */
    val areaCovered: Boolean = false,
    /** Null while the pack probe is still running. */
    val mapAvailability: MapAvailability? = null,
    val liveSharing: Boolean = false,
    val liveMessage: String? = null,
    val liveLastSentAt: Long? = null
)

private data class MapLiveInfo(
    val message: String?,
    val sharing: Boolean,
    val lastSentAt: Long?
)

@HiltViewModel
class MapViewModel @Inject constructor(
    sosRepository: SosRepository,
    safetyRepository: SafetyRepository,
    private val locationProvider: LocationProvider,
    private val prefs: UserPreferences,
    private val liveSharer: LiveLocationSharer,
    private val liveLocations: LiveLocationTracker,
    private val mapPacks: MapPackRepository,
    val bundledMaps: BundledMapInstaller,
    connectivityWatcher: ConnectivityWatcher
) : ViewModel() {

    private val location = MutableStateFlow<LocationSnapshot?>(null)
    private val loading = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val availability = MutableStateFlow<MapAvailability?>(null)
    private var refreshJob: Job? = null
    private var availabilityJob: Job? = null

    val state: StateFlow<MapUiState> = combine(
        combine(sosRepository.observeAll(), safetyRepository.observeAll()) { a, s -> a to s },
        combine(
            location,
            liveSharer.message,
            liveSharer.sharing,
            liveSharer.lastSentTime
        ) { fix, live, sharing, lastSent ->
            fix to MapLiveInfo(live, sharing, lastSent)
        },
        combine(loading, message) { l, m -> l to m },
        prefs.state,
        combine(
            connectivityWatcher.state,
            mapPacks.observeAll(),
            liveLocations.fixes,
            availability
        ) { c, p, l, a -> Quad(c, p, l, a) }
    ) { alertsAndSafety, locationAndLive, runtime, preferences, connectivityAndPacks ->
        val (alerts, safety) = alertsAndSafety
        val (myLocation, liveInfo) = locationAndLive
        val (isLoading, msg) = runtime
        val (connectivity, packs, liveFixes, mapAvailability) = connectivityAndPacks
        val now = System.currentTimeMillis()
        val alertMarkers = alerts.mapNotNull { alert -> alert.toMarker() }
        val safetyMarkers = safety.mapNotNull { status -> status.toMarker() }
        val liveMarkers = liveFixes.values
            .filter { !it.isExpired(now) && GeoMath.isValid(it.latitude, it.longitude) }
            .map { fix -> fix.toMarker(now) }

        MapUiState(
            markers = (alertMarkers + safetyMarkers + liveMarkers)
                .distinctBy { it.id + it.latitude + it.longitude },
            myLocation = myLocation,
            shareLocation = preferences.shareLocation,
            permissionGranted = locationProvider.hasPermission(),
            locationEnabled = locationProvider.isLocationServiceEnabled(),
            loading = isLoading,
            message = msg,
            offline = connectivity.isOffline,
            hasMapData = mapAvailability?.installed == true || packs.any { it.isComplete },
            areaCovered = mapAvailability?.covered == true,
            mapAvailability = mapAvailability,
            liveSharing = liveInfo.sharing,
            liveMessage = liveInfo.message,
            liveLastSentAt = liveInfo.lastSentAt
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MapUiState())

    init {
        refresh()
        // A new or removed map pack must immediately change the map availability, without waiting
        // for a fresh GPS fix.
        viewModelScope.launch {
            mapPacks.observeAll().collect {
                withContext(Dispatchers.IO) { mapPacks.ensureReadablePacks() }
                recomputeAvailability()
            }
        }
    }

    fun refresh() {
        if (loading.value) return
        loading.value = true
        if (!locationProvider.hasPermission()) {
            location.value = null
            message.value = "Location permission is not granted, so your own position is not shown."
            loading.value = false
            recomputeAvailability()
            return
        }
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            try {
                // Cached fixes and provider calls are binder work: keep them off the main thread.
                val known = withContext(Dispatchers.IO) {
                    runCatching { locationProvider.lastKnownLocation() }.getOrNull()
                }
                if (known != null) {
                    location.value = known
                    recomputeAvailability()
                }
                // Bounded and exception-free: a phone that never answers must not leave the screen
                // saying "Locating…" forever.
                val fresh = runCatching { locationProvider.currentLocation() }.getOrNull()
                if (fresh != null) {
                    location.value = fresh
                    message.value = if (fresh.isStale) {
                        "Showing last known fix from ${com.resqnet.core.TimeUtil.relative(fresh.timestamp)}."
                    } else {
                        null
                    }
                    recomputeAvailability()
                } else if (location.value == null) {
                    message.value = locationProvider.unavailableReason()
                }
            } finally {
                loading.value = false
            }
        }
    }

    /** Stops an in-flight fix request when the map screen is no longer active. */
    fun cancelLocationRequests() {
        refreshJob?.cancel()
        refreshJob = null
        loading.value = false
    }

    private fun recomputeAvailability() {
        availabilityJob?.cancel()
        availabilityJob = viewModelScope.launch {
            val fix = location.value
            val focus = if (fix != null) {
                fix.latitude to fix.longitude
            } else {
                state.value.markers.firstOrNull()?.let { it.latitude to it.longitude }
            }
            val zoom = if (fix != null) MAP_FIX_ZOOM.toInt() else MAP_REPORT_ZOOM.toInt()
            val result = mapPacks.availability(focus?.first, focus?.second, zoom)
            availability.value = result
        }
    }

    fun startLiveSharing() = liveSharer.start()

    fun stopLiveSharing() = liveSharer.stop()

    fun clearLiveMessage() = liveSharer.clearMessage()

    fun retryBundledMap() {
        viewModelScope.launch { bundledMaps.installIfNeeded(force = true) }
    }

    fun dismissBundledMessage() = bundledMaps.dismissMessage()

    private fun SosAlertEntity.toMarker(): MapMarker? {
        val lat = latitude ?: return null
        val lon = longitude ?: return null
        if (!GeoMath.isValid(lat, lon)) return null
        return MapMarker(
            id = "sos-$id",
            label = "${category.label} · ${if (isMine) "You" else senderName}",
            latitude = lat,
            longitude = lon,
            isSos = true,
            isMine = isMine,
            detail = "SOS · ${status.label} · ${com.resqnet.core.TimeUtil.relative(createdAt)}",
            stale = locationIsStale,
            accuracyMeters = locationAccuracyMeters,
            fixTime = locationTimestamp,
            ownerName = if (isMine) "You" else senderName,
            sosId = id
        )
    }

    /** One marker per device. A new live fix replaces the older one because the id is stable. */
    private fun LiveFix.toMarker(now: Long): MapMarker {
        val stale = isStale(now)
        return MapMarker(
            id = "live-$deviceId",
            label = "$deviceName · live" + if (stale) " · stale" else "",
            latitude = latitude,
            longitude = longitude,
            isSos = false,
            isMine = false,
            detail = LiveLocationRules.describe(this, now),
            stale = stale,
            accuracyMeters = accuracyMeters,
            fixTime = fixTime,
            ownerName = deviceName,
            live = true
        )
    }

    private fun SafetyStatusEntity.toMarker(): MapMarker? {
        val lat = latitude ?: return null
        val lon = longitude ?: return null
        if (!GeoMath.isValid(lat, lon)) return null
        return MapMarker(
            id = "safety-$deviceId",
            label = "$displayName · ${status.label}",
            latitude = lat,
            longitude = lon,
            isSos = status == SafetyStatus.TRAPPED || status == SafetyStatus.MISSING,
            isMine = isMine,
            detail = "Safety status · ${com.resqnet.core.TimeUtil.relative(updatedAt)}",
            fixTime = updatedAt,
            ownerName = if (isMine) "You" else displayName
        )
    }

    companion object {
        const val MAP_FIX_ZOOM = 15.0
        const val MAP_REPORT_ZOOM = 13.0
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/** Kept for screens that only need the list of installed packs. */
fun List<MapPackEntity>.completePacks(): List<MapPackEntity> = filter { it.isComplete }
