package com.resqnet.ui.screens.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.bluetooth.BluetoothTransport
import com.resqnet.data.database.entity.DeviceEntity
import com.resqnet.data.database.entity.NetworkEventEntity
import com.resqnet.data.repository.NetworkEventRepository
import com.resqnet.data.repository.PeerRepository
import com.resqnet.discovery.NearbyDevice
import com.resqnet.mesh.DiscoveredDevice
import com.resqnet.mesh.MeshDiagnostics
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.mesh.MeshState
import com.resqnet.wifi.P2pPhase
import com.resqnet.wifi.WifiDirectTransport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NetworkUiState(
    val mesh: MeshState = MeshState(),
    val discovered: List<DiscoveredDevice> = emptyList(),
    /** Classified nearby devices: connected, verified, discovered this session, unavailable, known. */
    val nearby: List<NearbyDevice> = emptyList(),
    /** Bluetooth bonded devices: remembered by Android, not proof that they are in range. */
    val paired: List<DiscoveredDevice> = emptyList(),
    val events: List<NetworkEventEntity> = emptyList(),
    val knownDevices: List<DeviceEntity> = emptyList(),
    val diagnostics: MeshDiagnostics? = null,
    val actionMessage: String? = null,
    val wifiGroup: String = "",
    /** Real Wi-Fi Direct framework phase (discovering, connecting, connected, …). */
    val wifiPhase: P2pPhase = P2pPhase.IDLE,
    /** Device id currently being connected, so the list can show a real progress state. */
    val connectingId: String? = null
)

private data class DiscoveryBundle(
    val discovered: List<DiscoveredDevice>,
    val nearby: List<NearbyDevice>,
    val paired: List<DiscoveredDevice>,
    val wifiPhase: P2pPhase
)

@HiltViewModel
class NetworkViewModel @Inject constructor(
    private val mesh: MeshNetworkManager,
    bluetooth: BluetoothTransport,
    wifi: WifiDirectTransport,
    peerRepository: PeerRepository,
    eventRepository: NetworkEventRepository
) : ViewModel() {

    private val diagnostics = MutableStateFlow<MeshDiagnostics?>(null)
    private val actionMessage = MutableStateFlow<String?>(null)
    private val connecting = MutableStateFlow<String?>(null)

    val state: StateFlow<NetworkUiState> = combine(
        mesh.state,
        combine(mesh.discoveredDevices, mesh.nearbyDevices, mesh.pairedDevices, wifi.phase) { discovered, nearby, paired, phase ->
            DiscoveryBundle(discovered, nearby, paired, phase)
        },
        eventRepository.observeRecent(60),
        peerRepository.observeDevices(),
        combine(diagnostics, actionMessage, connecting) { diag, message, busy -> Triple(diag, message, busy) }
    ) { meshState, discovery, events, devices, extra ->
        val (diag, message, busy) = extra
        NetworkUiState(
            mesh = meshState,
            discovered = discovery.discovered,
            nearby = discovery.nearby,
            paired = discovery.paired,
            events = events,
            knownDevices = devices,
            diagnostics = diag,
            actionMessage = message,
            wifiGroup = wifi.currentGroupInfo(),
            wifiPhase = discovery.wifiPhase,
            connectingId = busy
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetworkUiState())

    init {
        refreshDiagnostics()
    }

    fun refresh() {
        viewModelScope.launch {
            val started = mesh.refreshDiscovery()
            actionMessage.value = if (started) {
                "Scanning for nearby RESQNET devices…"
            } else {
                "Discovery could not start. Grant nearby-device permissions and turn on the radio."
            }
        }
    }

    fun connect(device: DiscoveredDevice) {
        if (connecting.value != null) return
        viewModelScope.launch {
            connecting.value = device.id
            actionMessage.value = "Connecting to ${device.name}…"
            val connected = if (device.transport == com.resqnet.data.model.TransportType.BLUETOOTH) {
                mesh.connectBluetooth(device)
            } else {
                mesh.connectWifiDirect(device)
            }
            actionMessage.value = if (connected) {
                "${device.name} is linked and authenticated."
            } else {
                "Could not connect to ${device.name}. Open RESQNET on that Android device and keep " +
                    "both phones close; the reason is shown under the Bluetooth or Wi-Fi Direct radio status."
            }
            connecting.value = null
        }
    }

    /**
     * Connect from the classified list. Only a record with a usable address becomes a target; a
     * device that never passed the RESQNET handshake is still only a candidate.
     */
    fun connectNearby(device: NearbyDevice) {
        val target = device.connectTarget()
        if (target == null) {
            actionMessage.value = "${device.displayName} has no current address. Press Scan now."
            return
        }
        connect(target)
    }

    fun disconnectNearby(device: NearbyDevice) {
        val peerId = device.deviceId
        if (peerId == null) {
            actionMessage.value = "This device never completed a handshake, so there is no link to close."
            return
        }
        disconnect(peerId)
    }

    fun disconnect(peerId: String) {
        viewModelScope.launch {
            mesh.disconnect(peerId)
            actionMessage.value = "Link closed"
        }
    }

    fun retryQueue() {
        viewModelScope.launch {
            mesh.retryPending()
            actionMessage.value = "Retry cycle requested for queued envelopes"
        }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch { diagnostics.value = runCatching { mesh.diagnostics() }.getOrNull() }
    }

    fun clearDedupeCache() {
        viewModelScope.launch {
            mesh.clearDedupeCache()
            diagnostics.value = runCatching { mesh.diagnostics() }.getOrNull()
            actionMessage.value = "Duplicate-detection cache cleared"
        }
    }

    /** Outcome of the system dialog that makes this phone discoverable for a Bluetooth scan. */
    fun onDiscoverableResult(accepted: Boolean) {
        actionMessage.value = if (accepted) {
            "This phone is discoverable for 5 minutes. Keep RESQNET open so it can accept the link."
        } else {
            "This phone stayed hidden. A Bluetooth scan on the other phone cannot see it until you " +
                "allow discoverable mode, or use Wi-Fi Direct instead."
        }
    }

    fun dismissMessage() {
        actionMessage.value = null
    }
}
