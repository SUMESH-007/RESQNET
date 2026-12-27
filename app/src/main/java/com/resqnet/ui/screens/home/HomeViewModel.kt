package com.resqnet.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.database.entity.SafetyStatusEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.ConnectivitySnapshot
import com.resqnet.data.model.ConnectivityWatcher
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.UserRole
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.data.repository.BroadcastRepository
import com.resqnet.data.repository.MessageRepository
import com.resqnet.data.repository.SafetyRepository
import com.resqnet.data.repository.SosRepository
import com.resqnet.data.repository.UserRepository
import com.resqnet.location.BatteryInfo
import com.resqnet.location.LocationProvider
import com.resqnet.location.SosTrackingManager
import com.resqnet.mesh.ConnectivityCoordinator
import com.resqnet.service.SosTrackingService
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.mesh.MeshState
import com.resqnet.mesh.NetworkRoute
import com.resqnet.mesh.TransportPeer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class HomeUiState(
    val displayName: String = "",
    val role: UserRole = UserRole.CITIZEN,
    val mesh: MeshState = MeshState(),
    val connectivity: ConnectivitySnapshot = ConnectivitySnapshot(),
    /** Measured delivery path: internet validity, radio readiness, peers and queue. */
    val route: NetworkRoute = NetworkRoute(),
    val recentSos: List<SosAlertEntity> = emptyList(),
    val recentMessages: List<MessageEntity> = emptyList(),
    val mySafety: SafetyStatusEntity? = null,
    val activeBroadcasts: List<BroadcastEntity> = emptyList(),
    val peers: List<TransportPeer> = emptyList(),
    val locationSharing: Boolean = true,
    /** Open alert raised on this device: the SOS panel shows its real delivery state. */
    val activeSos: SosAlertEntity? = null,
    val sosBusy: Boolean = false,
    val sosMessage: String? = null,
    val locationPermission: Boolean = false,
    val locationServicesOn: Boolean = false,
    /** Devices seen by the current radio scan, not only linked peers. */
    val discoveredCount: Int = 0
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val mesh: MeshNetworkManager,
    connectivityWatcher: ConnectivityWatcher,
    coordinator: ConnectivityCoordinator,
    private val userRepository: UserRepository,
    private val sosRepository: SosRepository,
    private val messageRepository: MessageRepository,
    private val safetyRepository: SafetyRepository,
    private val broadcastRepository: BroadcastRepository,
    private val locationProvider: LocationProvider,
    private val trackingManager: SosTrackingManager,
    private val prefs: UserPreferences,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context
) : ViewModel() {

    private val sosBusy = MutableStateFlow(false)
    private val sosMessage = MutableStateFlow<String?>(null)

    private val feed = combine(
        sosRepository.observeRecent(4),
        messageRepository.observeRecent(3)
    ) { sos, messages -> sos to messages }

    private val community = combine(
        broadcastRepository.observeActive(),
        safetyRepository.observeAll(),
        mesh.discoveredDevices
    ) { broadcasts, safety, discovered -> Triple(broadcasts, safety, discovered) }

    private val sessionAndSos = combine(
        userRepository.session,
        sosRepository.observeMine()
    ) { session, mine -> session to mine.firstOrNull { it.isMine && it.status.isOpen } }

    private val sessionAndRoute = combine(sessionAndSos, coordinator.route) { session, route ->
        session to route
    }

    val state: StateFlow<HomeUiState> = combine(
        sessionAndRoute,
        mesh.state,
        connectivityWatcher.state,
        feed,
        community
    ) { sessionRoute, meshState, connectivity, feedPair, communityPair ->
        val (sessionPair, route) = sessionRoute
        val (session, activeSos) = sessionPair
        val (sos, messages) = feedPair
        val (broadcasts, safety, discovered) = communityPair
        HomeUiState(
            displayName = session.user?.displayName ?: session.preferences.displayName,
            role = session.user?.role ?: session.preferences.role,
            mesh = meshState,
            connectivity = connectivity,
            route = route,
            recentSos = sos,
            recentMessages = messages,
            mySafety = safety.firstOrNull { it.isMine },
            activeBroadcasts = broadcasts,
            peers = meshState.peers,
            locationSharing = session.preferences.shareLocation,
            activeSos = activeSos,
            sosBusy = sosBusy.value,
            sosMessage = sosMessage.value,
            locationPermission = locationProvider.hasPermission(),
            locationServicesOn = locationProvider.isLocationServiceEnabled(),
            discoveredCount = discovered.size
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun refreshDiscovery() {
        viewModelScope.launch { mesh.refreshDiscovery() }
    }

    fun retryPending() {
        viewModelScope.launch { mesh.retryPending() }
    }

    /**
     * Raises an SOS from the Home button.
     *
     * The alert is written to the local database first, then published: the mesh engine stores the
     * signed envelope in the outbox and hands it to whatever transport is available. With no peer
     * connected it stays queued and is retried automatically. No coordinate is invented: when the
     * permission or the fix is missing the alert is simply sent without coordinates.
     */
    fun raiseSos(category: SosCategory) {
        if (sosBusy.value) return
        sosBusy.value = true
        sosMessage.value = null
        viewModelScope.launch {
            try {
                val user = userRepository.currentUser()
                if (user == null) {
                    sosMessage.value = "Create a local profile before sending an SOS."
                    return@launch
                }
                val preferences = prefs.current()
                val includeLocation = preferences.shareLocation && locationProvider.hasPermission()
                val snapshot = if (includeLocation) {
                    locationProvider.currentLocation(LOCATION_TIMEOUT_MS) ?: withContext(Dispatchers.IO) {
                        runCatching { locationProvider.lastKnownLocation() }.getOrNull()
                    }
                } else {
                    null
                }
                val alert = sosRepository.createLocal(
                    senderId = user.userId,
                    senderName = user.displayName,
                    senderRole = user.role,
                    category = category,
                    description = "",
                    latitude = snapshot?.latitude,
                    longitude = snapshot?.longitude,
                    accuracyMeters = snapshot?.accuracyMeters,
                    locationTimestamp = snapshot?.timestamp,
                    locationIsStale = snapshot?.isStale ?: false,
                    ttl = preferences.defaultTtl,
                    altitudeMeters = snapshot?.altitudeMeters,
                    verticalAccuracyMeters = snapshot?.verticalAccuracyMeters,
                    speedMps = snapshot?.speedMps,
                    bearingDegrees = snapshot?.bearingDegrees,
                    batteryPercent = BatteryInfo.percent(context),
                    gpsAvailable = includeLocation && snapshot != null && !snapshot.isStale
                )
                val publish = mesh.publishSos(alert)
                trackingManager.start(alert.id)
                SosTrackingService.start(context)
                val stored = sosRepository.getById(alert.id)
                val fixNote = when {
                    snapshot == null -> " No GPS fix was available, so the alert has no coordinates."
                    snapshot.isStale -> " Coordinates are from a fix " +
                        "${TimeUtil.relative(snapshot.timestamp)} (last known position)."

                    else -> " Coordinates are attached."
                }
                sosMessage.value = when {
                    publish.isFailure ->
                        "SOS saved on this device (${alert.id}), but publishing failed: " +
                            (publish.exceptionOrNull()?.message ?: "unknown error")

                    stored?.deliveryStatus == DeliveryStatus.SENT ||
                        stored?.deliveryStatus == DeliveryStatus.DELIVERED ->
                        "SOS ${alert.id} saved and sent to nearby devices. It is marked Delivered " +
                            "only after a device acknowledges it."

                    else ->
                        "SOS ${alert.id} saved and pending in the outbox. It will be sent " +
                            "automatically when a RESQNET device connects."
                } + fixNote
            } finally {
                sosBusy.value = false
            }
        }
    }

    /** Cancels the open alert and publishes the signed cancellation. */
    fun cancelSos() {
        val alert = state.value.activeSos ?: return
        viewModelScope.launch {
            mesh.cancelSos(alert.id)
                .onSuccess {
                    trackingManager.stop()
                    SosTrackingService.stop(context)
                    sosMessage.value = "Your SOS is cancelled. The signed cancellation is queued " +
                        "for every device that holds the alert."
                }
                .onFailure { error ->
                    sosMessage.value = "Cancelled on this device, but the cancellation could not " +
                        "be queued: ${error.message ?: "unknown error"}"
                }
        }
    }

    /** Queues a fresh signed copy for an alert that was never acknowledged. */
    fun retrySos() {
        val alert = state.value.activeSos ?: return
        viewModelScope.launch {
            mesh.resendSos(alert.id)
                .onSuccess { sosMessage.value = "A new signed copy of the alert is queued." }
                .onFailure { error ->
                    sosMessage.value = error.message ?: "The alert could not be re-sent."
                }
        }
    }

    fun dismissSosMessage() {
        sosMessage.value = null
    }

    private companion object {
        const val LOCATION_TIMEOUT_MS = 8_000L
    }
}
