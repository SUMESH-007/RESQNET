package com.resqnet.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.database.entity.NetworkEventEntity
import com.resqnet.data.database.entity.RescueAssignmentEntity
import com.resqnet.data.database.entity.SafetyStatusEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.SosStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface SosDao {
    @Upsert
    suspend fun upsert(alert: SosAlertEntity)

    @Query("SELECT * FROM sos_alerts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SosAlertEntity>>

    @Query("SELECT * FROM sos_alerts ORDER BY createdAt DESC")
    suspend fun all(): List<SosAlertEntity>

    @Query("SELECT * FROM sos_alerts WHERE isMine = 1 ORDER BY createdAt DESC")
    fun observeMine(): Flow<List<SosAlertEntity>>

    @Query("SELECT * FROM sos_alerts WHERE isMine = 0 ORDER BY createdAt DESC")
    fun observeIncoming(): Flow<List<SosAlertEntity>>

    @Query("SELECT * FROM sos_alerts WHERE isMine = 0 AND status IN ('NEW', 'ACKNOWLEDGED', 'RESCUE_ASSIGNED', 'RESCUING') ORDER BY priority DESC, createdAt DESC")
    fun observeActiveIncoming(): Flow<List<SosAlertEntity>>

    @Query("SELECT * FROM sos_alerts ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SosAlertEntity>>

    @Query("SELECT * FROM sos_alerts WHERE id = :id")
    suspend fun getById(id: String): SosAlertEntity?

    @Query("SELECT * FROM sos_alerts WHERE id = :id")
    fun observeById(id: String): Flow<SosAlertEntity?>

    @Query("SELECT COUNT(*) FROM sos_alerts WHERE isMine = 0 AND status = 'NEW'")
    fun observeNewIncomingCount(): Flow<Int>

    @Query("UPDATE sos_alerts SET status = :status, updatedAt = :updatedAt, acknowledgedAt = COALESCE(:acknowledgedAt, acknowledgedAt) WHERE id = :id")
    suspend fun updateStatus(id: String, status: SosStatus, updatedAt: Long, acknowledgedAt: Long? = null)

    @Query("UPDATE sos_alerts SET assignedTo = :assignedTo, assignedToName = :assignedToName, status = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun assign(id: String, assignedTo: String, assignedToName: String, status: SosStatus, updatedAt: Long)

    @Query("UPDATE sos_alerts SET notes = :notes, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateNotes(id: String, notes: String, updatedAt: Long)

    @Query("UPDATE sos_alerts SET deliveryStatus = :status, acknowledgedAt = COALESCE(:acknowledgedAt, acknowledgedAt) WHERE id = :id")
    suspend fun updateDelivery(id: String, status: DeliveryStatus, acknowledgedAt: Long? = null)

    @Query(
        "UPDATE sos_alerts SET latitude = :latitude, longitude = :longitude, " +
            "locationAccuracyMeters = :accuracyMeters, locationTimestamp = :fixTime, " +
            "locationIsStale = :stale, altitudeMeters = :altitudeMeters, " +
            "verticalAccuracyMeters = :verticalAccuracyMeters, speedMps = :speedMps, " +
            "bearingDegrees = :bearingDegrees, batteryPercent = :batteryPercent, " +
            "gpsAvailable = :gpsAvailable, locationSequence = :sequence, " +
            "locationUpdatedAt = :locationUpdatedAt, updatedAt = :locationUpdatedAt WHERE id = :id"
    )
    suspend fun updateLocation(
        id: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        fixTime: Long,
        stale: Boolean,
        altitudeMeters: Double?,
        verticalAccuracyMeters: Float?,
        speedMps: Float?,
        bearingDegrees: Float?,
        batteryPercent: Int?,
        gpsAvailable: Boolean?,
        sequence: Long,
        locationUpdatedAt: Long
    )

    @Query(
        "UPDATE sos_alerts SET gpsAvailable = :gpsAvailable, batteryPercent = :batteryPercent, " +
            "locationUpdatedAt = :locationUpdatedAt WHERE id = :id"
    )
    suspend fun updateSignal(
        id: String,
        gpsAvailable: Boolean?,
        batteryPercent: Int?,
        locationUpdatedAt: Long
    )

    @Query("SELECT * FROM sos_alerts WHERE deliveryStatus IN ('QUEUED', 'SENT', 'FORWARDED')")
    suspend fun pendingDelivery(): List<SosAlertEntity>

    @Query("UPDATE sos_alerts SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: String, archived: Boolean)

    @Query("UPDATE sos_alerts SET description = :description, notes = :notes WHERE id = :id")
    suspend fun updateContent(id: String, description: String, notes: String?)

    /**
     * Retention sweep. Open alerts (NEW, ACKNOWLEDGED, RESCUE_ASSIGNED, RESCUING) and alerts that
     * still have an envelope in flight are excluded, so a pending emergency is never removed.
     */
    @Query(
        "DELETE FROM sos_alerts WHERE createdAt < :cutoff AND archived = 0 " +
            "AND status IN ('RESCUED', 'CLOSED', 'CANCELLED') " +
            "AND deliveryStatus IN ('DELIVERED', 'RECEIVED', 'FAILED')"
    )
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query(
        "SELECT COUNT(*) FROM sos_alerts WHERE createdAt < :cutoff AND archived = 0 " +
            "AND status IN ('RESCUED', 'CLOSED', 'CANCELLED') " +
            "AND deliveryStatus IN ('DELIVERED', 'RECEIVED', 'FAILED')"
    )
    suspend fun countOlderThan(cutoff: Long): Int
}

@Dao
interface BroadcastDao {
    @Upsert
    suspend fun upsert(broadcast: BroadcastEntity)

    @Query("SELECT * FROM emergency_broadcasts WHERE expiresAt > :now ORDER BY createdAt DESC")
    fun observeActive(now: Long): Flow<List<BroadcastEntity>>

    @Query("SELECT * FROM emergency_broadcasts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BroadcastEntity>>

    @Query("SELECT * FROM emergency_broadcasts WHERE id = :id")
    suspend fun getById(id: String): BroadcastEntity?

    @Query("DELETE FROM emergency_broadcasts WHERE expiresAt <= :now")
    suspend fun deleteExpired(now: Long)
}

@Dao
interface RescueDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(assignment: RescueAssignmentEntity)

    @Query("SELECT * FROM rescue_assignments WHERE sosId = :sosId ORDER BY updatedAt DESC")
    fun observeForSos(sosId: String): Flow<List<RescueAssignmentEntity>>

    @Query("SELECT * FROM rescue_assignments ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<RescueAssignmentEntity>>

    @Query("SELECT * FROM rescue_assignments WHERE sosId = :sosId ORDER BY updatedAt DESC")
    suspend fun forSos(sosId: String): List<RescueAssignmentEntity>

    @Query("DELETE FROM rescue_assignments WHERE sosId NOT IN (SELECT id FROM sos_alerts)")
    suspend fun deleteOrphaned()
}

@Dao
interface SafetyDao {
    @Upsert
    suspend fun upsert(status: SafetyStatusEntity)

    @Query("SELECT * FROM safety_statuses ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SafetyStatusEntity>>

    @Query("SELECT * FROM safety_statuses WHERE deviceId = :deviceId")
    suspend fun getById(deviceId: String): SafetyStatusEntity?

    @Query("SELECT * FROM safety_statuses WHERE deviceId = :deviceId")
    fun observeById(deviceId: String): Flow<SafetyStatusEntity?>
}

@Dao
interface NetworkEventDao {
    @Insert
    suspend fun insert(event: NetworkEventEntity)

    @Query("SELECT * FROM network_events ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<NetworkEventEntity>>

    @Query("SELECT * FROM network_events ORDER BY timestamp DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<NetworkEventEntity>

    @Query("DELETE FROM network_events WHERE id NOT IN (SELECT id FROM network_events ORDER BY timestamp DESC LIMIT :limit)")
    suspend fun prune(limit: Int)
}
