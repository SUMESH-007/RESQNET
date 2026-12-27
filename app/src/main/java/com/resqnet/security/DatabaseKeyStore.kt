package com.resqnet.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Key material for the SQLCipher database file.
 *
 * SQLCipher needs a passphrase, and a passphrase that is derived from something predictable is only
 * as strong as that something. So this stores 32 random bytes, generated once per installation,
 * wrapped (AES-256-GCM) with a non-exportable Android Keystore key. The stored value is ciphertext:
 * copying the app's `shared_prefs` directory does not reveal the database key, and the private key
 * never leaves the Keystore.
 *
 * What this protects against: offline extraction of the database file or of app storage while the
 * device is locked/at rest. What it does not protect against: code running as this app on an
 * unlocked device, because such code can ask the Keystore to unwrap the key. The threat model is
 * documented in SECURITY.md.
 *
 * The SQLCipher passphrase is the Base64 of the random key, not the raw bytes: SQLCipher takes a
 * passphrase and runs its own KDF over it, so the encoded form keeps the same 256 bits of entropy
 * while avoiding NUL bytes and invalid UTF-8 in a value that crosses a JNI string boundary.
 */
class DatabaseKeyStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance(KEYSTORE).apply { load(null) }
    }

    /**
     * Passphrase bytes for SQLCipher, creating and wrapping a new random key on first use.
     *
     * Returns null when the Keystore cannot be used (no secure lock screen on some devices, a
     * corrupted provider, or a Keystore key that was invalidated). Callers must then fall back to an
     * unencrypted database rather than discarding data: a database that cannot be decrypted is a
     * data-loss event, not something to "repair" by deleting it.
     */
    fun passphraseOrNull(): ByteArray? = runCatching {
        val key = loadWrappedKey() ?: createAndWrapKey()
        passphraseOf(key)
    }.onFailure {
        Log.w(TAG, "Database key unavailable: ${it.javaClass.simpleName}")
    }.getOrNull()

    /** True when a wrapped key exists, i.e. a database may already be encrypted with it. */
    fun hasStoredKey(): Boolean = prefs.contains(KEY_WRAPPED)

    /** Drops the wrapped key. Only for a deliberate "erase everything" flow, never for recovery. */
    fun forgetKey() {
        prefs.edit().remove(KEY_WRAPPED).apply()
    }

    /** Ciphertext of the wrapped key, for diagnostics and tests. Never the key itself. */
    fun wrappedKeyForDiagnostics(): String? = prefs.getString(KEY_WRAPPED, null)

    private fun passphraseOf(rawKey: ByteArray): ByteArray =
        Base64.encodeToString(rawKey, Base64.NO_WRAP).toByteArray(Charsets.US_ASCII)

    private fun createAndWrapKey(): ByteArray {
        val rawKey = CryptoEngine.randomBytes(KEY_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val wrapped = cipher.iv + cipher.doFinal(rawKey)
        prefs.edit()
            .putString(KEY_WRAPPED, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .apply()
        return rawKey
    }

    private fun loadWrappedKey(): ByteArray? {
        val stored = prefs.getString(KEY_WRAPPED, null) ?: return null
        val wrapped = Base64.decode(stored, Base64.NO_WRAP)
        if (wrapped.size <= IV_BYTES) error("Wrapped database key is truncated")
        val iv = wrapped.copyOfRange(0, IV_BYTES)
        val ciphertext = wrapped.copyOfRange(IV_BYTES, wrapped.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun wrappingKey(): SecretKey {
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // Deliberately not tied to user authentication: the mesh service must open the
                // database while the screen is off to receive an SOS.
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "DatabaseKeyStore"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "resqnet_database_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFS_NAME = "resqnet_database_key"
        const val KEY_WRAPPED = "wrapped_database_key_v1"
        const val KEY_BYTES = 32
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
