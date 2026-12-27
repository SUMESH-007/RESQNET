package com.resqnet.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.resqnet.core.B64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts small sensitive strings (emergency contact details) at rest with an AES-256-GCM key
 * held in the Android Keystore. Stored format: `enc1:<base64(iv|ciphertext)>`.
 */
interface SecretBox {
    fun encrypt(plain: String?): String?
    fun decrypt(value: String?): String?
    /** True when [value] is already ciphertext produced by [encrypt]. */
    fun isEncrypted(value: String?): Boolean
}

@Singleton
class KeystoreSecretBox @Inject constructor(
    @ApplicationContext private val context: Context
) : SecretBox {

    override fun isEncrypted(value: String?): Boolean = value?.startsWith(PREFIX) == true

    private val keyStore: KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun secretKey(): SecretKey {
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
                .build()
        )
        return generator.generateKey()
    }

    override fun encrypt(plain: String?): String? {
        if (plain.isNullOrBlank()) return null
        return runCatching {
            val iv = CryptoEngine.randomBytes(CryptoEngine.IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            val ciphertext = cipher.doFinal(plain.toByteArray())
            PREFIX + B64.encode(iv + ciphertext)
        }.getOrNull()
    }

    override fun decrypt(value: String?): String? {
        if (value.isNullOrBlank()) return null
        if (!value.startsWith(PREFIX)) return value
        return runCatching {
            val raw = B64.decode(value.removePrefix(PREFIX)) ?: return null
            val iv = raw.copyOfRange(0, CryptoEngine.IV_BYTES)
            val ciphertext = raw.copyOfRange(CryptoEngine.IV_BYTES, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            cipher.doFinal(ciphertext).decodeToString()
        }.getOrNull()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "resqnet_secretbox_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFIX = "enc1:"
    }
}

/** Test double that leaves values untouched. Used by JVM unit tests only. */
class NoopSecretBox : SecretBox {
    override fun encrypt(plain: String?): String? = plain
    override fun decrypt(value: String?): String? = value
    override fun isEncrypted(value: String?): Boolean = false
}
