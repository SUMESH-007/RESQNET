package com.resqnet.mesh

import com.resqnet.core.MeshConstants
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A routable mesh message.
 *
 * The envelope is split into:
 * - immutable, signed metadata (`id`, `originId`, destination, kind, timestamps, payload)
 * - mutable routing metadata (`ttl`, `hopCount`, `path`) which relays must be able to modify
 *
 * The payload is AES-256-GCM encrypted with the mesh content key, and the immutable metadata plus
 * the encrypted payload is signed with the origin device's long-term ECDSA key. A relay can verify
 * authenticity and freshness but cannot read or forge the content without the network passphrase.
 */
@Serializable
data class MeshEnvelope(
    val protocolVersion: Int = MeshConstants.PROTOCOL_VERSION,
    val id: String,
    val originId: String,
    val originName: String,
    val originRole: String,
    val originPublicKey: String,
    val destinationId: String,
    val kind: String,
    val refId: String,
    val createdAt: Long,
    val expiresAt: Long,
    val priority: String,
    val ttl: Int,
    val hopCount: Int = 0,
    val path: List<String> = emptyList(),
    val payload: String,
    val signature: String = ""
) {
    /** Fields covered by the origin signature (routing metadata excluded by design). */
    fun signedCanonical(): String = buildString {
        append("RESQNET-ENV1")
        append('|').append(protocolVersion)
        append('|').append(id)
        append('|').append(originId)
        append('|').append(originName)
        append('|').append(originRole)
        append('|').append(originPublicKey)
        append('|').append(destinationId)
        append('|').append(kind)
        append('|').append(refId)
        append('|').append(createdAt)
        append('|').append(expiresAt)
        append('|').append(priority)
        append('|').append(payload)
    }
}

@Serializable
data class ChatPayload(
    val text: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Accuracy of [latitude]/[longitude] in metres, when the fix reported one. */
    val accuracyMeters: Float? = null,
    /** Wall-clock time of the GPS fix, not of the message. */
    val locationTimestamp: Long? = null,
    /** True when the sender could only attach an old fix; receivers must label it as stale. */
    val locationIsStale: Boolean = false,
    /**
     * Optional rescue-coordination instruction carried alongside the human-readable text.
     *
     * Rescue updates travel on the existing signed, encrypted chat envelope so that v1 peers stay
     * wire-compatible; the text is what the user reads, and the control is what lets the receiving
     * device update its own SOS record and assignment history. Older peers ignore the field.
     */
    val control: RescueControlPayload? = null,
    /**
     * True when this chat is an automatic live-location update. Receivers then use it to move that
     * device's live marker instead of showing an ordinary chat bubble. Older peers ignore it.
     */
    val liveLocation: Boolean = false,
    /**
     * Counter of the sender's live updates. Receivers reject a duplicate or lower value, so a late
     * update that travelled a longer path cannot move a marker backwards.
     */
    val locationSequence: Long? = null
)

/**
 * Signed cancellation of an SOS alert.
 *
 * It travels in its own envelope kind (`SOS_CANCELLATION`) so that it does not depend on the rescue
 * role model: only the device that raised the alert may cancel it, which the receiver checks against
 * [cancelledBy] *and* the verified envelope origin.
 */
@Serializable
data class SosCancellationPayload(
    val sosId: String,
    val cancelledBy: String,
    val cancelledByName: String,
    val reason: String? = null,
    val cancelledAt: Long
)

/**
 * Machine-readable rescue state change. Applied only by the device that raised the alert (or by the
 * volunteer named in [targetId]) after the envelope signature has been verified.
 */
@Serializable
data class RescueControlPayload(
    val sosId: String,
    val action: String,
    val actorName: String,
    val actorRole: String,
    val status: String? = null,
    val targetId: String? = null,
    val targetName: String? = null,
    val note: String? = null
) {
    companion object {
        const val ACKNOWLEDGED = "ACKNOWLEDGED"
        const val ASSIGNED = "ASSIGNED"
        const val STATUS = "STATUS"
        const val NOTE = "NOTE"
    }
}

/**
 * Structured emergency location packet carried in a signed, encrypted SOS envelope.
 *
 * The first six fields are the original payload; every field added for the emergency location
 * packet has a default, so older peers decode it unchanged and newer peers accept old payloads.
 * All values are optional: a value that was not reported stays null and is shown as unavailable.
 */
@Serializable
data class SosPayload(
    val category: String,
    val description: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val locationTimestamp: Long? = null,
    val locationIsStale: Boolean = false,
    /** Version of the emergency location packet. */
    val packetVersion: Int = 1,
    /** Emergency id: the same value as the envelope refId (the reporter's alert id). */
    val emergencyId: String? = null,
    /** Sender / device id of the device that raised the emergency. */
    val senderId: String? = null,
    /** Position update counter. A higher value is newer; the first SOS packet uses 0. */
    val sequence: Long = 0L,
    val altitudeMeters: Double? = null,
    val verticalAccuracyMeters: Float? = null,
    val speedMps: Float? = null,
    val bearingDegrees: Float? = null,
    /** Battery percentage at the time the packet was created, 0..100. */
    val batteryPercent: Int? = null,
    /** False when the sender's device had no usable location signal; the coordinates are last known. */
    val gpsAvailable: Boolean? = null,
    /** Age of the fix in milliseconds when the packet was created. */
    val locationAgeMs: Long? = null
)

@Serializable
data class BroadcastPayload(
    val category: String,
    val content: String,
    val priority: String,
    val expiresAt: Long
)

@Serializable
data class SafetyPayload(
    val status: String,
    val note: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

@Serializable
data class AckPayload(
    val acknowledgedBy: String,
    val acknowledgedAt: Long
)

/** JSON codec for envelopes. Unknown fields are ignored so newer peers stay compatible. */
class MeshEnvelopeCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = false
    }

    fun encode(envelope: MeshEnvelope): ByteArray =
        json.encodeToString(MeshEnvelope.serializer(), envelope).toByteArray()

    fun decode(bytes: ByteArray): MeshEnvelope? {
        if (bytes.size > MeshConstants.MAX_ENVELOPE_BYTES) return null
        return runCatching {
            json.decodeFromString(MeshEnvelope.serializer(), bytes.decodeToString())
        }.getOrNull()
    }

    fun encodeChat(payload: ChatPayload): String =
        json.encodeToString(ChatPayload.serializer(), payload)

    fun encodeSos(payload: SosPayload): String =
        json.encodeToString(SosPayload.serializer(), payload)

    fun encodeBroadcast(payload: BroadcastPayload): String =
        json.encodeToString(BroadcastPayload.serializer(), payload)

    fun encodeSafety(payload: SafetyPayload): String =
        json.encodeToString(SafetyPayload.serializer(), payload)

    fun encodeAck(payload: AckPayload): String =
        json.encodeToString(AckPayload.serializer(), payload)

    fun encodeSosCancellation(payload: SosCancellationPayload): String =
        json.encodeToString(SosCancellationPayload.serializer(), payload)

    fun decodeChat(jsonText: String): ChatPayload? =
        runCatching { json.decodeFromString(ChatPayload.serializer(), jsonText) }.getOrNull()

    fun decodeSos(jsonText: String): SosPayload? =
        runCatching { json.decodeFromString(SosPayload.serializer(), jsonText) }.getOrNull()

    fun decodeBroadcast(jsonText: String): BroadcastPayload? =
        runCatching { json.decodeFromString(BroadcastPayload.serializer(), jsonText) }.getOrNull()

    fun decodeSafety(jsonText: String): SafetyPayload? =
        runCatching { json.decodeFromString(SafetyPayload.serializer(), jsonText) }.getOrNull()

    fun decodeAck(jsonText: String): AckPayload? =
        runCatching { json.decodeFromString(AckPayload.serializer(), jsonText) }.getOrNull()

    fun decodeSosCancellation(jsonText: String): SosCancellationPayload? =
        runCatching { json.decodeFromString(SosCancellationPayload.serializer(), jsonText) }.getOrNull()
}
