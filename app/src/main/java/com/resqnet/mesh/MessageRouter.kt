package com.resqnet.mesh

import com.resqnet.core.MeshConstants
import com.resqnet.data.model.MessageType
import javax.inject.Inject
import javax.inject.Singleton

data class PeerEndpoint(
    val peerId: String,
    val transport: com.resqnet.data.model.TransportType
)

/**
 * Rules for an envelope this device has already seen.
 *
 * A sender repeats an envelope until an acknowledgement arrives. A duplicate is therefore usually
 * a lost acknowledgement, not a new message: it must be answered again, but never stored or
 * relayed a second time. Acknowledgements are never acknowledged.
 */
object AcknowledgementRules {
    fun shouldReacknowledge(
        isDuplicate: Boolean,
        kind: String,
        addressedToMe: Boolean
    ): Boolean = isDuplicate && addressedToMe && kind != MessageType.ACKNOWLEDGEMENT.name
}

/**
 * Application-level flooding router with duplicate suppression, hop limits and path tracking.
 *
 * RESQNET deliberately uses controlled flooding rather than a distance-vector protocol: with a
 * handful of disaster-area devices it delivers reliably without any global topology knowledge, and
 * the TTL plus the duplicate cache bound the traffic. Limitations of this approach (bandwidth grow
 * with density, no quality-of-route awareness) are documented in DEVELOPMENT_STATUS.md.
 */
@Singleton
class MessageRouter @Inject constructor() {

    /** Peers a relayed envelope should be handed to, excluding the sender and already visited nodes. */
    fun forwardTargets(
        envelope: MeshEnvelope,
        peers: List<PeerEndpoint>,
        excludePeerId: String? = null,
        myDeviceId: String? = null
    ): List<PeerEndpoint> {
        if (envelope.ttl <= 0) return emptyList()
        val visited = envelope.path.toSet()
        return peers
            .distinctBy { it.peerId }
            .filter { endpoint ->
                endpoint.peerId != excludePeerId &&
                    endpoint.peerId != myDeviceId &&
                    endpoint.peerId != envelope.originId &&
                    !visited.contains(endpoint.peerId)
            }
    }

    fun isAddressedToMe(envelope: MeshEnvelope, myDeviceId: String): Boolean =
        envelope.destinationId == myDeviceId || envelope.destinationId == MeshConstants.BROADCAST_DESTINATION

    fun isExpired(envelope: MeshEnvelope, now: Long = System.currentTimeMillis()): Boolean =
        envelope.expiresAt <= now

    /** Structural validation for anything arriving off the wire. */
    fun isValid(envelope: MeshEnvelope, myDeviceId: String, now: Long = System.currentTimeMillis()): Boolean {
        if (envelope.protocolVersion != MeshConstants.PROTOCOL_VERSION) return false
        if (envelope.id.isBlank() || envelope.id.length > 80) return false
        if (envelope.originId.isBlank() || envelope.originId == myDeviceId) return false
        if (envelope.kind.isBlank()) return false
        if (envelope.ttl < 0 || envelope.ttl > MeshConstants.MAX_TTL) return false
        if (envelope.hopCount < 0 || envelope.hopCount > MeshConstants.MAX_TTL + 2) return false
        if (envelope.createdAt <= 0 || envelope.expiresAt <= envelope.createdAt) return false
        if (envelope.expiresAt <= now) return false
        if (envelope.path.size > MeshConstants.MAX_TTL) return false
        if (envelope.path.contains(myDeviceId)) return false
        if (envelope.payload.isBlank() || envelope.payload.length > MeshConstants.MAX_ENVELOPE_BYTES) return false
        if (envelope.signature.isBlank()) return false
        return true
    }

    fun canForward(envelope: MeshEnvelope, autoForward: Boolean): Boolean =
        autoForward && envelope.ttl > 1 && envelope.path.size < MeshConstants.MAX_TTL

    /** Produces the envelope as it should leave this device. */
    fun nextHop(envelope: MeshEnvelope, myDeviceId: String): MeshEnvelope = envelope.copy(
        ttl = envelope.ttl - 1,
        hopCount = envelope.hopCount + 1,
        path = (envelope.path + myDeviceId).takeLast(MeshConstants.MAX_TTL)
    )
}
