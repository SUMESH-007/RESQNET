package com.resqnet.mesh

import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import com.resqnet.data.model.UserRole
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

data class TransportState(
    val type: TransportType,
    val status: TransportStatus = TransportStatus.IDLE,
    val detail: String? = null,
    val supported: Boolean = true
) {
    val isConnectedReady: Boolean
        get() = status == TransportStatus.CONNECTED
}

/** A peer with an authenticated, encrypted link established right now. */
data class TransportPeer(
    val peerId: String,
    val displayName: String,
    val role: UserRole,
    val transport: TransportType,
    val linkLabel: String,
    val publicKey: String,
    val connectedAt: Long,
    val lastSeenAt: Long
)

/** A device visible to a transport that may or may not be connected yet. */
data class DiscoveredDevice(
    val id: String,
    val name: String,
    val address: String?,
    val transport: TransportType,
    val isConnected: Boolean = false,
    /** False for devices that cannot be a RESQNET peer (iOS, headsets, controllers, …). */
    val connectable: Boolean = true,
    val detail: String? = null
)

sealed interface TransportEvent {
    data class PeerConnected(val peer: TransportPeer) : TransportEvent
    data class PeerDisconnected(val peerId: String, val transport: TransportType, val reason: String) : TransportEvent
    data class Payload(val peerId: String, val transport: TransportType, val bytes: ByteArray) : TransportEvent {
        override fun equals(other: Any?): Boolean =
            other is Payload && other.peerId == peerId && other.transport == transport && other.bytes.contentEquals(bytes)

        override fun hashCode(): Int = 31 * peerId.hashCode() + bytes.contentHashCode()
    }

    /**
     * A live voice frame from a linked peer. It is not an envelope: voice is never routed, queued,
     * acknowledged or stored, so it cannot leak into the message history.
     */
    data class Voice(val peerId: String, val transport: TransportType, val bytes: ByteArray) : TransportEvent {
        override fun equals(other: Any?): Boolean =
            other is Voice && other.peerId == peerId && other.transport == transport &&
                other.bytes.contentEquals(bytes)

        override fun hashCode(): Int = 31 * peerId.hashCode() + bytes.contentHashCode()
    }

    data class DiscoveryChanged(val transport: TransportType) : TransportEvent
    data class LinkFailed(val transport: TransportType, val detail: String) : TransportEvent
}

/**
 * Transport contract. [BluetoothTransport] and [WifiDirectTransport] implement it, so the mesh
 * routing engine is transport-agnostic and can use whichever link is available.
 */
interface MeshTransport {
    val type: TransportType
    val status: StateFlow<TransportState>
    val peers: StateFlow<List<TransportPeer>>
    val discovered: StateFlow<List<DiscoveredDevice>>

    /**
     * Devices the operating system already knows (Bluetooth bonded list). They are NOT in range by
     * definition, so they are never reported as discovered; the UI lists them separately.
     */
    val paired: StateFlow<List<DiscoveredDevice>>? get() = null

    val events: SharedFlow<TransportEvent>

    suspend fun start()

    suspend fun stop()

    suspend fun startDiscovery(): Boolean

    suspend fun connect(device: DiscoveredDevice): Boolean

    suspend fun disconnect(peerId: String)

    suspend fun send(peerId: String, payload: ByteArray): Boolean

    /**
     * Sends one live voice frame over an existing link. Returns false when there is no link, so the
     * caller can report "not connected" instead of pretending the audio was transmitted.
     */
    suspend fun sendVoice(peerId: String, bytes: ByteArray): Boolean = false

    fun isRunning(): Boolean
}
