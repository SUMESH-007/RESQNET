package com.resqnet.mesh

import com.resqnet.core.B64
import com.resqnet.core.MeshConstants
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.security.CryptoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts mesh payloads with a network-wide content key derived from the network passphrase.
 *
 * Threat model: anyone who knows the passphrase can read the traffic (it is a group key, required
 * because relays must be able to store and forward envelopes they did not originate). Devices that
 * only scan radio traffic without the passphrase cannot read payloads. Per-recipient end-to-end
 * encryption is not possible with untrusted relaying, which is documented as a limitation.
 */
@Singleton
class ContentCrypto @Inject constructor(
    private val prefs: UserPreferences
) {
    private val cache = AtomicReference<Pair<String, SecretKey>?>(null)

    private suspend fun key(): SecretKey {
        val passphrase = prefs.current().networkPassphrase
        cache.get()?.let { (cachedPass, key) -> if (cachedPass == passphrase) return key }
        val salt = CryptoEngine.sha256("RESQNET-CONTENT-SALT-v1".toByteArray())
        val keyBytes = CryptoEngine.pbkdf2(passphrase.toCharArray(), salt, ITERATIONS, 256)
        val key = CryptoEngine.secretKey(keyBytes)
        cache.set(passphrase to key)
        return key
    }

    // PBKDF2 (60k iterations on a low-end phone) must never run on the caller's thread: sendChat is
    // invoked from the UI, so the derivation is moved to the default dispatcher.
    suspend fun encrypt(plaintext: String, aad: ByteArray): String = withContext(Dispatchers.Default) {
        val iv = CryptoEngine.randomBytes(CryptoEngine.IV_BYTES)
        val ciphertext = CryptoEngine.aesGcmEncrypt(key(), iv, plaintext.toByteArray(), aad)
        B64.encode(iv + ciphertext)
    }

    suspend fun decrypt(payloadB64: String, aad: ByteArray): String? =
        withContext(Dispatchers.Default) {
            val raw = B64.decode(payloadB64) ?: return@withContext null
            if (raw.size < CryptoEngine.IV_BYTES + 16) return@withContext null
            val iv = raw.copyOfRange(0, CryptoEngine.IV_BYTES)
            val ciphertext = raw.copyOfRange(CryptoEngine.IV_BYTES, raw.size)
            val plaintext = CryptoEngine.aesGcmDecrypt(key(), iv, ciphertext, aad)
            if (plaintext == null || plaintext.size > MeshConstants.MAX_ENVELOPE_BYTES) return@withContext null
            plaintext.decodeToString()
        }

    fun invalidateCache() = cache.set(null)

    private companion object {
        const val ITERATIONS = 60_000
    }
}
