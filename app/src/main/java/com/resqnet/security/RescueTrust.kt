package com.resqnet.security

import com.resqnet.core.B64
import com.resqnet.core.ByteCodec
import com.resqnet.data.database.entity.RescueTrustEntity
import com.resqnet.data.model.UserRole

/**
 * Short, human-comparable fingerprint of a device signing key.
 *
 * It is derived from the key itself and has no relation to a hardware serial, so two users can read
 * the same string to each other on a call and confirm they are pinning the same device.
 */
object TrustFingerprint {

    fun of(publicKeyB64: String?): String {
        val bytes = publicKeyB64?.let { B64.decode(it) } ?: return "unknown"
        val hex = ByteCodec.toHex(CryptoEngine.sha256(bytes)).take(16).uppercase()
        return hex.chunked(4).joinToString("-")
    }
}

/**
 * Rescue authority rules (prototype trust model).
 *
 * A remote rescue instruction is accepted only when all of these hold:
 *  - the claimed role is volunteer or coordinator,
 *  - the actor's device has an enrolled trust record on this device,
 *  - that record is not revoked,
 *  - the record pins exactly the public key that signed the envelope.
 *
 * There is no external authority: the record is created by the local user after an out-of-band
 * fingerprint comparison. The UI labels the model accordingly.
 */
object RescueAuthorization {

    fun mayChangeRescue(
        actorRole: UserRole,
        actorPublicKey: String,
        trust: RescueTrustEntity?
    ): Boolean {
        if (!actorRole.canCoordinateRescue) return false
        val record = trust ?: return false
        if (record.revokedAt != null) return false
        return record.publicKey == actorPublicKey
    }

    /** Local actions are authorised by the local profile role; no remote claim is involved. */
    fun mayChangeRescueLocally(role: UserRole): Boolean = role.canCoordinateRescue
}

/**
 * A cancellation is only valid when the signed envelope, the payload's claimed sender and the alert
 * row all name the same reporter device. This is what stops a third device from cancelling somebody
 * else's emergency.
 */
object SosCancellationRules {

    fun isAuthenticReporter(
        alertSenderId: String,
        envelopeOriginId: String,
        payloadCancelledBy: String
    ): Boolean =
        alertSenderId.isNotBlank() &&
            alertSenderId == envelopeOriginId &&
            payloadCancelledBy == envelopeOriginId
}
