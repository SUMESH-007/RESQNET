package com.resqnet.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/** Long-term device signing key abstraction so the protocol can be unit-tested off-device. */
interface IdentitySigner {
    fun sign(data: ByteArray): ByteArray
    fun publicKeyEncoded(): ByteArray
    fun verify(data: ByteArray, signature: ByteArray): Boolean
}

/** Pure-JVM signer used by unit tests and as a fallback when the Keystore is unavailable. */
class SoftwareSigner(private val keyPair: KeyPair = CryptoEngine.generateEcKeyPair()) : IdentitySigner {
    override fun sign(data: ByteArray): ByteArray =
        CryptoEngine.sign(keyPair.private as java.security.interfaces.ECPrivateKey, data)

    override fun publicKeyEncoded(): ByteArray = keyPair.public.encoded

    override fun verify(data: ByteArray, signature: ByteArray): Boolean =
        CryptoEngine.verify(keyPair.public, data, signature)
}

/**
 * Hardware-backed ECDSA P-256 signing key.
 *
 * The private key never leaves the Android Keystore: the application can only ask the Keystore to
 * sign a transcript. This protects the long-term device identity even if app storage is copied.
 */
class KeystoreSigner(private val alias: String) : IdentitySigner {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    init {
        if (!keyStore.containsAlias(alias)) {
            generateKey()
        }
    }

    private fun generateKey() {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
            .build()

        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        generator.initialize(builder)
        generator.generateKeyPair()
    }

    private fun privateKey(): PrivateKey? = keyStore.getKey(alias, null) as? PrivateKey

    private fun publicKey(): PublicKey? = keyStore.getCertificate(alias)?.publicKey

    override fun sign(data: ByteArray): ByteArray {
        val key = privateKey() ?: throw IllegalStateException("Identity key is missing")
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(key)
        signature.update(data)
        return signature.sign()
    }

    override fun publicKeyEncoded(): ByteArray =
        publicKey()?.encoded ?: throw IllegalStateException("Identity public key is missing")

    override fun verify(data: ByteArray, signature: ByteArray): Boolean = runCatching {
        val key = publicKey() ?: return false
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(key)
        verifier.update(data)
        verifier.verify(signature)
    }.getOrDefault(false)

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val IDENTITY_ALIAS = "resqnet_device_identity_v1"
    }
}
