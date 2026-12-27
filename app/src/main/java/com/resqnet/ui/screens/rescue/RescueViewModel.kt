package com.resqnet.ui.screens.rescue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.database.entity.RescueAssignmentEntity
import com.resqnet.data.database.entity.RescueTrustEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.RescueTrustLevel
import com.resqnet.data.model.SosStatus
import com.resqnet.data.model.UserRole
import com.resqnet.data.repository.PeerRepository
import com.resqnet.data.repository.RescueRepository
import com.resqnet.data.repository.RescueTrustRepository
import com.resqnet.data.repository.SosRepository
import com.resqnet.data.repository.UserRepository
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.mesh.RescueControlPayload
import com.resqnet.security.TrustFingerprint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RescueCandidate(
    val deviceId: String,
    val displayName: String,
    val role: UserRole,
    val connected: Boolean,
    val publicKey: String,
    val fingerprint: String,
    val trustLevel: RescueTrustLevel
)

data class RescueUiState(
    val alerts: List<SosAlertEntity> = emptyList(),
    val assignments: List<RescueAssignmentEntity> = emptyList(),
    val candidates: List<RescueCandidate> = emptyList(),
    val trustRecords: List<RescueTrustEntity> = emptyList(),
    val myDeviceId: String = "",
    val myName: String = "",
    val myRole: UserRole = UserRole.CITIZEN,
    val statusMessage: String? = null,
    val statusIsError: Boolean = false,
    val busyAlertId: String? = null
) {
    val canCoordinate: Boolean get() = myRole.canCoordinateRescue
    val canAssign: Boolean get() = myRole.canAssignRescue

    val openAlerts: List<SosAlertEntity>
        get() = alerts.filter { it.status.isOpen }

    fun assignmentFor(sosId: String): RescueAssignmentEntity? =
        assignments.filter { it.sosId == sosId }.maxByOrNull { it.updatedAt }

    fun trustLevelFor(deviceId: String): RescueTrustLevel =
        trustRecords.firstOrNull { it.deviceId == deviceId }?.let { record ->
            if (record.revokedAt != null) RescueTrustLevel.REVOKED else RescueTrustLevel.TRUSTED
        } ?: RescueTrustLevel.UNVERIFIED

    fun trustRecordFor(deviceId: String): RescueTrustEntity? =
        trustRecords.firstOrNull { it.deviceId == deviceId }
}

/**
 * Rescue coordination. Status changes are applied to the local database *and* pushed into the mesh
 * as a chat notice to the person who raised the alert, so the reporting device actually learns that
 * rescuers are responding.
 *
 * Authority is a prototype trust model: the receiving device applies a remote instruction only when
 * the sender's pinned key is enrolled as a trusted coordinator on *that* device. This screen is where
 * a user compares the fingerprint out of band and creates or revokes that local record.
 */
@HiltViewModel
class RescueViewModel @Inject constructor(
    private val sosRepository: SosRepository,
    private val rescueRepository: RescueRepository,
    private val trustRepository: RescueTrustRepository,
    peerRepository: PeerRepository,
    userRepository: UserRepository,
    private val mesh: MeshNetworkManager
) : ViewModel() {

    private val message = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val busy = MutableStateFlow<String?>(null)

    val state: StateFlow<RescueUiState> = combine(
        sosRepository.observeAll(),
        rescueRepository.observeAll(),
        combine(peerRepository.observePinnedPeers(), mesh.state) { pinned, meshState ->
            pinned to meshState
        },
        combine(userRepository.session, trustRepository.observeAll()) { session, trust ->
            session to trust
        },
        combine(message, busy) { msg, busyId -> msg to busyId }
    ) { alerts, assignments, people, sessionAndTrust, runtime ->
        val (msg, busyAlertId) = runtime
        val (pinned, meshState) = people
        val (session, trustRecords) = sessionAndTrust
        val trustByDevice = trustRecords.associateBy { it.deviceId }
        val connectedIds = meshState.peers.map { it.peerId }.toSet()
        val candidates = (
            pinned.map { peer ->
                RescueCandidate(
                    deviceId = peer.deviceId,
                    displayName = peer.displayName,
                    role = peer.role,
                    connected = connectedIds.contains(peer.deviceId),
                    publicKey = peer.publicKey,
                    fingerprint = TrustFingerprint.of(peer.publicKey),
                    trustLevel = trustByDevice[peer.deviceId].let { record ->
                        if (record == null) RescueTrustLevel.UNVERIFIED
                        else if (record.revokedAt != null) RescueTrustLevel.REVOKED
                        else RescueTrustLevel.TRUSTED
                    }
                )
            } + meshState.peers.map { peer ->
                RescueCandidate(
                    deviceId = peer.peerId,
                    displayName = peer.displayName,
                    role = peer.role,
                    connected = true,
                    publicKey = peer.publicKey,
                    fingerprint = TrustFingerprint.of(peer.publicKey),
                    trustLevel = trustByDevice[peer.peerId].let { record ->
                        if (record == null) RescueTrustLevel.UNVERIFIED
                        else if (record.revokedAt != null) RescueTrustLevel.REVOKED
                        else RescueTrustLevel.TRUSTED
                    }
                )
            }
            )
            .associateBy { it.deviceId }
            .values
            .filter { it.role.canCoordinateRescue }
            .sortedWith(
                compareByDescending<RescueCandidate> { it.trustLevel == RescueTrustLevel.TRUSTED }
                    .thenByDescending { it.connected }
                    .thenBy { it.displayName }
            )

        RescueUiState(
            alerts = alerts.sortedWith(
                compareByDescending<SosAlertEntity> { it.status.isOpen }
                    .thenByDescending { it.priority.rank }
                    .thenByDescending { it.createdAt }
            ),
            assignments = assignments,
            candidates = candidates,
            trustRecords = trustRecords,
            myDeviceId = session.user?.userId ?: "",
            myName = session.user?.displayName ?: "",
            myRole = session.user?.role ?: UserRole.CITIZEN,
            statusMessage = msg.first,
            statusIsError = msg.second,
            busyAlertId = busyAlertId
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RescueUiState())

    fun acknowledge(alert: SosAlertEntity) {
        if (!state.value.canCoordinate) {
            report("Only a rescue volunteer or coordinator can acknowledge an alert.", true)
            return
        }
        busy.value = alert.id
        viewModelScope.launch {
            val me = state.value
            sosRepository.updateStatus(alert.id, SosStatus.ACKNOWLEDGED, acknowledged = true)
            rescueRepository.record(
                sosId = alert.id,
                assignedBy = me.myDeviceId,
                assignedByName = me.myName,
                assignedTo = me.myDeviceId,
                assignedToName = me.myName,
                status = SosStatus.ACKNOWLEDGED,
                note = "Acknowledged by rescuers"
            )
            notifyReporter(
                alert,
                "RESQNET: ${me.myName} (${me.myRole.label}) acknowledged your " +
                    "${alert.category.label} SOS. Keep the phone on and stay reachable.",
                RescueControlPayload(
                    sosId = alert.id,
                    action = RescueControlPayload.ACKNOWLEDGED,
                    actorName = me.myName,
                    actorRole = me.myRole.name,
                    status = SosStatus.ACKNOWLEDGED.name,
                    targetId = me.myDeviceId,
                    targetName = me.myName
                )
            )
            busy.value = null
            report("Alert acknowledged. The reporter is notified through the mesh.", false)
        }
    }

    fun assign(alert: SosAlertEntity, candidate: RescueCandidate) {
        if (!state.value.canAssign) {
            report("Only a rescue coordinator can assign an alert to a volunteer.", true)
            return
        }
        busy.value = alert.id
        viewModelScope.launch {
            val me = state.value
            rescueRepository.record(
                sosId = alert.id,
                assignedBy = me.myDeviceId,
                assignedByName = me.myName,
                assignedTo = candidate.deviceId,
                assignedToName = candidate.displayName,
                status = SosStatus.RESCUE_ASSIGNED,
                note = "Assigned by ${me.myName}"
            )
            sosRepository.assign(alert.id, candidate.deviceId, candidate.displayName, SosStatus.RESCUE_ASSIGNED)
            mesh.sendChat(
                candidate.deviceId,
                "RESQNET ASSIGNMENT: ${alert.category.label} at " +
                    "${com.resqnet.core.Formatters.coordinatesShort(alert.latitude, alert.longitude)} " +
                    "(reported by ${alert.senderName}). ${alert.description.take(200)}",
                RescueControlPayload(
                    sosId = alert.id,
                    action = RescueControlPayload.ASSIGNED,
                    actorName = me.myName,
                    actorRole = me.myRole.name,
                    status = SosStatus.RESCUE_ASSIGNED.name,
                    targetId = candidate.deviceId,
                    targetName = candidate.displayName
                )
            )
            notifyReporter(
                alert,
                "RESQNET: ${candidate.displayName} has been assigned to your " +
                    "${alert.category.label} SOS.",
                RescueControlPayload(
                    sosId = alert.id,
                    action = RescueControlPayload.ASSIGNED,
                    actorName = me.myName,
                    actorRole = me.myRole.name,
                    status = SosStatus.RESCUE_ASSIGNED.name,
                    targetId = candidate.deviceId,
                    targetName = candidate.displayName
                )
            )
            busy.value = null
            report("Assigned to ${candidate.displayName}. The volunteer was messaged directly.", false)
        }
    }

    fun updateStatus(alert: SosAlertEntity, status: SosStatus) {
        if (!state.value.canCoordinate) {
            report("Only a rescue volunteer or coordinator can change an alert status.", true)
            return
        }
        busy.value = alert.id
        viewModelScope.launch {
            sosRepository.updateStatus(alert.id, status, acknowledged = true)
            sosRepository.getById(alert.id)?.let { stored ->
                rescueRepository.record(
                    sosId = stored.id,
                    assignedBy = state.value.myDeviceId,
                    assignedByName = state.value.myName,
                    assignedTo = stored.assignedTo ?: state.value.myDeviceId,
                    assignedToName = stored.assignedToName ?: state.value.myName,
                    status = status,
                    note = "Status changed to ${status.label}"
                )
                notifyReporter(
                    stored,
                    "RESQNET: the status of your ${stored.category.label} SOS is now " +
                        "\"${status.label}\".",
                    RescueControlPayload(
                        sosId = stored.id,
                        action = RescueControlPayload.STATUS,
                        actorName = state.value.myName,
                        actorRole = state.value.myRole.name,
                        status = status.name
                    )
                )
            }
            busy.value = null
            report("Status updated to ${status.label} and shared with the reporter.", false)
        }
    }

    fun addNote(alert: SosAlertEntity, note: String) {
        if (note.isBlank()) return
        if (!state.value.canCoordinate) {
            report("Only a rescue volunteer or coordinator can add a rescue note.", true)
            return
        }
        busy.value = alert.id
        viewModelScope.launch {
            sosRepository.updateNotes(alert.id, note.trim())
            notifyReporter(
                alert,
                "RESQNET note: ${note.trim()}",
                RescueControlPayload(
                    sosId = alert.id,
                    action = RescueControlPayload.NOTE,
                    actorName = state.value.myName,
                    actorRole = state.value.myRole.name,
                    note = note.trim()
                )
            )
            busy.value = null
            report("Note saved and sent to the reporting device.", false)
        }
    }

    /**
     * Enrols the exact key of a peer as a trusted rescue authority on this device. The user is asked
     * to compare [RescueCandidate.fingerprint] out of band first; the UI shows both the fingerprint
     * and the prototype warning.
     */
    fun trust(candidate: RescueCandidate) {
        viewModelScope.launch {
            val me = state.value
            trustRepository.trust(
                deviceId = candidate.deviceId,
                displayName = candidate.displayName,
                publicKey = candidate.publicKey,
                role = candidate.role,
                issuedByDeviceId = me.myDeviceId,
                issuedByName = me.myName
            )
            report(
                "${candidate.displayName} is trusted on this device for the key ${candidate.fingerprint}. " +
                    "This is a local prototype record, not an official credential.",
                false
            )
        }
    }

    fun revoke(deviceId: String, displayName: String) {
        viewModelScope.launch {
            trustRepository.revoke(deviceId)
            report("Trust revoked for $displayName. Their rescue instructions are ignored from now on.", false)
        }
    }

    fun dismissMessage() {
        message.value = null to false
    }

    fun refreshLinks() {
        viewModelScope.launch { mesh.retryPending() }
    }

    /**
     * Only devices that can receive a direct frame are messaged. A queued chat is still persisted by
     * the mesh outbox, so the notice is delivered whenever that device appears.
     */
    private suspend fun notifyReporter(
        alert: SosAlertEntity,
        body: String,
        control: RescueControlPayload? = null
    ) {
        if (alert.senderId == state.value.myDeviceId) return
        mesh.sendChat(alert.senderId, body, control)
    }

    private fun report(text: String, isError: Boolean) {
        message.value = text to isError
    }
}
