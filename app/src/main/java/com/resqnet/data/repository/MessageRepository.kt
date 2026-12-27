package com.resqnet.data.repository

import com.resqnet.core.IdFactory
import com.resqnet.data.database.dao.DeliveryRecordDao
import com.resqnet.data.database.dao.MessageDao
import com.resqnet.data.database.entity.MessageDeliveryRecordEntity
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MessageType
import com.resqnet.data.model.TransportType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageRepository @Inject constructor(
    private val messageDao: MessageDao,
    private val deliveryRecordDao: DeliveryRecordDao,
    private val protection: ContentProtection
) {
    fun observeConversation(conversationKey: String): Flow<List<MessageEntity>> =
        messageDao.observeConversation(conversationKey).map { rows -> rows.map(::decrypt) }

    fun observeAll(): Flow<List<MessageEntity>> =
        messageDao.observeAll().map { rows -> rows.map(::decrypt) }

    fun observeRecent(limit: Int = 40): Flow<List<MessageEntity>> =
        messageDao.observeRecent(limit).map { rows -> rows.map(::decrypt) }

    fun observeMessage(id: String): Flow<MessageEntity?> =
        messageDao.observeById(id).map { row -> row?.let(::decrypt) }

    fun observeDeliveryRecords(messageId: String) = deliveryRecordDao.observeForMessage(messageId)

    suspend fun getById(id: String): MessageEntity? = messageDao.getById(id)?.let(::decrypt)

    suspend fun createOutgoing(
        senderId: String,
        senderName: String,
        recipientId: String,
        body: String,
        ttl: Int,
        latitude: Double? = null,
        longitude: Double? = null,
        accuracyMeters: Float? = null,
        locationTimestamp: Long? = null,
        locationIsStale: Boolean = false,
        type: MessageType = MessageType.CHAT,
        id: String = IdFactory.message()
    ): MessageEntity {
        val message = MessageEntity(
            id = id,
            conversationKey = recipientId,
            senderId = senderId,
            senderName = senderName,
            recipientId = recipientId,
            type = type,
            // Message text is stored encrypted; the returned copy stays readable for the caller.
            body = protection.protect(body) ?: body,
            latitude = latitude,
            longitude = longitude,
            createdAt = System.currentTimeMillis(),
            ttl = ttl,
            hopCount = 0,
            status = DeliveryStatus.QUEUED,
            isMine = true,
            locationAccuracyMeters = accuracyMeters,
            locationTimestamp = locationTimestamp,
            locationIsStale = locationIsStale
        )
        messageDao.upsert(message)
        return message.copy(
            body = body,
            latitude = latitude,
            longitude = longitude
        )
    }

    /** Stores an inbound message; duplicate ids are ignored (returns false when already stored). */
    suspend fun saveIncoming(message: MessageEntity): Boolean {
        val rowId = messageDao.insertIfAbsent(
            message.copy(body = protection.protect(message.body) ?: message.body)
        )
        return rowId != -1L
    }

    suspend fun updateStatus(
        id: String,
        status: DeliveryStatus,
        reason: String? = null,
        acknowledged: Boolean = false
    ) {
        messageDao.updateStatus(
            id = id,
            status = status,
            acknowledgedAt = if (acknowledged) System.currentTimeMillis() else null,
            reason = reason
        )
    }

    suspend fun updateHopCount(id: String, hopCount: Int) = messageDao.updateHopCount(id, hopCount)

    suspend fun setArchived(id: String, archived: Boolean) = messageDao.setArchived(id, archived)

    suspend fun recordDelivery(
        messageId: String,
        peerId: String,
        transport: TransportType,
        hopCount: Int,
        state: DeliveryStatus
    ) {
        deliveryRecordDao.insert(
            MessageDeliveryRecordEntity(
                messageId = messageId,
                peerId = peerId,
                transport = transport.name,
                hopCount = hopCount,
                state = state,
                recordedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteConversation(conversationKey: String) = messageDao.deleteConversation(conversationKey)

    fun observeReceivedCount(): Flow<Int> = messageDao.observeReceivedCount()

    // ------------------------------------------------------------------ retention / maintenance

    suspend fun retentionCount(cutoff: Long): Int = messageDao.countOlderThan(cutoff)

    suspend fun applyRetention(cutoff: Long): Int {
        val removed = messageDao.deleteOlderThan(cutoff)
        deliveryRecordDao.deleteOrphaned()
        return removed
    }

    suspend fun allRows(): List<MessageEntity> = messageDao.all()

    suspend fun replaceBody(id: String, encryptedBody: String) = messageDao.updateBody(id, encryptedBody)

    private fun decrypt(message: MessageEntity): MessageEntity =
        message.copy(body = protection.reveal(message.body, "message") ?: message.body)
}
