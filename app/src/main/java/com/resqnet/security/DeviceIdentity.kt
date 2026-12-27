package com.resqnet.security

import android.content.Context
import android.util.Log
import com.resqnet.core.B64
import com.resqnet.core.IdFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The stable cryptographic identity of this device.
 *
 * - [deviceId] is a random opaque identifier (never a hardware serial / IMEI / MAC address).
 * - [sign] uses a non-exportable Android Keystore ECDSA key when available.
 *
 * The device identifier lives in a dedicated SharedPreferences file because it is not sensitive
 * personal data; user profile data lives in the encrypted Room database instead.
 */
@Singleton
class DeviceIdentity @Inject constructor(
    @ApplicationContext context: Context
) : SessionIdentity {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val signer: IdentitySigner by lazy {
        runCatching { KeystoreSigner(KeystoreSigner.IDENTITY_ALIAS) }
            .getOrElse {
                Log.w(TAG, "Keystore signer unavailable, using software identity key")
                SoftwareSigner()
            }
    }

    override val deviceId: String by lazy {
        prefs.getString(KEY_DEVICE_ID, null) ?: IdFactory.device().also {
            prefs.edit().putString(KEY_DEVICE_ID, it).apply()
        }
    }

    override val publicKeyB64: String by lazy { B64.encode(signer.publicKeyEncoded()) }

    override fun sign(data: ByteArray): ByteArray = signer.sign(data)

    override fun signB64(data: ByteArray): String = B64.encode(signer.sign(data))

    override fun verify(publicKeyB64: String, data: ByteArray, signatureB64: String): Boolean {
        val keyBytes = B64.decode(publicKeyB64) ?: return false
        val signature = B64.decode(signatureB64) ?: return false
        val publicKey = CryptoEngine.decodeEcPublicKey(keyBytes) ?: return false
        return CryptoEngine.verify(publicKey, data, signature)
    }

    fun hasHardwareBackedKey(): Boolean = runCatching {
        signer is KeystoreSigner
    }.getOrDefault(false)

    private companion object {
        const val TAG = "DeviceIdentity"
        const val PREFS_NAME = "resqnet_identity"
        const val KEY_DEVICE_ID = "device_id"
    }
}
