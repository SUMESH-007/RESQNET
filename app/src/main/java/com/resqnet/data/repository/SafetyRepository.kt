package com.resqnet.data.repository

import com.resqnet.data.database.dao.SafetyDao
import com.resqnet.data.database.entity.SafetyStatusEntity
import com.resqnet.data.model.SafetyStatus
import com.resqnet.data.model.UserRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SafetyRepository @Inject constructor(
    private val safetyDao: SafetyDao,
    private val protection: ContentProtection
) {
    fun observeAll(): Flow<List<SafetyStatusEntity>> =
        safetyDao.observeAll().map { rows -> rows.map(::decrypt) }

    fun observeMine(deviceId: String): Flow<SafetyStatusEntity?> =
        safetyDao.observeById(deviceId).map { row -> row?.let(::decrypt) }

    fun observePeers(myDeviceId: String): Flow<List<SafetyStatusEntity>> =
        safetyDao.observeAll()
            .map { list -> list.map(::decrypt).filterNot { it.deviceId == myDeviceId } }

    suspend fun getById(deviceId: String): SafetyStatusEntity? =
        safetyDao.getById(deviceId)?.let(::decrypt)

    suspend fun update(
        deviceId: String,
        displayName: String,
        role: UserRole,
        status: SafetyStatus,
        note: String?,
        latitude: Double?,
        longitude: Double?,
        isMine: Boolean
    ): SafetyStatusEntity {
        val entity = SafetyStatusEntity(
            deviceId = deviceId,
            displayName = displayName,
            role = role,
            status = status,
            note = protection.protect(note),
            latitude = latitude,
            longitude = longitude,
            updatedAt = System.currentTimeMillis(),
            isMine = isMine
        )
        safetyDao.upsert(entity)
        return decrypt(entity)
    }

    private fun decrypt(status: SafetyStatusEntity): SafetyStatusEntity =
        status.copy(note = protection.reveal(status.note, "safety note"))
}
