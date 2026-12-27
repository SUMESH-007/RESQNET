package com.resqnet.ui.screens.location

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.ConnectivityWatcher
import com.resqnet.data.repository.SosRepository
import com.resqnet.location.DistanceReport
import com.resqnet.location.EmergencyLocationRules
import com.resqnet.location.GeoMath
import com.resqnet.location.LocationProvider
import com.resqnet.location.LocationSnapshot
import com.resqnet.location.LocationSource
import com.resqnet.location.LocationTarget
import com.resqnet.map.offline.MapAvailability
import com.resqnet.map.offline.MapPackRepository
import com.resqnet.map.offline.OfflineAddress
import com.resqnet.map.offline.OfflineAddressResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class LocationDetailState(
    /** Null when the link that opened the screen carried no usable coordinates. */
    val target: LocationTarget? = null,
    /** Stored SOS alert when this screen was opened for an emergency; updates live. */
    val alert: SosAlertEntity? = null,
    /** Offline address lookup result; null while it is still running. */
    val address: OfflineAddress? = null,
    val myLocation: LocationSnapshot? = null,
    val permissionGranted: Boolean = false,
    val locationEnabled: Boolean = false,
    val locating: Boolean = false,
    val message: String? = null,
    /** False when the phone has no internet, so map packs may be missing. */
    val online: Boolean = false,
    /** True when an installed, complete offline pack has a real tile at the target. */
    val areaCovered: Boolean = false,
    /** Null while the pack probe is still running. */
    val mapAvailability: MapAvailability? = null
) {
    /** Straight-line distance to the shared position, or null when either position is missing. */
    val distanceMeters: Double?
        get() = target?.let {
            GeoMath.distanceMeters(
                myLocation?.latitude, myLocation?.longitude,
                it.latitude, it.longitude
            )
        }

    val bearingDegrees: Double?
        get() = target?.let {
            GeoMath.bearingDegrees(
                myLocation?.latitude, myLocation?.longitude,
                it.latitude, it.longitude
            )
        }

    /**
     * The measured distance together with the reported accuracies of both fixes. Null when the
     * distance itself cannot be calculated.
     */
    val distanceReport: DistanceReport?
        get() = GeoMath.distanceReport(
            meters = distanceMeters,
            firstAccuracyMeters = myLocation?.accuracyMeters,
            secondAccuracyMeters = target?.accuracyMeters
        )

    /** Warning text when the reported accuracies add up to more than the measured distance. */
    val uncertaintyNotice: String? get() = GeoMath.uncertaintyNotice(distanceReport)

    /** Too close, or too uncertain, to see a useful direction; the screen hides the bearing. */
    val directionIsMeaningful: Boolean get() = distanceReport?.bearingReliable == true

    /** True when the emergency location is a fresh fix and the sender's GPS is not reported lost. */
    val isLive: Boolean
        get() {
            val t = target ?: return false
            val now = System.currentTimeMillis()
            val fresh = t.freshness(now) == com.resqnet.location.LocationFreshness.FRESH
            return fresh && alert?.gpsAvailable != false
        }

    /** GPS signal state of the emergency sender, taken from the alert row when available. */
    val gpsSignalStatus: String
        get() {
            val t = target ?: return "No location"
            val now = System.currentTimeMillis()
            val hasFix = t.isPlaceable
            val fresh = GeoMath.freshness(t.fixTime, t.markedStale, now) ==
                com.resqnet.location.LocationFreshness.FRESH
            return EmergencyLocationRules.gpsSignalLabel(
                gpsAvailable = alert?.gpsAvailable,
                hasFix = hasFix,
                fixFresh = fresh && !t.markedStale
            )
        }
}

/**
 * Backs the full-screen emergency location screen.
 *
 * When the screen was opened for an SOS alert, the stored alert row is observed, so newer position
 * updates replace the older ones live. Coordinates from chat or the route are never changed or
 * guessed. The receiver's own position is read only when the location permission exists.
 */
@HiltViewModel
class LocationDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val locationProvider: LocationProvider,
    connectivityWatcher: ConnectivityWatcher,
    private val mapPacks: MapPackRepository,
    private val sosRepository: SosRepository,
    private val addressResolver: OfflineAddressResolver
) : ViewModel() {

    private val routeTarget: LocationTarget? = LocationTarget.fromArgs(
        latitude = savedStateHandle.get<String>(LocationTarget.ARG_LATITUDE),
        longitude = savedStateHandle.get<String>(LocationTarget.ARG_LONGITUDE),
        accuracy = savedStateHandle.get<String>(LocationTarget.ARG_ACCURACY),
        fixTime = savedStateHandle.get<String>(LocationTarget.ARG_FIX_TIME),
        owner = savedStateHandle.get<String>(LocationTarget.ARG_OWNER),
        source = savedStateHandle.get<String>(LocationTarget.ARG_SOURCE),
        stale = savedStateHandle.get<String>(LocationTarget.ARG_STALE),
        emergency = savedStateHandle.get<String>(LocationTarget.ARG_EMERGENCY_ID)
    )

    private val alertId: String? = routeTarget?.emergencyId
    private val alertFlow: Flow<SosAlertEntity?> =
        if (alertId != null) sosRepository.observeById(alertId) else flowOf(null)

    private val alert = MutableStateFlow<SosAlertEntity?>(null)
    private val address = MutableStateFlow<OfflineAddress?>(null)
    private val myLocation = MutableStateFlow<LocationSnapshot?>(null)
    private val locating = MutableStateFlow(false)
    private val availability = MutableStateFlow<MapAvailability?>(null)
    private var locateJob: Job? = null
    private var addressJob: Job? = null
    private val message = MutableStateFlow(
        if (routeTarget == null) {
            "This location link is incomplete, so no position can be shown. Open the message or " +
                "alert again from Chat or SOS history."
        } else {
            null
        }
    )

    private val currentTarget: LocationTarget?
        get() = alert.value?.toLocationTarget() ?: routeTarget?.takeIf { it.isPlaceable }

    val state: StateFlow<LocationDetailState> = combine(
        combine(myLocation, alert, address) { location, alertRow, addressValue ->
            Triple(location, alertRow, addressValue)
        },
        combine(locating, message) { loading, text -> loading to text },
        connectivityWatcher.state,
        availability
    ) { locationAlertAddress, runtime, connectivity, mapAvailability ->
        val (location, alertRow, addressValue) = locationAlertAddress
        val (loading, text) = runtime
        LocationDetailState(
            target = alertRow?.toLocationTarget() ?: routeTarget,
            alert = alertRow,
            address = addressValue,
            myLocation = location,
            permissionGranted = locationProvider.hasPermission(),
            locationEnabled = locationProvider.isLocationServiceEnabled(),
            locating = loading,
            message = text,
            online = !connectivity.isOffline,
            areaCovered = mapAvailability?.covered == true,
            mapAvailability = mapAvailability
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        LocationDetailState(target = routeTarget)
    )

    init {
        if (routeTarget != null) {
            viewModelScope.launch {
                alertFlow.collect { latest ->
                    alert.value = latest
                    refreshMapAvailability()
                    refreshAddress()
                }
            }
            viewModelScope.launch {
                val known = withContext(Dispatchers.IO) {
                    runCatching { locationProvider.lastKnownLocation() }.getOrNull()
                }
                if (known != null) myLocation.value = known
                refreshMyPosition()
            }
            viewModelScope.launch {
                mapPacks.observeAll().collect {
                    withContext(Dispatchers.IO) { mapPacks.ensureReadablePacks() }
                    refreshMapAvailability()
                }
            }
        }
    }

    private fun refreshAddress() {
        val point = currentTarget ?: run {
            address.value = OfflineAddress.Unavailable(
                "Address unavailable: this location carries no usable coordinates."
            )
            return
        }
        addressJob?.cancel()
        addressJob = viewModelScope.launch {
            address.value = addressResolver.resolve(point.latitude, point.longitude)
        }
    }

    private fun refreshMapAvailability() {
        val point = currentTarget ?: return
        viewModelScope.launch {
            availability.value = mapPacks.availability(point.latitude, point.longitude, PREFERRED_ZOOM)
        }
    }

    /** Reads the receiver's own position again so the distance is as new as the phone can make it. */
    fun refreshMyPosition() {
        if (!locationProvider.hasPermission()) {
            message.value = "Your own position is not available because the location permission " +
                "is not granted. The shared coordinates are still shown."
            return
        }
        if (!locationProvider.isLocationServiceEnabled()) {
            viewModelScope.launch {
                myLocation.value = withContext(Dispatchers.IO) {
                    runCatching { locationProvider.lastKnownLocation() }.getOrNull()
                }
                message.value = "Location services are off, so the distance to you cannot be calculated."
            }
            return
        }
        if (locating.value) return
        locating.value = true
        locateJob = viewModelScope.launch {
            try {
                val fresh = runCatching { locationProvider.currentLocation(10_000) }.getOrNull()
                if (fresh != null) {
                    myLocation.value = fresh
                    message.value = if (fresh.isStale) {
                        "Your last fix is from ${com.resqnet.core.TimeUtil.relative(fresh.timestamp)}. " +
                            "The distance uses that position."
                    } else {
                        null
                    }
                } else if (myLocation.value == null) {
                    message.value = "No GPS fix yet, so the distance to you cannot be calculated."
                }
            } finally {
                locating.value = false
            }
        }
    }

    /** Cancels an in-flight own-position request when the screen is no longer active. */
    fun cancelRequests() {
        locateJob?.cancel()
        locateJob = null
        locating.value = false
    }

    fun dismissMessage() {
        message.value = null
    }

    private fun SosAlertEntity.toLocationTarget(): LocationTarget? {
        val lat = latitude ?: return null
        val lon = longitude ?: return null
        if (!GeoMath.isValid(lat, lon)) return null
        return LocationTarget(
            latitude = lat,
            longitude = lon,
            accuracyMeters = locationAccuracyMeters,
            fixTime = locationTimestamp,
            ownerName = if (isMine) "You" else senderName,
            source = LocationSource.SOS,
            markedStale = locationIsStale,
            emergencyId = id
        )
    }

    private companion object {
        const val PREFERRED_ZOOM = 16
    }
}
