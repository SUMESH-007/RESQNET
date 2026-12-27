package com.resqnet.ui.screens.info

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.model.BroadcastCategory
import com.resqnet.data.model.SosCategory
import com.resqnet.data.repository.BroadcastRepository
import com.resqnet.data.repository.SosRepository
import com.resqnet.mesh.MeshNetworkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class NoticeKind { SOS, BROADCAST }

data class NoticeItem(
    val id: String,
    val kind: NoticeKind,
    val title: String,
    val body: String,
    val senderName: String,
    val timestamp: Long,
    val sosCategory: SosCategory? = null,
    val broadcastCategory: BroadcastCategory? = null
)

data class NotificationsUiState(
    val items: List<NoticeItem> = emptyList(),
    val meshRunning: Boolean = false,
    val connectedPeers: Int = 0
)

@HiltViewModel
class NotificationsViewModel @Inject constructor(
    sosRepository: SosRepository,
    broadcastRepository: BroadcastRepository,
    mesh: MeshNetworkManager
) : ViewModel() {

    val state: StateFlow<NotificationsUiState> = combine(
        sosRepository.observeIncoming(),
        broadcastRepository.observeAll(),
        mesh.state
    ) { alerts, broadcasts, meshState ->
        val sosItems = alerts.map { alert ->
            NoticeItem(
                id = alert.id,
                kind = NoticeKind.SOS,
                title = "SOS · ${alert.category.label}",
                body = alert.description.ifBlank { "No description was provided." },
                senderName = alert.senderName,
                timestamp = alert.createdAt,
                sosCategory = alert.category
            )
        }
        val broadcastItems = broadcasts.filterNot { it.isMine }.map { broadcast ->
            NoticeItem(
                id = broadcast.id,
                kind = NoticeKind.BROADCAST,
                title = broadcast.category.label,
                body = broadcast.content,
                senderName = broadcast.senderName,
                timestamp = broadcast.createdAt,
                broadcastCategory = broadcast.category
            )
        }
        NotificationsUiState(
            items = (sosItems + broadcastItems).sortedByDescending { it.timestamp },
            meshRunning = meshState.running,
            connectedPeers = meshState.connectedDeviceCount
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationsUiState())
}
