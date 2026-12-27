package com.resqnet.ui.screens.broadcast

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.model.BroadcastCategory
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.UserRole
import com.resqnet.data.repository.BroadcastRepository
import com.resqnet.data.repository.UserRepository
import com.resqnet.mesh.MeshNetworkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BroadcastUiState(
    val category: BroadcastCategory? = null,
    val content: String = "",
    val validForHours: Int = 6,
    val broadcasts: List<BroadcastEntity> = emptyList(),
    val connectedPeers: Int = 0,
    val role: UserRole = UserRole.CITIZEN,
    val publishing: Boolean = false,
    val message: String? = null,
    val messageIsError: Boolean = false
)

@HiltViewModel
class BroadcastViewModel @Inject constructor(
    private val broadcastRepository: BroadcastRepository,
    private val userRepository: UserRepository,
    private val mesh: MeshNetworkManager
) : ViewModel() {

    private val draft = MutableStateFlow(Triple<BroadcastCategory?, String, Int>(null, "", 6))
    private val publishing = MutableStateFlow(false)
    private val message = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    val state: StateFlow<BroadcastUiState> = combine(
        draft,
        broadcastRepository.observeAll(),
        mesh.state,
        userRepository.session,
        combine(publishing, message) { p, m -> p to m }
    ) { input, broadcasts, meshState, session, runtime ->
        val (category, content, hours) = input
        val (isPublishing, msg) = runtime
        BroadcastUiState(
            category = category,
            content = content,
            validForHours = hours,
            broadcasts = broadcasts.sortedByDescending { it.createdAt },
            connectedPeers = meshState.connectedDeviceCount,
            role = session.user?.role ?: UserRole.CITIZEN,
            publishing = isPublishing,
            message = msg.first,
            messageIsError = msg.second
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BroadcastUiState())

    fun selectCategory(category: BroadcastCategory) {
        draft.value = draft.value.copy(first = category)
    }

    fun updateContent(text: String) {
        draft.value = draft.value.copy(second = text.take(500))
    }

    fun setValidForHours(hours: Int) {
        draft.value = draft.value.copy(third = hours)
    }

    fun publish() {
        val (category, content, hours) = draft.value
        if (category == null) {
            message.value = "Choose a broadcast category first." to true
            return
        }
        if (content.isBlank()) {
            message.value = "Write the message you want to broadcast." to true
            return
        }
        publishing.value = true
        viewModelScope.launch {
            val user = userRepository.currentUser()
            if (user == null) {
                message.value = "Create a local profile first." to true
                publishing.value = false
                return@launch
            }
            val broadcast = broadcastRepository.createLocal(
                senderId = user.userId,
                senderName = user.displayName,
                category = category,
                content = content.trim(),
                validForMs = hours * 60L * 60L * 1000L
            )
            mesh.publishBroadcast(broadcast)
                .onSuccess {
                    val stored = broadcastRepository.getById(broadcast.id)
                    val detail = when (stored?.deliveryStatus) {
                        DeliveryStatus.SENT, DeliveryStatus.DELIVERED ->
                            "Handed to ${state.value.connectedPeers} connected device(s)."

                        else -> "Queued locally; it will be sent as soon as a device connects."
                    }
                    draft.value = Triple(null, "", hours)
                    message.value = ("Broadcast saved. $detail") to false
                }
                .onFailure {
                    message.value = ("Broadcast saved locally but could not be published: " +
                        (it.message ?: "unknown error")) to true
                }
            publishing.value = false
        }
    }

    fun dismissMessage() {
        message.value = null to false
    }

    /** Re-sends a still-valid broadcast under a fresh envelope id, keeping the same broadcast row. */
    fun retry(broadcast: BroadcastEntity) {
        publishing.value = true
        viewModelScope.launch {
            mesh.resendBroadcast(broadcast.id)
                .onSuccess {
                    message.value = "A new signed copy of the broadcast is queued for delivery." to false
                }
                .onFailure {
                    message.value = (it.message ?: "The broadcast could not be re-sent") to true
                }
            publishing.value = false
        }
    }

    fun expiryLabel(broadcast: BroadcastEntity): String =
        if (broadcast.expiresAt <= System.currentTimeMillis()) {
            "expired"
        } else {
            "valid ${TimeUtil.duration(broadcast.expiresAt - System.currentTimeMillis())} more"
        }
}
