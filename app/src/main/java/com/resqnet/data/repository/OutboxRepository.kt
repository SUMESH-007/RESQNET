package com.resqnet.data.repository

import com.resqnet.data.database.dao.OutboxDao
import com.resqnet.data.database.entity.OutboxEntity
import com.resqnet.data.model.DeliveryStatus
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OutboxRepository @Inject constructor(
    private val outboxDao: OutboxDao
) {
    suspend fun enqueue(entry: OutboxEntity) = outboxDao.upsert(entry)

    suspend fun ready(now: Long = System.currentTimeMillis()): List<OutboxEntity> = outboxDao.ready(now)

    /** Pending rows regardless of backoff, for an immediate retry after reconnect or user action. */
    suspend fun pending(now: Long = System.currentTimeMillis()): List<OutboxEntity> = outboxDao.pending(now)

    suspend fun get(envelopeId: String): OutboxEntity? = outboxDao.getById(envelopeId)

    suspend fun getByRef(refId: String): List<OutboxEntity> = outboxDao.getByRef(refId)

    suspend fun markState(envelopeId: String, state: DeliveryStatus, error: String? = null) =
        outboxDao.updateState(envelopeId, state, error)

    suspend fun scheduleRetry(
        envelopeId: String,
        attempts: Int,
        nextAttemptAt: Long,
        state: DeliveryStatus,
        error: String? = null
    ) = outboxDao.scheduleRetry(
        envelopeId = envelopeId,
        attempts = attempts,
        lastAttemptAt = System.currentTimeMillis(),
        nextAttemptAt = nextAttemptAt,
        state = state,
        error = error
    )

    suspend fun remove(envelopeId: String) = outboxDao.delete(envelopeId)

    suspend fun removeDuplicateForRef(refId: String, keepEnvelopeId: String) =
        outboxDao.deleteForRefExcept(refId, keepEnvelopeId)

    suspend fun pruneExpired() = outboxDao.deleteExpired(System.currentTimeMillis())

    /** Pending envelopes whose validity window has closed; the caller reports these as failures. */
    suspend fun expired(now: Long = System.currentTimeMillis()): List<OutboxEntity> =
        outboxDao.expired(now)

    fun observePendingCount(): Flow<Int> = outboxDao.observePendingCount()

    suspend fun pendingCount(): Int = outboxDao.pendingCount()

    fun observeAll(): Flow<List<OutboxEntity>> = outboxDao.observeAll()
}
