package com.resqnet.data.repository

import com.resqnet.core.IdFactory
import com.resqnet.data.database.dao.SosCancellationDao
import com.resqnet.data.database.entity.SosCancellationEntity
import com.resqnet.data.model.DeliveryStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Audit trail of SOS cancellations. The row id is the signed envelope id, so a cancellation that
 * arrives twice (two paths, or a retry) is stored once, while the alert itself is never deleted.
 */
@Singleton
class SosCancellationRepository @Inject constructor(
    private val dao: SosCancellationDao,
    private val protection: ContentProtection
) {
    fun observeForSos(sosId: String): Flow<List<SosCancellationEntity>> =
        dao.observeForSos(sosId).map { rows -> rows.map(::decrypt) }

    fun observeLatestMine(): Flow<SosCancellationEntity?> =
        dao.observeLatestMine().map { row -> row?.let(::decrypt) }

    fun observeAll(): Flow<List<SosCancellationEntity>> =
        dao.observeAll().map { rows -> rows.map(::decrypt) }

    suspend fun getById(id: String): SosCancellationEntity? = dao.getById(id)?.let(::decrypt)

    suspend fun createLocal(
        sosId: String,
        cancelledBy: String,
        cancelledByName: String,
        reason: String?,
        id: String = IdFactory.cancellation()
    ): SosCancellationEntity {
        val now = System.currentTimeMillis()
        val entity = SosCancellationEntity(
            id = id,
            sosId = sosId,
            cancelledBy = cancelledBy,
            cancelledByName = cancelledByName,
            reason = protection.protect(reason),
            createdAt = now,
            isMine = true,
            deliveryStatus = DeliveryStatus.QUEUED
        )
        dao.upsert(entity)
        return decrypt(entity)
    }

    /** @return true when this cancellation event was not stored before. */
    suspend fun insertIncoming(cancellation: SosCancellationEntity): Boolean =
        dao.insertIfAbsent(
            cancellation.copy(reason = protection.protect(cancellation.reason))
        ) != -1L

    suspend fun updateDelivery(
        id: String,
        status: DeliveryStatus,
        acknowledged: Boolean = false,
        acknowledgedByName: String? = null
    ) {
        dao.updateDelivery(
            id = id,
            status = status,
            acknowledgedAt = if (acknowledged) System.currentTimeMillis() else null,
            acknowledgedByName = acknowledgedByName
        )
    }

    suspend fun applyRetention(cutoff: Long): Int = dao.deleteOlderThan(cutoff)

    suspend fun retentionCount(cutoff: Long): Int = dao.countOlderThan(cutoff)

    suspend fun rawRows(): List<SosCancellationEntity> = dao.all()

    suspend fun replaceReason(id: String, encryptedReason: String?) = dao.updateReason(id, encryptedReason)

    private fun decrypt(cancellation: SosCancellationEntity): SosCancellationEntity =
        cancellation.copy(reason = protection.reveal(cancellation.reason, "cancellation reason"))
}
