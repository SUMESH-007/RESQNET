package com.resqnet.security

import com.resqnet.core.B64
import com.resqnet.core.ByteCodec
import com.resqnet.core.MeshConstants
import com.resqnet.data.model.UserRole
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.PublicKey
import javax.crypto.SecretKey

/** Local profile data that is announced to peers during the handshake. */
data class LocalProfile(
    val displayName: String,
    val role: UserRole
)

data class SecureSessionInfo(
    val peerDeviceId: String,
    val peerDisplayName: String,
    val peerRole: UserRole,
    val peerPublicKey: String,
    val sessionId: String
)

/**
 * Authenticated, encrypted link between two RESQNET devices.
 *
 * Handshake (TOFU model):
 * 1. Both sides generate an ephemeral P-256 key pair and a 32-byte nonce.
 * 2. Each HELLO payload is signed with the sender's long-term Keystore key, so a relay cannot
 *    impersonate an identity it does not own. The signer's public key travels in the message.
 * 3. [pinVerifier] checks the signer key against the pinned key for that device id (first use
 *    pins it). A changed key aborts the handshake, which defeats simple impersonation.
 * 4. X25519-style ECDH (P-256) + HKDF-SHA256 derive a per-session AES-256-GCM key.
 * 5. Every data frame carries a strictly increasing counter used as AAD, which rejects replayed
 *    and reordered frames.
 *
 * Known limitation: there is no certificate authority, so a device that has never been seen
 * before is trusted on first use. This is documented in SECURITY.md.
 */
class SecureSession(
    private val codec: FrameCodec,
    private val identity: SessionIdentity,
    private val localProfile: () -> LocalProfile,
    private val pinVerifier: (deviceId: String, publicKeyB64: String) -> Boolean = { _, _ -> true },
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var sessionKey: SecretKey? = null
    private var sendCounter = 0L
    private var receiveCounter = 0L

    var info: SecureSessionInfo? = null
        private set

    /** Blocking handshake; call from an IO dispatcher. Returns null when authentication fails. */
    fun handshake(asInitiator: Boolean): SecureSessionInfo? = runCatching {
        val ephemeral = CryptoEngine.generateEcKeyPair()
        val nonce = CryptoEngine.randomBytes(32)

        if (asInitiator) {
            val hello = buildHello(ephemeral, nonce, peerNonce = null)
            codec.write(FrameType.HELLO, json.encodeToString(HelloWire.serializer(), hello).encodeToByteArray())
            val frame = codec.read() ?: return null
            if (frame.type != FrameType.HELLO_ACK) return null
            val ack = json.decodeFromString<HelloWire>(frame.payload.decodeToString())
            if (!validatePeerHello(ack, expectedPeerNonce = B64.encode(nonce))) return null
            establishKey(ephemeral.private, ack, initiatorNonce = nonce, responderNonce = B64.decode(ack.nonce)!!)
            info = buildInfo(ack)
        } else {
            val frame = codec.read() ?: return null
            if (frame.type != FrameType.HELLO) return null
            val hello = json.decodeFromString<HelloWire>(frame.payload.decodeToString())
            if (!validatePeerHello(hello, expectedPeerNonce = null)) return null

            val ack = buildHello(ephemeral, nonce, peerNonce = hello.nonce)
            codec.write(FrameType.HELLO_ACK, json.encodeToString(HelloWire.serializer(), ack).encodeToByteArray())
            establishKey(ephemeral.private, hello, initiatorNonce = B64.decode(hello.nonce)!!, responderNonce = nonce)
            info = buildInfo(hello)
        }
        info
    }.getOrElse { null }

    private fun buildHello(
        ephemeral: java.security.KeyPair,
        nonce: ByteArray,
        peerNonce: String?
    ): HelloWire {
        val profile = localProfile()
        val timestamp = clock()
        val unsigned = HelloWire(
            protocolVersion = MeshConstants.PROTOCOL_VERSION,
            deviceId = identity.deviceId,
            displayName = profile.displayName.take(48),
            role = profile.role.name,
            publicKey = identity.publicKeyB64,
            ephemeralKey = B64.encode(ephemeral.public.encoded),
            nonce = B64.encode(nonce),
            timestamp = timestamp,
            peerNonce = peerNonce,
            signature = ""
        )
        val signature = identity.signB64(unsigned.canonical().toByteArray())
        return unsigned.copy(signature = signature)
    }

    private fun validatePeerHello(hello: HelloWire, expectedPeerNonce: String?): Boolean {
        if (hello.protocolVersion != MeshConstants.PROTOCOL_VERSION) return false
        if (hello.deviceId.isBlank() || hello.deviceId.length > 64) return false
        if (hello.deviceId == identity.deviceId) return false
        if (expectedPeerNonce != null && hello.peerNonce != expectedPeerNonce) return false
        val timestampSkew = kotlin.math.abs(clock() - hello.timestamp)
        if (timestampSkew > MAX_CLOCK_SKEW_MS) return false

        val publicKeyBytes = B64.decode(hello.publicKey) ?: return false
        val peerPublicKey: PublicKey = CryptoEngine.decodeEcPublicKey(publicKeyBytes) ?: return false
        val signatureBytes = B64.decode(hello.signature) ?: return false
        if (!CryptoEngine.verify(peerPublicKey, hello.canonical().toByteArray(), signatureBytes)) return false
        return pinVerifier(hello.deviceId, hello.publicKey)
    }

    private fun establishKey(
        privateEphemeral: java.security.PrivateKey,
        peerHello: HelloWire,
        initiatorNonce: ByteArray,
        responderNonce: ByteArray
    ) {
        val peerEphemeralBytes = B64.decode(peerHello.ephemeralKey) ?: error("Bad ephemeral key")
        val peerEphemeral = CryptoEngine.decodeEcPublicKey(peerEphemeralBytes) ?: error("Bad ephemeral key")
        val shared = CryptoEngine.ecdhSharedSecret(privateEphemeral, peerEphemeral)
        val salt = CryptoEngine.sha256(initiatorNonce + responderNonce)
        val keyBytes = CryptoEngine.hkdf(
            ikm = shared,
            salt = salt,
            info = SESSION_INFO,
            length = CryptoEngine.AES_KEY_BYTES
        )
        sessionKey = CryptoEngine.secretKey(keyBytes)
    }

    private fun buildInfo(peerHello: HelloWire): SecureSessionInfo {
        val sessionMaterial = B64.encode(CryptoEngine.sha256(peerHello.ephemeralKey.toByteArray())).take(24)
        return SecureSessionInfo(
            peerDeviceId = peerHello.deviceId,
            peerDisplayName = peerHello.displayName.ifBlank { "RESQNET device" },
            peerRole = UserRole.fromWire(peerHello.role),
            peerPublicKey = peerHello.publicKey,
            sessionId = sessionMaterial
        )
    }

    /** Encrypts a payload for the wire: `counter(8) | iv(12) | ciphertext+tag`. */
    fun seal(plaintext: ByteArray): ByteArray {
        val key = sessionKey ?: error("Handshake not completed")
        val counter = ++sendCounter
        val counterBytes = ByteCodec.longToBytes(counter)
        val iv = CryptoEngine.randomBytes(CryptoEngine.IV_BYTES)
        val ciphertext = CryptoEngine.aesGcmEncrypt(key, iv, plaintext, aad(counterBytes))
        return counterBytes + iv + ciphertext
    }

    fun open(frame: ByteArray): ByteArray? {
        val key = sessionKey ?: return null
        if (frame.size < 8 + CryptoEngine.IV_BYTES + 16) return null
        val counterBytes = frame.copyOfRange(0, 8)
        val counter = ByteCodec.bytesToLong(counterBytes)
        if (counter <= receiveCounter) return null
        val iv = frame.copyOfRange(8, 8 + CryptoEngine.IV_BYTES)
        val ciphertext = frame.copyOfRange(8 + CryptoEngine.IV_BYTES, frame.size)
        val plaintext = CryptoEngine.aesGcmDecrypt(key, iv, ciphertext, aad(counterBytes)) ?: return null
        receiveCounter = counter
        return plaintext
    }

    private fun aad(counterBytes: ByteArray): ByteArray = DATA_AAD + counterBytes

    @Serializable
    private data class HelloWire(
        val protocolVersion: Int,
        val deviceId: String,
        val displayName: String,
        val role: String,
        val publicKey: String,
        val ephemeralKey: String,
        val nonce: String,
        val timestamp: Long,
        val peerNonce: String? = null,
        val signature: String = ""
    ) {
        fun canonical(): String = buildString {
            append("RESQNET-HS1")
            append('|').append(protocolVersion)
            append('|').append(deviceId)
            append('|').append(displayName)
            append('|').append(role)
            append('|').append(publicKey)
            append('|').append(ephemeralKey)
            append('|').append(nonce)
            append('|').append(timestamp)
            append('|').append(peerNonce ?: "")
        }
    }

    private companion object {
        const val MAX_CLOCK_SKEW_MS = 10 * 60 * 1000L
        val SESSION_INFO = "RESQNET-SESSION-v1".toByteArray()
        val DATA_AAD = "RESQNET-DATA-v1".toByteArray()
    }
}
