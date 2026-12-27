package com.resqnet.notifications

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent record of SOS alert ids that already triggered an emergency alert on this phone.
 *
 * The record survives activity recreation, screen rotation and an app restart, so an old SOS
 * loaded again from the database can never replay its vibration, sound or notification. It is
 * stored in the app's private shared preferences, not in the encrypted database, so no database
 * migration is needed. Only opaque alert ids are stored, never message text or coordinates.
 */
@Singleton
class SosAlertLedger @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val dedupe = SosAlertDedupe(MAX_ENTRIES).also { loaded ->
        runCatching {
            prefs.getString(KEY_IDS, "").orEmpty()
                .split('\n')
                .filter { it.isNotBlank() }
                .forEach { loaded.remember(it) }
        }
    }

    /** Returns true only for the first claim of this alert id. */
    fun claim(alertId: String): Boolean = synchronized(lock) {
        val claimed = dedupe.claim(alertId)
        if (claimed) persistLocked()
        claimed
    }

    fun hasAlerted(alertId: String): Boolean = synchronized(lock) { dedupe.contains(alertId) }

    /** Test and maintenance hook. Does not touch any stored emergency. */
    fun clear() = synchronized(lock) {
        dedupe.clear()
        runCatching { prefs.edit().remove(KEY_IDS).apply() }
    }

    private fun persistLocked() {
        val encoded = dedupe.snapshot().joinToString("\n")
        runCatching { prefs.edit().putString(KEY_IDS, encoded).apply() }
    }

    private companion object {
        const val PREFS_NAME = "resqnet_sos_alert_ledger"
        const val KEY_IDS = "alerted_ids"
        const val MAX_ENTRIES = 400
    }
}
