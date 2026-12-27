package com.resqnet.data.repository

import com.resqnet.data.database.dao.RescueTrustDao
import com.resqnet.data.database.entity.RescueTrustEntity
import com.resqnet.data.model.RescueTrustLevel
import com.resqnet.data.model.UserRole
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local trust store for rescue authority (prototype model).
 *
 * There is no authority infrastructure in RESQNET, so this is deliberately *local* verification:
 * the owner of this device compares the peer's key fingerprint out of band and pins that exact key
 * as a trusted coordinator. It is not an official credential and the UI says so.
 */
@Singleton
class RescueTrustRepository @Inject constructor(
    private val dao: RescueTrustDao
) {
    fun observeAll(): Flow<List<RescueTrustEntity>> = dao.observeAll()

    suspend fun get(deviceId: String): RescueTrustEntity? = dao.get(deviceId)

    suspend fun trust(
        deviceId: String,
        displayName: String,
        publicKey: String,
        role: UserRole,
        issuedByDeviceId: String,
        issuedByName: String
    ): RescueTrustEntity {
        val entity = RescueTrustEntity(
            deviceId = deviceId,
            displayName = displayName,
            publicKey = publicKey,
            role = role,
            issuedByDeviceId = issuedByDeviceId,
            issuedByName = issuedByName,
            issuedAt = System.currentTimeMillis(),
            revokedAt = null,
            note = "Verified out of band on this device"
        )
        dao.upsert(entity)
        return entity
    }

    suspend fun revoke(deviceId: String, revokedAt: Long = System.currentTimeMillis()) =
        dao.revoke(deviceId, revokedAt)

    /** A rescue instruction is trusted only for the exact pinned key of a non-revoked record. */
    suspend fun isTrusted(deviceId: String, publicKey: String): Boolean {
        val record = dao.get(deviceId) ?: return false
        return record.revokedAt == null && record.publicKey == publicKey
    }

    fun level(record: RescueTrustEntity?): RescueTrustLevel = when {
        record == null -> RescueTrustLevel.UNVERIFIED
        record.revokedAt != null -> RescueTrustLevel.REVOKED
        else -> RescueTrustLevel.TRUSTED
    }
}
