package com.resqnet.ui.screens.sos

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.database.entity.SosCancellationEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.UserRole
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.data.repository.SosRepository
import com.resqnet.data.repository.SosCancellationRepository
import com.resqnet.data.repository.UserRepository
import com.resqnet.location.BatteryInfo
import com.resqnet.location.EmergencyLocationRules
import com.resqnet.location.LocationProvider
import com.resqnet.location.LocationSnapshot
import com.resqnet.location.SosTrackingManager
import com.resqnet.location.SosTrackingState
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.service.SosTrackingService
import com.resqnet.notifications.SosAlertFeedback
import com.resqnet.notifications.SosAlertRules
import com.resqnet.notifications.SosSentConfirmation
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SosUiState(
    val category: SosCategory? = null,
    val description: String = "",
    val location: LocationSnapshot? = null,
    val locationLoading: Boolean = false,
    val locationMessage: String? = null,
    /** Short state of GPS acquisition shown next to the coordinates. */
    val gpsStatus: String? = null,
    /** Live state of the SOS location tracking loop. */
    val tracking: SosTrackingState = SosTrackingState(),
    val shareLocation: Boolean = true,
    val submitting: Boolean = false,
    val resultMessage: String? = null,
    val resultIsError: Boolean = false,
    /** Red sender confirmation after a stored SOS; null when no new SOS was just submitted. */
    val sentConfirmation: SosSentConfirmation? = null,
    val activeAlert: SosAlertEntity? = null,
    val latestCancellation: SosCancellationEntity? = null,
    val connectedPeers: Int = 0,
    val role: UserRole = UserRole.CITIZEN
)

@HiltViewModel
class SosViewModel @Inject constructor(
    private val sosRepository: SosRepository,
    private val cancellationRepository: SosCancellationRepository,
    private val userRepository: UserRepository,
    private val mesh: MeshNetworkManager,
    private val locationProvider: LocationProvider,
    private val trackingManager: SosTrackingManager,
    private val prefs: UserPreferences,
    private val alertFeedback: SosAlertFeedback,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _state = MutableStateFlow(SosUiState())
    val state: StateFlow<SosUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val preferences = prefs.current()
            _state.update { it.copy(shareLocation = preferences.shareLocation) }
        }
        viewModelScope.launch {
            userRepository.observeCurrentUser().collect { user ->
                _state.update { it.copy(role = user?.role ?: UserRole.CITIZEN) }
            }
        }
        viewModelScope.launch {
            sosRepository.observeMine().collect { alerts ->
                _state.update { current ->
                    current.copy(activeAlert = alerts.firstOrNull { it.status.isOpen })
                }
            }
        }
        viewModelScope.launch {
            mesh.state.collect { m ->
                _state.update { it.copy(connectedPeers = m.connectedDeviceCount) }
            }
        }
        viewModelScope.launch {
            cancellationRepository.observeLatestMine().collect { cancellation ->
                _state.update { it.copy(latestCancellation = cancellation) }
            }
        }
        viewModelScope.launch {
            trackingManager.state.collect { tracking ->
                _state.update { it.copy(tracking = tracking) }
            }
        }
        refreshLocation()
    }

    fun selectCategory(category: SosCategory) {
        _state.update { it.copy(category = category, resultMessage = null, resultIsError = false) }
    }

    fun updateDescription(text: String) {
        _state.update { it.copy(description = text.take(600)) }
    }

    fun setShareLocation(enabled: Boolean) {
        _state.update { it.copy(shareLocation = enabled) }
        viewModelScope.launch { prefs.setShareLocation(enabled) }
        if (enabled) refreshLocation()
    }

    fun refreshLocation() {
        if (!locationProvider.hasPermission()) {
            _state.update {
                it.copy(
                    locationLoading = false,
                    location = null,
                    locationMessage = "Location permission is not granted. SOS will be sent without coordinates.",
                    gpsStatus = "GPS permission not granted"
                )
            }
            return
        }
        if (!locationProvider.isLocationServiceEnabled()) {
            viewModelScope.launch {
                val lastKnown = withContext(Dispatchers.IO) {
                    runCatching { locationProvider.lastKnownLocation() }.getOrNull()
                }
                _state.update {
                    it.copy(
                        location = lastKnown,
                        locationLoading = false,
                        locationMessage = "Location services are off. " +
                            (lastKnown?.let { snapshot -> "Showing last known fix from ${com.resqnet.core.TimeUtil.relative(snapshot.timestamp)}." }
                                ?: "No last known fix is available."),
                        gpsStatus = "GPS is off — last known location shown"
                    )
                }
            }
            return
        }
        _state.update { it.copy(locationLoading = true, locationMessage = null, gpsStatus = "Acquiring GPS fix…") }
        viewModelScope.launch {
            val snapshot = locationProvider.currentLocation()
            val status = EmergencyLocationRules.gpsSignalLabel(
                gpsAvailable = snapshot != null && !snapshot.isStale,
                hasFix = snapshot != null,
                fixFresh = snapshot != null && !snapshot.isStale
            )
            _state.update {
                it.copy(
                    location = snapshot,
                    locationLoading = false,
                    gpsStatus = when {
                        snapshot == null -> "No GPS fix available — you can send SOS without coordinates"
                        snapshot.isStale -> "Last known location shown — not a current fix"
                        !locationProvider.hasFinePermission() ->
                            "Approximate location only — accuracy may be low (${com.resqnet.core.Formatters.accuracy(snapshot.accuracyMeters)})"
                        else -> status
                    },
                    locationMessage = when {
                        snapshot == null -> "No GPS fix available yet. You can send SOS without coordinates."
                        snapshot.isStale -> "Using last known fix from " +
                            com.resqnet.core.TimeUtil.relative(snapshot.timestamp) + "."
                        else -> null
                    }
                )
            }
        }
    }

    fun submitSos() {
        val category = _state.value.category ?: return
        _state.update {
            it.copy(
                submitting = true,
                resultMessage = null,
                resultIsError = false,
                sentConfirmation = null
            )
        }
        viewModelScope.launch {
            val user = userRepository.currentUser()
            if (user == null) {
                _state.update { it.copy(submitting = false, resultIsError = true, resultMessage = "Create a local profile first.") }
                return@launch
            }
            val preferences = prefs.current()
            val includeLocation = _state.value.shareLocation && locationProvider.hasPermission()
            val snapshot = if (includeLocation) {
                _state.value.location ?: locationProvider.currentLocation(8_000)
                    ?: withContext(Dispatchers.IO) {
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
                description = _state.value.description.trim(),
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
            // Start continuous location updates for this emergency right away, so the position
            // stays current while the SOS is open, including when the app leaves the foreground.
            trackingManager.start(alert.id)
            SosTrackingService.start(context)
            val stored = sosRepository.getById(alert.id)
            val deliveryStatus = stored?.deliveryStatus ?: DeliveryStatus.QUEUED
            if (publish.isSuccess) {
                // Stored in the encrypted outbox: show the red sender confirmation and a short
                // confirmation vibration/sound. The stage is taken from the real delivery state;
                // "Delivered" only ever appears after a signed acknowledgement.
                alertFeedback.playSentConfirmation()
                val confirmation = SosAlertRules.senderConfirmation(
                    alert = alert,
                    deliveryStatus = deliveryStatus,
                    publishFailed = false
                )
                _state.update {
                    it.copy(
                        submitting = false,
                        category = null,
                        description = "",
                        location = snapshot ?: it.location,
                        sentConfirmation = confirmation,
                        resultMessage = null,
                        resultIsError = false
                    )
                }
            } else {
                val message = "SOS saved on this device, but publishing failed: " +
                    (publish.exceptionOrNull()?.message ?: "unknown error") +
                    " It stays stored on this device."
                _state.update {
                    it.copy(
                        submitting = false,
                        category = null,
                        description = "",
                        location = snapshot ?: it.location,
                        sentConfirmation = null,
                        resultMessage = message,
                        resultIsError = true
                    )
                }
            }
        }
    }

    /**
     * Cancels the active alert locally *and* queues the signed cancellation event, so devices that
     * already hold the alert mark it cancelled instead of keeping a ghost emergency in their list.
     */
    fun cancelActiveAlert(reason: String? = null) {
        val alert = _state.value.activeAlert ?: return
        viewModelScope.launch {
            mesh.cancelSos(alert.id, reason)
                .onSuccess { cancellationId ->
                    trackingManager.stop()
                    SosTrackingService.stop(context)
                    _state.update {
                        it.copy(
                            resultMessage = "Your SOS was cancelled. Cancellation $cancellationId is " +
                                "signed and will reach every device that holds the alert; " +
                                "delivery is shown once a device acknowledges it.",
                            resultIsError = false
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            resultMessage = "The alert was cancelled on this device, but the signed " +
                                "cancellation could not be queued: " +
                                (error.message ?: "unknown error"),
                            resultIsError = true
                        )
                    }
                }
        }
    }

    /** Re-sends an SOS that is still open but was never acknowledged. */
    fun retryDelivery() {
        val alert = _state.value.activeAlert ?: return
        viewModelScope.launch {
            mesh.resendSos(alert.id)
                .onSuccess {
                    _state.update {
                        it.copy(
                            resultMessage = "A new signed copy of the alert is queued for delivery.",
                            resultIsError = false
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { current ->
                        current.copy(
                            resultMessage = error.message ?: "The alert could not be re-sent",
                            resultIsError = true
                        )
                    }
                }
        }
    }

    fun dismissResult() {
        _state.update { it.copy(resultMessage = null, resultIsError = false) }
    }

    fun dismissSentConfirmation() {
        _state.update { it.copy(sentConfirmation = null) }
    }

    fun hasLocationPermission(): Boolean = locationProvider.hasPermission()
}
