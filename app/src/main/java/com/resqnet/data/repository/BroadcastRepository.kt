package com.resqnet.data.repository

import com.resqnet.core.IdFactory
import com.resqnet.data.database.dao.BroadcastDao
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.model.BroadcastCategory
import com.resqnet.data.model.DeliveryStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BroadcastRepository @Inject constructor(
    private val broadcastDao: BroadcastDao,
    private val protection: ContentProtection
) {
    fun observeActive(): Flow<List<BroadcastEntity>> =
        broadcastDao.observeActive(System.currentTimeMillis()).map { rows -> rows.map(::decrypt) }

    fun observeAll(): Flow<List<BroadcastEntity>> =
        broadcastDao.observeAll().map { rows -> rows.map(::decrypt) }

    suspend fun getById(id: String): BroadcastEntity? = broadcastDao.getById(id)?.let(::decrypt)

    suspend fun createLocal(
        senderId: String,
        senderName: String,
        category: BroadcastCategory,
        content: String,
        validForMs: Long
    ): BroadcastEntity {
        val now = System.currentTimeMillis()
        val broadcast = BroadcastEntity(
            id = IdFactory.broadcast(),
            senderId = senderId,
            senderName = senderName,
            category = category,
            content = protection.protect(content) ?: content,
            priority = category.priority,
            createdAt = now,
            expiresAt = now + validForMs,
            isMine = true,
            deliveryStatus = DeliveryStatus.QUEUED
        )
        broadcastDao.upsert(broadcast)
        return decrypt(broadcast)
    }

    suspend fun saveIncoming(broadcast: BroadcastEntity): Boolean {
        if (broadcast.expiresAt <= System.currentTimeMillis()) return false
        if (broadcastDao.getById(broadcast.id) != null) return false
        broadcastDao.upsert(
            broadcast.copy(content = protection.protect(broadcast.content) ?: broadcast.content)
        )
        return true
    }

    suspend fun updateDelivery(id: String, status: DeliveryStatus) {
        val existing = broadcastDao.getById(id) ?: return
        broadcastDao.upsert(existing.copy(deliveryStatus = status))
    }

    suspend fun pruneExpired(now: Long = System.currentTimeMillis()) = broadcastDao.deleteExpired(now)

    private fun decrypt(broadcast: BroadcastEntity): BroadcastEntity =
        broadcast.copy(content = protection.reveal(broadcast.content, "broadcast") ?: "")
}
