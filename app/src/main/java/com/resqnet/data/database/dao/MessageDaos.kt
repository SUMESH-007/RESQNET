package com.resqnet.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.resqnet.data.database.entity.MessageDeliveryRecordEntity
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.database.entity.OutboxEntity
import com.resqnet.data.database.entity.SeenEnvelopeEntity
import com.resqnet.data.model.DeliveryStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Upsert
    suspend fun upsert(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE conversationKey = :conversationKey ORDER BY createdAt ASC")
    fun observeConversation(conversationKey: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getById(id: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE id = :id")
    fun observeById(id: String): Flow<MessageEntity?>

    @Query("SELECT * FROM messages WHERE status IN ('QUEUED', 'SENT', 'FORWARDED') ORDER BY createdAt ASC")
    suspend fun pending(): List<MessageEntity>

    @Query("UPDATE messages SET status = :status, acknowledgedAt = COALESCE(:acknowledgedAt, acknowledgedAt), failureReason = :reason WHERE id = :id")
    suspend fun updateStatus(
        id: String,
        status: DeliveryStatus,
        acknowledgedAt: Long? = null,
        reason: String? = null
    )

    @Query("UPDATE messages SET hopCount = :hopCount WHERE id = :id")
    suspend fun updateHopCount(id: String, hopCount: Int)

    @Query("DELETE FROM messages WHERE conversationKey = :conversationKey")
    suspend fun deleteConversation(conversationKey: String)

    @Query("SELECT COUNT(*) FROM messages WHERE isMine = 0 AND status = 'RECEIVED'")
    fun observeReceivedCount(): Flow<Int>

    @Query("SELECT * FROM messages")
    suspend fun all(): List<MessageEntity>

    @Query("UPDATE messages SET body = :body WHERE id = :id")
    suspend fun updateBody(id: String, body: String)

    @Query("UPDATE messages SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: String, archived: Boolean)

    /** Retention sweep: only settled rows are eligible, queued/relaying ones are never touched. */
    @Query(
        "DELETE FROM messages WHERE createdAt < :cutoff AND archived = 0 " +
            "AND status NOT IN ('QUEUED', 'SENT', 'FORWARDED')"
    )
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query(
        "SELECT COUNT(*) FROM messages WHERE createdAt < :cutoff AND archived = 0 " +
            "AND status NOT IN ('QUEUED', 'SENT', 'FORWARDED')"
    )
    suspend fun countOlderThan(cutoff: Long): Int
}

@Dao
interface DeliveryRecordDao {
    @Insert
    suspend fun insert(record: MessageDeliveryRecordEntity)

    @Query("SELECT * FROM message_delivery_records WHERE messageId = :messageId ORDER BY recordedAt ASC")
    fun observeForMessage(messageId: String): Flow<List<MessageDeliveryRecordEntity>>

    @Query("SELECT * FROM message_delivery_records WHERE messageId = :messageId ORDER BY recordedAt DESC LIMIT 1")
    suspend fun latestForMessage(messageId: String): MessageDeliveryRecordEntity?

    @Query("DELETE FROM message_delivery_records WHERE messageId NOT IN (SELECT id FROM messages)")
    suspend fun deleteOrphaned()
}

@Dao
interface OutboxDao {
    @Upsert
    suspend fun upsert(entry: OutboxEntity)

    @Query(
        "SELECT * FROM outbox WHERE state IN ('QUEUED', 'SENT', 'FORWARDED') " +
            "AND nextAttemptAt <= :now AND expiresAt > :now ORDER BY createdAt ASC LIMIT 40"
    )
    suspend fun ready(now: Long): List<OutboxEntity>

    /** All pending rows, ignoring retry backoff. Used when a peer connects or the user retries. */
    @Query(
        "SELECT * FROM outbox WHERE state IN ('QUEUED', 'SENT', 'FORWARDED') " +
            "AND expiresAt > :now ORDER BY createdAt ASC LIMIT 40"
    )
    suspend fun pending(now: Long): List<OutboxEntity>

    @Query("SELECT * FROM outbox WHERE envelopeId = :envelopeId")
    suspend fun getById(envelopeId: String): OutboxEntity?

    @Query("SELECT * FROM outbox WHERE refId = :refId")
    suspend fun getByRef(refId: String): List<OutboxEntity>

    @Query("UPDATE outbox SET state = :state, lastError = :error WHERE envelopeId = :envelopeId")
    suspend fun updateState(envelopeId: String, state: DeliveryStatus, error: String? = null)

    @Query(
        "UPDATE outbox SET attempts = :attempts, lastAttemptAt = :lastAttemptAt, " +
            "nextAttemptAt = :nextAttemptAt, state = :state, lastError = :error WHERE envelopeId = :envelopeId"
    )
    suspend fun scheduleRetry(
        envelopeId: String,
        attempts: Int,
        lastAttemptAt: Long,
        nextAttemptAt: Long,
        state: DeliveryStatus,
        error: String? = null
    )

    @Query("DELETE FROM outbox WHERE envelopeId = :envelopeId")
    suspend fun delete(envelopeId: String)

    @Query("DELETE FROM outbox WHERE refId = :refId AND envelopeId != :keepEnvelopeId")
    suspend fun deleteForRefExcept(refId: String, keepEnvelopeId: String)

    @Query("DELETE FROM outbox WHERE expiresAt <= :now")
    suspend fun deleteExpired(now: Long)

    @Query(
        "SELECT * FROM outbox WHERE state IN ('QUEUED', 'SENT', 'FORWARDED') " +
            "AND expiresAt <= :now ORDER BY createdAt ASC LIMIT 100"
    )
    suspend fun expired(now: Long): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox WHERE state IN ('QUEUED', 'SENT', 'FORWARDED')")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox WHERE state IN ('QUEUED', 'SENT', 'FORWARDED')")
    suspend fun pendingCount(): Int

    @Query("SELECT * FROM outbox ORDER BY createdAt DESC LIMIT 100")
    fun observeAll(): Flow<List<OutboxEntity>>
}

@Dao
interface SeenEnvelopeDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: SeenEnvelopeEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM seen_envelopes WHERE envelopeId = :envelopeId)")
    suspend fun exists(envelopeId: String): Boolean

    @Query("SELECT COUNT(*) FROM seen_envelopes")
    suspend fun count(): Int

    @Query(
        "DELETE FROM seen_envelopes WHERE envelopeId NOT IN (" +
            "SELECT envelopeId FROM seen_envelopes ORDER BY seenAt DESC LIMIT :limit)"
    )
    suspend fun prune(limit: Int)

    @Query("DELETE FROM seen_envelopes")
    suspend fun clear()
}
