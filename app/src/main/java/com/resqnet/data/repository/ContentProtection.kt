package com.resqnet.data.repository

import com.resqnet.security.SecretBox
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts the free-text fields of local records with the Keystore-backed [SecretBox] and hides
 * ciphertext that this device can no longer decrypt.
 *
 * This is field-level encryption at rest, not whole-file database encryption: an extracted database
 * still leaks row counts, timestamps, message lengths and coordinates, but message bodies, SOS
 * descriptions, rescue notes and broadcast text are AES-256-GCM ciphertext. Rows written by older
 * versions of the app are plaintext, are detected by the missing prefix, are still readable, and are
 * re-encrypted by [LocalDataMaintenance] on the next start.
 */
@Singleton
class ContentProtection @Inject constructor(
    private val secretBox: SecretBox
) {
    fun protect(value: String?): String? =
        if (value.isNullOrEmpty()) value else secretBox.encrypt(value)

    fun reveal(value: String?, label: String): String? {
        if (value.isNullOrEmpty()) return value
        if (!secretBox.isEncrypted(value)) return value
        return secretBox.decrypt(value) ?: "[encrypted $label unavailable on this device]"
    }

    fun isProtected(value: String?): Boolean = secretBox.isEncrypted(value)

    companion object {
        /** Marker used to decide whether an existing row still needs the encryption sweep. */
        fun needsProtection(protection: ContentProtection, value: String?): Boolean =
            !value.isNullOrEmpty() && !protection.isProtected(value)
    }
}
