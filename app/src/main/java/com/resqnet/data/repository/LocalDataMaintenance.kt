package com.resqnet.data.repository

import com.resqnet.data.preferences.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One-time, non-destructive data maintenance at service start.
 *
 * The at-rest encryption of free-text fields was introduced after the first release, so rows written
 * by an older build are still plaintext. This sweep re-encrypts them in place, column by column, and
 * never deletes or rewrites any other value. Decryption already treats a non-prefixed value as
 * plaintext, so the app stays fully usable before, during and after the sweep.
 */
@Singleton
class LocalDataMaintenance @Inject constructor(
    private val prefs: UserPreferences,
    private val protection: ContentProtection,
    private val messageRepository: MessageRepository,
    private val sosRepository: SosRepository,
    private val cancellationRepository: SosCancellationRepository
) {
    suspend fun ensureEncryptedContent(): Boolean = withContext(Dispatchers.Default) {
        if (prefs.current().contentEncryptionVersion >= ENCRYPTION_VERSION) return@withContext false
        var changed = false

        messageRepository.allRows().forEach { message ->
            if (needsWork(message.body)) {
                protection.protect(message.body)?.let { encrypted ->
                    messageRepository.replaceBody(message.id, encrypted)
                    changed = true
                }
            }
        }

        sosRepository.rawRows().forEach { alert ->
            val descriptionChanged = needsWork(alert.description)
            val notesChanged = needsWork(alert.notes)
            if (descriptionChanged || notesChanged) {
                val description = if (descriptionChanged) {
                    protection.protect(alert.description) ?: alert.description
                } else {
                    alert.description
                }
                val notes = if (notesChanged) protection.protect(alert.notes) else alert.notes
                sosRepository.replaceContent(alert.id, description, notes)
                changed = true
            }
        }

        cancellationRepository.rawRows().forEach { cancellation ->
            if (needsWork(cancellation.reason)) {
                protection.protect(cancellation.reason)?.let { encrypted ->
                    cancellationRepository.replaceReason(cancellation.id, encrypted)
                    changed = true
                }
            }
        }

        prefs.setContentEncryptionVersion(ENCRYPTION_VERSION)
        changed
    }

    private fun needsWork(value: String?): Boolean =
        !value.isNullOrEmpty() && !protection.isProtected(value)

    private companion object {
        const val ENCRYPTION_VERSION = 1
    }
}
