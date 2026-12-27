package com.resqnet.ui.screens.sos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.database.entity.SosCancellationEntity
import com.resqnet.data.repository.SosCancellationRepository
import com.resqnet.data.repository.SosRepository
import com.resqnet.location.LocationProvider
import com.resqnet.location.LocationSnapshot
import com.resqnet.mesh.MeshNetworkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SosHistoryState(
    val mine: List<SosAlertEntity> = emptyList(),
    val incoming: List<SosAlertEntity> = emptyList(),
    val cancellations: Map<String, SosCancellationEntity> = emptyMap(),
    val showMine: Boolean = false,
    val hideArchived: Boolean = false,
    val busyAlertId: String? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
    /** This phone's own fix, used for the straight-line distance to a received alert. */
    val myLocation: LocationSnapshot? = null
) {
    val visible: List<SosAlertEntity>
        get() = (if (showMine) mine else incoming)
            .filter { !hideArchived || !it.archived }

    fun cancellationFor(sosId: String): SosCancellationEntity? = cancellations[sosId]
}

@HiltViewModel
class SosHistoryViewModel @Inject constructor(
    private val sosRepository: SosRepository,
    private val cancellationRepository: SosCancellationRepository,
    private val mesh: MeshNetworkManager,
    private val locationProvider: LocationProvider
) : ViewModel() {

    private val showMine = MutableStateFlow(false)
    private val hideArchived = MutableStateFlow(false)
    private val busy = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val myLocation = MutableStateFlow<LocationSnapshot?>(null)

    init {
        myLocation.value = locationProvider.lastKnownLocation()
        viewModelScope.launch {
            val fresh = locationProvider.currentLocation(8_000)
            if (fresh != null) myLocation.value = fresh
        }
    }

    val state: StateFlow<SosHistoryState> = combine(
        sosRepository.observeMine(),
        sosRepository.observeIncoming(),
        cancellationRepository.observeAll(),
        combine(showMine, hideArchived) { mine, hide -> mine to hide },
        combine(busy, message, myLocation) { id, msg, location -> Triple(id, msg, location) }
    ) { mine, incoming, cancellations, tabs, runtime ->
        val (showMineTab, hideArchivedRows) = tabs
        val (busyId, msg, myLocationValue) = runtime
        SosHistoryState(
            mine = mine,
            incoming = incoming,
            cancellations = cancellations.groupBy { it.sosId }.mapValues { (_, rows) ->
                rows.maxByOrNull { it.createdAt }!!
            },
            showMine = showMineTab,
            hideArchived = hideArchivedRows,
            busyAlertId = busyId,
            message = msg.first,
            messageIsError = msg.second,
            myLocation = myLocationValue
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SosHistoryState())

    fun toggleMine(mine: Boolean) {
        showMine.value = mine
    }

    fun setHideArchived(hide: Boolean) {
        hideArchived.value = hide
    }

    /** Archived records are exempt from the retention sweep; nothing is deleted here. */
    fun setArchived(alert: SosAlertEntity, archived: Boolean) {
        viewModelScope.launch {
            sosRepository.setArchived(alert.id, archived)
            message.value = (
                if (archived) "Alert archived. Retention will not delete it."
                else "Alert no longer archived; it can be removed by retention."
                ) to false
        }
    }

    /** Re-sends an open alert that was never acknowledged, without creating a second emergency. */
    fun retry(alert: SosAlertEntity) {
        busy.value = alert.id
        viewModelScope.launch {
            mesh.resendSos(alert.id)
                .onSuccess {
                    message.value = "A new signed copy of the alert is queued for delivery." to false
                }
                .onFailure {
                    message.value = (it.message ?: "The alert could not be re-sent") to true
                }
            busy.value = null
        }
    }

    fun cancelOwn(alert: SosAlertEntity) {
        busy.value = alert.id
        viewModelScope.launch {
            mesh.cancelSos(alert.id)
                .onSuccess {
                    message.value = "Alert cancelled and a signed cancellation is queued." to false
                }
                .onFailure {
                    message.value = (
                        "The alert was cancelled on this device, but the cancellation could not be " +
                            "queued: " + (it.message ?: "unknown error")
                        ) to true
                }
            busy.value = null
        }
    }

    fun dismissMessage() {
        message.value = null to false
    }
}
