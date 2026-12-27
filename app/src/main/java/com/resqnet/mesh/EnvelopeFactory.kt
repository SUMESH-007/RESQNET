package com.resqnet.mesh

import com.resqnet.core.B64
import com.resqnet.data.model.MessageType
import com.resqnet.data.model.Priority
import com.resqnet.data.model.UserRole
import com.resqnet.security.DeviceIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class DecodedEnvelope(
    val envelope: MeshEnvelope,
    val kind: MessageType,
    val priority: Priority,
    val payloadJson: String
)

/** Creates envelopes for this device and authenticates/decrypts inbound ones. */
@Singleton
class EnvelopeFactory @Inject constructor(
    private val identity: DeviceIdentity,
    private val contentCrypto: ContentCrypto
) {
    // Keystore signing is a Binder round trip and must not happen on the main thread, because
    // sendChat/publishSos are called directly from ViewModels.
    suspend fun create(
        id: String,
        kind: MessageType,
        destinationId: String,
        refId: String,
        ttl: Int,
        expiresAt: Long,
        priority: Priority,
        originName: String,
        originRole: UserRole,
        payloadJson: String
    ): MeshEnvelope = withContext(Dispatchers.Default) {
        val aad = id.toByteArray()
        val encrypted = contentCrypto.encrypt(payloadJson, aad)
        val unsigned = MeshEnvelope(
            id = id,
            originId = identity.deviceId,
            originName = originName.take(48),
            originRole = originRole.name,
            originPublicKey = identity.publicKeyB64,
            destinationId = destinationId,
            kind = kind.name,
            refId = refId,
            createdAt = System.currentTimeMillis(),
            expiresAt = expiresAt,
            priority = priority.name,
            ttl = ttl,
            payload = encrypted
        )
        val signature = identity.signB64(unsigned.signedCanonical().toByteArray())
        unsigned.copy(signature = signature)
    }

    /** Verifies origin authenticity and decrypts the payload. Returns null for anything invalid. */
    suspend fun open(envelope: MeshEnvelope): DecodedEnvelope? = withContext(Dispatchers.Default) {
        val signedBytes = envelope.signedCanonical().toByteArray()
        if (!identity.verify(envelope.originPublicKey, signedBytes, envelope.signature)) {
            return@withContext null
        }
        val payloadJson = contentCrypto.decrypt(envelope.payload, envelope.id.toByteArray())
            ?: return@withContext null
        val kind = MessageType.entries.firstOrNull { it.name == envelope.kind } ?: return@withContext null
        val priority = Priority.entries.firstOrNull { it.name == envelope.priority } ?: Priority.MEDIUM
        DecodedEnvelope(envelope = envelope, kind = kind, priority = priority, payloadJson = payloadJson)
    }

    /** Public key of this device in the encoding used on the wire. */
    fun localPublicKey(): String = identity.publicKeyB64

    fun localDeviceId(): String = identity.deviceId

    fun encodePublicKey(bytes: ByteArray): String = B64.encode(bytes)
}
