package com.resqnet.security

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives used by the mesh protocol.
 *
 * All primitives are standard JCA algorithms available on Android API 24+ and on the JVM, which
 * keeps the whole protocol testable in plain JUnit tests.
 */
object CryptoEngine {

    private const val CURVE = "secp256r1"
    private const val GCM_TAG_BITS = 128
    const val AES_KEY_BYTES = 32
    const val IV_BYTES = 12

    private val random = SecureRandom()

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

    fun sha256(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun generateEcKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(CURVE), random)
        return generator.generateKeyPair()
    }

    fun ecdhSharedSecret(privateKey: PrivateKey, peerPublic: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peerPublic, true)
        return agreement.generateSecret()
    }

    fun decodeEcPublicKey(encoded: ByteArray): PublicKey? = runCatching {
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(encoded))
    }.getOrNull()

    fun sign(privateKey: PrivateKey, data: ByteArray): ByteArray {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey)
        signature.update(data)
        return signature.sign()
    }

    fun verify(publicKey: PublicKey, data: ByteArray, signatureBytes: ByteArray): Boolean = runCatching {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initVerify(publicKey)
        signature.update(data)
        signature.verify(signatureBytes)
    }.getOrDefault(false)

    /** RFC 5869 HKDF-SHA256 extraction + expansion. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))

        val output = ByteArray(length)
        var generated = 0
        var previous = ByteArray(0)
        var counter = 1
        while (generated < length) {
            mac.reset()
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val chunk = minOf(previous.size, length - generated)
            System.arraycopy(previous, 0, output, generated, chunk)
            generated += chunk
            counter++
        }
        return output
    }

    fun aesGcmEncrypt(key: SecretKey, iv: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    fun aesGcmDecrypt(key: SecretKey, iv: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray? =
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext)
        }.getOrNull()

    /** PBKDF2 used for the local PIN. Falls back to SHA-1 on very old providers. */
    fun pbkdf2(passphrase: CharArray, salt: ByteArray, iterations: Int, keyLengthBits: Int): ByteArray {
        val algorithm = runCatching {
            javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            "PBKDF2WithHmacSHA256"
        }.getOrElse {
            javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            "PBKDF2WithHmacSHA1"
        }
        val factory = javax.crypto.SecretKeyFactory.getInstance(algorithm)
        val spec = javax.crypto.spec.PBEKeySpec(passphrase, salt, iterations, keyLengthBits)
        try {
            return factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun secretKey(bytes: ByteArray): SecretKey = SecretKeySpec(bytes, "AES")
}
