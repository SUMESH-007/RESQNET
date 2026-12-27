package com.resqnet.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.resqnet.core.MeshConstants
import com.resqnet.data.model.UserRole
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.resqDataStore: DataStore<Preferences> by preferencesDataStore(name = "resqnet_prefs")

data class AppPreferences(
    val userId: String? = null,
    val displayName: String = "",
    val role: UserRole = UserRole.CITIZEN,
    val onboardingComplete: Boolean = false,
    val isLoggedIn: Boolean = false,
    val shareLocation: Boolean = true,
    val locationConsentGranted: Boolean = false,
    val autoForward: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val networkPassphrase: String = MeshConstants.DEFAULT_NETWORK_PASSPHRASE,
    val defaultTtl: Int = MeshConstants.DEFAULT_TTL,
    val meshServiceEnabled: Boolean = true,
    val lastSeenAt: Long = 0L,
    /** Days to keep settled chats and closed alerts; 0 means keep everything. */
    val retentionDays: Int = 0,
    /** At-rest content-encryption sweep marker; 1 = plaintext rows already re-encrypted. */
    val contentEncryptionVersion: Int = 0
)

@Singleton
class UserPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val userId = stringPreferencesKey("user_id")
        val displayName = stringPreferencesKey("display_name")
        val role = stringPreferencesKey("role")
        val onboarding = booleanPreferencesKey("onboarding_complete")
        val loggedIn = booleanPreferencesKey("logged_in")
        val shareLocation = booleanPreferencesKey("share_location")
        val locationConsent = booleanPreferencesKey("location_consent")
        val autoForward = booleanPreferencesKey("auto_forward")
        val notifications = booleanPreferencesKey("notifications")
        val passphrase = stringPreferencesKey("network_passphrase")
        val ttl = intPreferencesKey("default_ttl")
        val meshService = booleanPreferencesKey("mesh_service_enabled")
        val lastSeen = stringPreferencesKey("last_seen")
        val retentionDays = intPreferencesKey("retention_days")
        val encryptionVersion = intPreferencesKey("content_encryption_version")
    }

    val state: Flow<AppPreferences> = context.resqDataStore.data.map { prefs ->
        AppPreferences(
            userId = prefs[Keys.userId],
            displayName = prefs[Keys.displayName] ?: "",
            role = UserRole.fromWire(prefs[Keys.role]),
            onboardingComplete = prefs[Keys.onboarding] ?: false,
            isLoggedIn = prefs[Keys.loggedIn] ?: false,
            shareLocation = prefs[Keys.shareLocation] ?: true,
            locationConsentGranted = prefs[Keys.locationConsent] ?: false,
            autoForward = prefs[Keys.autoForward] ?: true,
            notificationsEnabled = prefs[Keys.notifications] ?: true,
            networkPassphrase = prefs[Keys.passphrase] ?: MeshConstants.DEFAULT_NETWORK_PASSPHRASE,
            defaultTtl = prefs[Keys.ttl] ?: MeshConstants.DEFAULT_TTL,
            meshServiceEnabled = prefs[Keys.meshService] ?: true,
            lastSeenAt = prefs[Keys.lastSeen]?.toLongOrNull() ?: 0L,
            retentionDays = prefs[Keys.retentionDays] ?: 0,
            contentEncryptionVersion = prefs[Keys.encryptionVersion] ?: 0
        )
    }

    suspend fun current(): AppPreferences = state.first()

    suspend fun setIdentity(userId: String, displayName: String, role: UserRole) {
        context.resqDataStore.edit { prefs ->
            prefs[Keys.userId] = userId
            prefs[Keys.displayName] = displayName
            prefs[Keys.role] = role.name
            prefs[Keys.onboarding] = true
            prefs[Keys.loggedIn] = true
        }
    }

    suspend fun setLoggedIn(loggedIn: Boolean) {
        context.resqDataStore.edit { it[Keys.loggedIn] = loggedIn }
    }

    suspend fun updateDisplayName(displayName: String) {
        context.resqDataStore.edit { it[Keys.displayName] = displayName }
    }

    suspend fun updateRole(role: UserRole) {
        context.resqDataStore.edit { it[Keys.role] = role.name }
    }

    suspend fun setShareLocation(enabled: Boolean) {
        context.resqDataStore.edit { it[Keys.shareLocation] = enabled }
    }

    suspend fun setLocationConsent(granted: Boolean) {
        context.resqDataStore.edit { it[Keys.locationConsent] = granted }
    }

    suspend fun setAutoForward(enabled: Boolean) {
        context.resqDataStore.edit { it[Keys.autoForward] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.resqDataStore.edit { it[Keys.notifications] = enabled }
    }

    suspend fun setNetworkPassphrase(passphrase: String) {
        context.resqDataStore.edit { it[Keys.passphrase] = passphrase }
    }

    suspend fun setDefaultTtl(ttl: Int) {
        context.resqDataStore.edit { it[Keys.ttl] = ttl.coerceIn(1, MeshConstants.MAX_TTL) }
    }

    suspend fun setMeshServiceEnabled(enabled: Boolean) {
        context.resqDataStore.edit { it[Keys.meshService] = enabled }
    }

    suspend fun markLastSeen(timestamp: Long) {
        context.resqDataStore.edit { it[Keys.lastSeen] = timestamp.toString() }
    }

    suspend fun setRetentionDays(days: Int) {
        context.resqDataStore.edit { it[Keys.retentionDays] = days.coerceIn(0, 3650) }
    }

    suspend fun setContentEncryptionVersion(version: Int) {
        context.resqDataStore.edit { it[Keys.encryptionVersion] = version }
    }

    /** Full local reset (used by "erase local profile"). */
    suspend fun clear() {
        context.resqDataStore.edit { it.clear() }
    }
}
