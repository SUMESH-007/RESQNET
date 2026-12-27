package com.resqnet.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoEngineTest {

    @Test
    fun `ecdsa signatures verify only for the signed transcript`() {
        val pair = CryptoEngine.generateEcKeyPair()
        val data = "resqnet-transcript".toByteArray()
        val signature = CryptoEngine.sign(pair.private, data)

        assertTrue(CryptoEngine.verify(pair.public, data, signature))
        assertFalse(CryptoEngine.verify(pair.public, "other-transcript".toByteArray(), signature))
    }

    @Test
    fun `ecdsa signature from another key is rejected`() {
        val alice = CryptoEngine.generateEcKeyPair()
        val mallory = CryptoEngine.generateEcKeyPair()
        val data = "hello".toByteArray()
        val signature = CryptoEngine.sign(mallory.private, data)
        assertFalse(CryptoEngine.verify(alice.public, data, signature))
    }

    @Test
    fun `ecdh produces the same secret on both sides`() {
        val alice = CryptoEngine.generateEcKeyPair()
        val bob = CryptoEngine.generateEcKeyPair()
        val aliceSecret = CryptoEngine.ecdhSharedSecret(alice.private, bob.public)
        val bobSecret = CryptoEngine.ecdhSharedSecret(bob.private, alice.public)
        assertArrayEquals(aliceSecret, bobSecret)
    }

    @Test
    fun `hkdf is deterministic and length exact`() {
        val ikm = ByteArray(32) { it.toByte() }
        val salt = ByteArray(32) { (it * 3).toByte() }
        val first = CryptoEngine.hkdf(ikm, salt, "info".toByteArray(), 32)
        val second = CryptoEngine.hkdf(ikm, salt, "info".toByteArray(), 32)
        assertArrayEquals(first, second)
        assertEquals(32, first.size)

        val long = CryptoEngine.hkdf(ikm, salt, "info".toByteArray(), 64)
        assertEquals(64, long.size)
        // Expansion must not simply repeat the first block.
        assertFalse(first.contentEquals(long.copyOfRange(32, 64)))
    }

    @Test
    fun `hkdf output depends on salt and info`() {
        val ikm = ByteArray(32) { 7 }
        val a = CryptoEngine.hkdf(ikm, ByteArray(32) { 1 }, "A".toByteArray(), 32)
        val b = CryptoEngine.hkdf(ikm, ByteArray(32) { 2 }, "A".toByteArray(), 32)
        val c = CryptoEngine.hkdf(ikm, ByteArray(32) { 1 }, "B".toByteArray(), 32)
        assertFalse(a.contentEquals(b))
        assertFalse(a.contentEquals(c))
    }

    @Test
    fun `aes gcm round trips and rejects tampering`() {
        val key = CryptoEngine.secretKey(CryptoEngine.randomBytes(CryptoEngine.AES_KEY_BYTES))
        val iv = CryptoEngine.randomBytes(CryptoEngine.IV_BYTES)
        val aad = "RESQNET-DATA-v1".toByteArray()
        val plaintext = "SOS: trapped on the second floor".toByteArray()

        val ciphertext = CryptoEngine.aesGcmEncrypt(key, iv, plaintext, aad)
        assertFalse(ciphertext.contentEquals(plaintext))
        assertArrayEquals(plaintext, CryptoEngine.aesGcmDecrypt(key, iv, ciphertext, aad))

        val tampered = ciphertext.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0x01).toByte()
        assertNull(CryptoEngine.aesGcmDecrypt(key, iv, tampered, aad))

        assertNull(CryptoEngine.aesGcmDecrypt(key, iv, ciphertext, "other-aad".toByteArray()))
    }

    @Test
    fun `wrong key cannot decrypt`() {
        val iv = CryptoEngine.randomBytes(CryptoEngine.IV_BYTES)
        val key = CryptoEngine.secretKey(CryptoEngine.randomBytes(CryptoEngine.AES_KEY_BYTES))
        val other = CryptoEngine.secretKey(CryptoEngine.randomBytes(CryptoEngine.AES_KEY_BYTES))
        val ciphertext = CryptoEngine.aesGcmEncrypt(key, iv, "secret".toByteArray(), ByteArray(0))
        assertNull(CryptoEngine.aesGcmDecrypt(other, iv, ciphertext, ByteArray(0)))
    }

    @Test
    fun `pins hash with pbkdf2 and compares in constant time`() {
        val salt = CryptoEngine.randomBytes(16)
        val first = CryptoEngine.pbkdf2("1234".toCharArray(), salt, 1_000, 256)
        val second = CryptoEngine.pbkdf2("1234".toCharArray(), salt, 1_000, 256)
        val different = CryptoEngine.pbkdf2("4321".toCharArray(), salt, 1_000, 256)

        assertEquals(32, first.size)
        assertTrue(CryptoEngine.constantTimeEquals(first, second))
        assertFalse(CryptoEngine.constantTimeEquals(first, different))
    }

    @Test
    fun `decoded public key matches the generated key`() {
        val pair = CryptoEngine.generateEcKeyPair()
        val decoded = CryptoEngine.decodeEcPublicKey(pair.public.encoded)
        assertNotNull(decoded)
        val signature = CryptoEngine.sign(pair.private, "x".toByteArray())
        assertTrue(CryptoEngine.verify(decoded!!, "x".toByteArray(), signature))
    }
}
