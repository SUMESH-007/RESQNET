package com.resqnet.security

/**
 * The long-term identity operations the session handshake needs. [DeviceIdentity] implements it with
 * an Android Keystore key on device; unit tests implement it with [SoftwareSigner].
 */
interface SessionIdentity {
    val deviceId: String
    val publicKeyB64: String

    fun sign(data: ByteArray): ByteArray

    fun signB64(data: ByteArray): String

    fun verify(publicKeyB64: String, data: ByteArray, signatureB64: String): Boolean
}
