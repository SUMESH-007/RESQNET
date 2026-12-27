package com.resqnet.ui.screens.safety

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.database.entity.SafetyStatusEntity
import com.resqnet.data.model.SafetyStatus
import com.resqnet.data.model.UserRole
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.data.repository.SafetyRepository
import com.resqnet.data.repository.UserRepository
import com.resqnet.location.LocationProvider
import com.resqnet.location.LocationSnapshot
import com.resqnet.mesh.MeshNetworkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SafetyUiState(
    val myStatus: SafetyStatus? = null,
    val myNote: String = "",
    val myUpdatedAt: Long = 0L,
    val peers: List<SafetyStatusEntity> = emptyList(),
    val displayName: String = "",
    val role: UserRole = UserRole.CITIZEN,
    val shareLocation: Boolean = true,
    val location: LocationSnapshot? = null,
    val locationMessage: String? = null,
    val publishing: Boolean = false,
    val message: String? = null,
    val messageIsError: Boolean = false
) {
    val safeCount: Int get() = peers.count { it.status == SafetyStatus.SAFE }
    val needHelpCount: Int get() = peers.count { it.status != SafetyStatus.SAFE }
}

@HiltViewModel
class SafetyViewModel @Inject constructor(
    private val safetyRepository: SafetyRepository,
    private val userRepository: UserRepository,
    private val mesh: MeshNetworkManager,
    private val locationProvider: LocationProvider,
    private val prefs: UserPreferences
) : ViewModel() {

    private val draft = MutableStateFlow<String?>(null)
    private val location = MutableStateFlow<LocationSnapshot?>(null)
    private val locationMessage = MutableStateFlow<String?>(null)
    private val publishing = MutableStateFlow(false)
    private val message = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    val state: StateFlow<SafetyUiState> = combine(
        safetyRepository.observeAll(),
        userRepository.session,
        combine(draft, location, locationMessage) { d, l, m -> Triple(d, l, m) },
        combine(publishing, message) { p, m -> p to m }
    ) { statuses, session, geo, runtime ->
        val (draftNote, snapshot, geoMessage) = geo
        val (isPublishing, msg) = runtime
        val myDeviceId = session.user?.userId ?: ""
        val mine = statuses.firstOrNull { it.deviceId == myDeviceId }
        SafetyUiState(
            myStatus = mine?.status,
            myNote = draftNote ?: mine?.note ?: "",
            myUpdatedAt = mine?.updatedAt ?: 0L,
            peers = statuses.filterNot { it.isMine || it.deviceId == myDeviceId }
                .sortedByDescending { it.updatedAt },
            displayName = session.user?.displayName ?: "",
            role = session.user?.role ?: UserRole.CITIZEN,
            shareLocation = session.preferences.shareLocation,
            location = snapshot,
            locationMessage = geoMessage,
            publishing = isPublishing,
            message = msg.first,
            messageIsError = msg.second
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SafetyUiState())

    init {
        refreshLocation()
    }

    fun updateNote(text: String) {
        draft.value = text.take(280)
    }

    fun setShareLocation(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setShareLocation(enabled)
            if (enabled) refreshLocation() else location.value = null
        }
    }

    fun refreshLocation() {
        if (!locationProvider.hasPermission()) {
            location.value = null
            locationMessage.value = "Location permission not granted. Your status is shared without coordinates."
            return
        }
        viewModelScope.launch {
            val lastKnown = withContext(Dispatchers.IO) {
                runCatching { locationProvider.lastKnownLocation() }.getOrNull()
            }
            location.value = lastKnown
            locationMessage.value = if (lastKnown == null) {
                "No GPS fix yet. Sharing without coordinates."
            } else if (lastKnown.isStale) {
                "Using last known fix from ${com.resqnet.core.TimeUtil.relative(lastKnown.timestamp)}."
            } else {
                null
            }
            val fresh = locationProvider.currentLocation()
            if (fresh != null) {
                location.value = fresh
                locationMessage.value = if (fresh.isStale) {
                    "Using last known fix from ${com.resqnet.core.TimeUtil.relative(fresh.timestamp)}."
                } else {
                    null
                }
            }
        }
    }

    fun publish(status: SafetyStatus) {
        publishing.value = true
        viewModelScope.launch {
            val share = prefs.current().shareLocation && locationProvider.hasPermission()
            val snapshot = if (share) {
                location.value ?: withContext(Dispatchers.IO) {
                    runCatching { locationProvider.lastKnownLocation() }.getOrNull()
                }
            } else {
                null
            }
            mesh.publishSafetyStatus(
                status = status,
                note = draft.value?.trim()?.takeIf { it.isNotEmpty() },
                latitude = snapshot?.latitude,
                longitude = snapshot?.longitude
            ).onSuccess {
                message.value = ("Status \"${status.label}\" saved and queued for every nearby device.") to false
            }.onFailure {
                message.value = ("Could not publish the status: ${it.message ?: "unknown error"}") to true
            }
            publishing.value = false
        }
    }

    fun dismissMessage() {
        message.value = null to false
    }
}
