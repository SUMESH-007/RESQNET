package com.resqnet.data.repository

import com.resqnet.core.B64
import com.resqnet.data.database.dao.UserDao
import com.resqnet.data.database.entity.UserEntity
import com.resqnet.data.model.UserRole
import com.resqnet.data.preferences.AppPreferences
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.security.CryptoEngine
import com.resqnet.security.DeviceIdentity
import com.resqnet.security.SecretBox
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class SessionState(
    val isRegistered: Boolean = false,
    val isLoggedIn: Boolean = false,
    val user: UserEntity? = null,
    val preferences: AppPreferences = AppPreferences()
)

/**
 * Local-first identity. Passwords never leave the device: the PIN is stored as a PBKDF2-SHA256
 * hash with a random salt, and the emergency contact details are encrypted with a Keystore key.
 */
@Singleton
class UserRepository @Inject constructor(
    private val userDao: UserDao,
    private val prefs: UserPreferences,
    private val secretBox: SecretBox,
    private val identity: DeviceIdentity
) {
    val session: Flow<SessionState> = combine(prefs.state, userDao.observeAll()) { preferences, users ->
        val user = users.firstOrNull { it.userId == preferences.userId } ?: users.firstOrNull()
        SessionState(
            isRegistered = preferences.onboardingComplete && user != null,
            isLoggedIn = preferences.isLoggedIn && user != null,
            user = user?.let(::withDecryptedContacts),
            preferences = preferences
        )
    }

    fun observeCurrentUser(): Flow<UserEntity?> = session.map { it.user }

    suspend fun currentUser(): UserEntity? = session.first().user

    suspend fun register(
        displayName: String,
        role: UserRole,
        contactName: String?,
        contactPhone: String?,
        pin: String,
        photoPath: String? = null
    ): Result<UserEntity> = runCatching {
        val name = displayName.trim()
        require(name.length in 2..40) { "Display name must be 2-40 characters" }
        require(pin.length in 4..8 && pin.all { it.isDigit() }) { "PIN must be 4-8 digits" }

        val now = System.currentTimeMillis()
        val salt = CryptoEngine.randomBytes(SALT_BYTES)
        val hash = hashPin(pin, salt)
        val existing = userDao.getById(identity.deviceId)

        val user = UserEntity(
            userId = identity.deviceId,
            displayName = name,
            role = role,
            pinHash = B64.encode(hash),
            pinSalt = B64.encode(salt),
            emergencyContactName = secretBox.encrypt(contactName?.trim()?.takeIf { it.isNotEmpty() }),
            emergencyContactPhone = secretBox.encrypt(contactPhone?.trim()?.takeIf { it.isNotEmpty() }),
            photoPath = photoPath ?: existing?.photoPath,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        userDao.upsert(user)
        prefs.setIdentity(user.userId, user.displayName, user.role)
        withDecryptedContacts(user)
    }

    suspend fun login(pin: String): Result<UserEntity> = runCatching {
        val user = userDao.getById(prefs.current().userId ?: identity.deviceId)
            ?: userDao.getActive()
            ?: error("No local profile found on this device")
        val salt = B64.decode(user.pinSalt) ?: error("Profile is damaged")
        val expected = B64.decode(user.pinHash) ?: error("Profile is damaged")
        val actual = hashPin(pin, salt)
        check(CryptoEngine.constantTimeEquals(expected, actual)) { "Incorrect PIN" }
        prefs.setLoggedIn(true)
        withDecryptedContacts(user)
    }

    suspend fun logout() = prefs.setLoggedIn(false)

    suspend fun changePin(currentPin: String, newPin: String): Result<Unit> = runCatching {
        require(newPin.length in 4..8 && newPin.all { it.isDigit() }) { "PIN must be 4-8 digits" }
        val user = userDao.getById(identity.deviceId) ?: error("No local profile found")
        val salt = B64.decode(user.pinSalt) ?: error("Profile is damaged")
        val expected = B64.decode(user.pinHash) ?: error("Profile is damaged")
        check(CryptoEngine.constantTimeEquals(expected, hashPin(currentPin, salt))) { "Current PIN is incorrect" }
        val newSalt = CryptoEngine.randomBytes(SALT_BYTES)
        userDao.upsert(
            user.copy(
                pinSalt = B64.encode(newSalt),
                pinHash = B64.encode(hashPin(newPin, newSalt)),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateProfile(
        displayName: String,
        role: UserRole,
        contactName: String?,
        contactPhone: String?,
        photoPath: String?
    ): Result<UserEntity> = runCatching {
        val existing = userDao.getById(identity.deviceId) ?: error("No local profile found")
        val updated = existing.copy(
            displayName = displayName.trim().ifBlank { existing.displayName },
            role = role,
            emergencyContactName = secretBox.encrypt(contactName?.trim()?.takeIf { it.isNotEmpty() }),
            emergencyContactPhone = secretBox.encrypt(contactPhone?.trim()?.takeIf { it.isNotEmpty() }),
            photoPath = photoPath ?: existing.photoPath,
            updatedAt = System.currentTimeMillis()
        )
        userDao.upsert(updated)
        prefs.updateDisplayName(updated.displayName)
        prefs.updateRole(updated.role)
        withDecryptedContacts(updated)
    }

    suspend fun eraseLocalProfile() {
        userDao.clear()
        prefs.clear()
    }

    private fun withDecryptedContacts(user: UserEntity): UserEntity = user.copy(
        emergencyContactName = secretBox.decrypt(user.emergencyContactName),
        emergencyContactPhone = secretBox.decrypt(user.emergencyContactPhone)
    )

    private fun hashPin(pin: String, salt: ByteArray): ByteArray =
        CryptoEngine.pbkdf2(pin.toCharArray(), salt, PIN_ITERATIONS, 256)

    private companion object {
        const val SALT_BYTES = 16
        const val PIN_ITERATIONS = 120_000
    }
}
