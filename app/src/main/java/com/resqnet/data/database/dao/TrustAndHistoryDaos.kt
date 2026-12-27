package com.resqnet.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.resqnet.data.database.entity.RescueTrustEntity
import com.resqnet.data.database.entity.SosCancellationEntity
import com.resqnet.data.model.DeliveryStatus
import kotlinx.coroutines.flow.Flow

/**
 * Distributed SOS cancellations. The primary key is the cancellation event id, which is also the
 * envelope id on the wire, so the same cancellation arriving over two paths is stored exactly once.
 */
@Dao
interface SosCancellationDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(cancellation: SosCancellationEntity): Long

    @Upsert
    suspend fun upsert(cancellation: SosCancellationEntity)

    @Query("SELECT * FROM sos_cancellations WHERE sosId = :sosId ORDER BY createdAt DESC")
    fun observeForSos(sosId: String): Flow<List<SosCancellationEntity>>

    @Query("SELECT * FROM sos_cancellations WHERE isMine = 1 ORDER BY createdAt DESC LIMIT 1")
    fun observeLatestMine(): Flow<SosCancellationEntity?>

    @Query("SELECT * FROM sos_cancellations ORDER BY createdAt DESC LIMIT 200")
    fun observeAll(): Flow<List<SosCancellationEntity>>

    @Query("SELECT * FROM sos_cancellations WHERE id = :id")
    suspend fun getById(id: String): SosCancellationEntity?

    @Query("SELECT * FROM sos_cancellations")
    suspend fun all(): List<SosCancellationEntity>

    @Query(
        "UPDATE sos_cancellations SET deliveryStatus = :status, " +
            "acknowledgedAt = COALESCE(:acknowledgedAt, acknowledgedAt), " +
            "acknowledgedByName = COALESCE(:acknowledgedByName, acknowledgedByName) WHERE id = :id"
    )
    suspend fun updateDelivery(
        id: String,
        status: DeliveryStatus,
        acknowledgedAt: Long? = null,
        acknowledgedByName: String? = null
    )

    @Query("UPDATE sos_cancellations SET reason = :reason WHERE id = :id")
    suspend fun updateReason(id: String, reason: String?)

    @Query(
        "DELETE FROM sos_cancellations WHERE createdAt < :cutoff " +
            "AND deliveryStatus IN ('DELIVERED', 'RECEIVED', 'FAILED')"
    )
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query(
        "SELECT COUNT(*) FROM sos_cancellations WHERE createdAt < :cutoff " +
            "AND deliveryStatus IN ('DELIVERED', 'RECEIVED', 'FAILED')"
    )
    suspend fun countOlderThan(cutoff: Long): Int
}

/**
 * Local rescue trust records (prototype model). A record is created only by an explicit action on
 * this device after the coordinator's key fingerprint has been compared out of band.
 */
@Dao
interface RescueTrustDao {
    @Upsert
    suspend fun upsert(record: RescueTrustEntity)

    @Query("SELECT * FROM rescue_trust ORDER BY issuedAt DESC")
    fun observeAll(): Flow<List<RescueTrustEntity>>

    @Query("SELECT * FROM rescue_trust WHERE deviceId = :deviceId")
    suspend fun get(deviceId: String): RescueTrustEntity?

    @Query("SELECT * FROM rescue_trust")
    suspend fun all(): List<RescueTrustEntity>

    @Query("UPDATE rescue_trust SET revokedAt = :revokedAt WHERE deviceId = :deviceId")
    suspend fun revoke(deviceId: String, revokedAt: Long)

    @Query("DELETE FROM rescue_trust WHERE deviceId = :deviceId")
    suspend fun delete(deviceId: String)
}
