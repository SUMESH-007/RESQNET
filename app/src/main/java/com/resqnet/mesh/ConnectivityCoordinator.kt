package com.resqnet.mesh

import com.resqnet.bluetooth.BluetoothTransport
import com.resqnet.data.model.ConnectivitySnapshot
import com.resqnet.data.model.ConnectivityWatcher
import com.resqnet.data.model.TransportStatus
import com.resqnet.data.repository.OutboxRepository
import com.resqnet.wifi.WifiDirectTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The real delivery paths this device has right now.
 *
 * The project owner selected Option A (fully offline, no backend), so `onlineTransportConfigured`
 * is always false and internet availability is reported only. It never changes how a message is
 * delivered: the offline transports are the only delivery paths. See ONLINE_BACKEND.md.
 */
data class NetworkRoute(
    val internetAvailable: Boolean = false,
    val internetValidated: Boolean = false,
    val onlineTransportConfigured: Boolean = false,
    val bluetoothReady: Boolean = false,
    val wifiDirectReady: Boolean = false,
    val activePeers: Int = 0,
    val pendingMessages: Int = 0
) {
    /** Internet that Android has validated: a captive portal does not count. */
    val internetUsable: Boolean get() = internetAvailable && internetValidated

    /** At least one offline radio can start a link. */
    val meshReady: Boolean get() = bluetoothReady || wifiDirectReady

    /** A peer is linked right now, so a message can leave this device immediately. */
    val canDeliverNow: Boolean get() = activePeers > 0

    /**
     * Short, truthful text for the dashboard. Internet is deliberately absent: with no backend it
     * cannot carry a message, so it must not read as a delivery path.
     */
    val summary: String
        get() = when {
            canDeliverNow -> "Local mesh · $activePeers linked"
            meshReady && pendingMessages > 0 ->
                "Local mesh ready · $pendingMessages waiting for a peer"

            meshReady -> "Local mesh ready · no peer linked"
            else -> "No radio available · check Bluetooth and Wi-Fi Direct"
        }
}

/**
 * Decides the delivery path from measured state only. Kept free of Android types so the decision
 * can be unit tested without a device.
 */
object RoutePlanner {

    fun plan(
        internet: ConnectivitySnapshot,
        transports: List<TransportState>,
        activePeers: Int,
        pendingMessages: Int,
        onlineTransportConfigured: Boolean = false
    ): NetworkRoute {
        val bluetooth = transports.firstOrNull { it.type == com.resqnet.data.model.TransportType.BLUETOOTH }
        val wifi = transports.firstOrNull { it.type == com.resqnet.data.model.TransportType.WIFI_DIRECT }
        return NetworkRoute(
            internetAvailable = internet.internetAvailable,
            internetValidated = internet.internetAvailable && internet.validated,
            onlineTransportConfigured = onlineTransportConfigured,
            bluetoothReady = isReady(bluetooth),
            wifiDirectReady = isReady(wifi),
            activePeers = activePeers.coerceAtLeast(0),
            pendingMessages = pendingMessages.coerceAtLeast(0)
        )
    }

    /**
     * A radio counts as ready only in states that can produce a link. A denied permission, a
     * switched-off adapter or a failed channel is not ready, whatever an older status text said.
     */
    private fun isReady(state: TransportState?): Boolean = when (state?.status) {
        TransportStatus.IDLE,
        TransportStatus.SCANNING,
        TransportStatus.CONNECTING,
        TransportStatus.CONNECTED -> state.supported

        else -> false
    }
}

/**
 * Central connectivity coordinator. One place knows whether internet is validated, which offline
 * radios work, how many peers are linked and how much is waiting. The UI reads it instead of
 * drawing its own conclusions, so Home cannot show "online" while the device is offline.
 *
 * Selection is automatic: the mesh engine always uses every available transport, and messages stay
 * in the outbox when none is usable. The user never picks a mode.
 */
@Singleton
class ConnectivityCoordinator @Inject constructor(
    connectivityWatcher: ConnectivityWatcher,
    bluetooth: BluetoothTransport,
    wifi: WifiDirectTransport,
    outboxRepository: OutboxRepository,
    scope: CoroutineScope
) {
    val route: StateFlow<NetworkRoute> = combine(
        connectivityWatcher.state,
        bluetooth.status,
        wifi.status,
        combine(bluetooth.peers, wifi.peers) { b, w -> b.map { it.peerId } + w.map { it.peerId } },
        outboxRepository.observePendingCount()
    ) { internet, bluetoothState, wifiState, peerIds, pending ->
        RoutePlanner.plan(
            internet = internet,
            transports = listOf(bluetoothState, wifiState),
            activePeers = peerIds.distinct().size,
            pendingMessages = pending
        )
    }.stateIn(scope, SharingStarted.Eagerly, NetworkRoute())
}
