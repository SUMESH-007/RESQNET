package com.resqnet.data.repository

import com.resqnet.core.IdFactory
import com.resqnet.data.database.dao.RescueDao
import com.resqnet.data.database.dao.SosDao
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import com.resqnet.data.model.UserRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SosRepository @Inject constructor(
    private val sosDao: SosDao,
    private val rescueDao: RescueDao,
    private val protection: ContentProtection
) {
    fun observeAll(): Flow<List<SosAlertEntity>> =
        sosDao.observeAll().map { rows -> rows.map(::decrypt) }

    fun observeMine(): Flow<List<SosAlertEntity>> =
        sosDao.observeMine().map { rows -> rows.map(::decrypt) }

    fun observeIncoming(): Flow<List<SosAlertEntity>> =
        sosDao.observeIncoming().map { rows -> rows.map(::decrypt) }

    fun observeActiveIncoming(): Flow<List<SosAlertEntity>> =
        sosDao.observeActiveIncoming().map { rows -> rows.map(::decrypt) }

    fun observeRecent(limit: Int = 5): Flow<List<SosAlertEntity>> =
        sosDao.observeRecent(limit).map { rows -> rows.map(::decrypt) }

    fun observeById(id: String): Flow<SosAlertEntity?> =
        sosDao.observeById(id).map { row -> row?.let(::decrypt) }

    fun observeNewIncomingCount(): Flow<Int> = sosDao.observeNewIncomingCount()

    suspend fun getById(id: String): SosAlertEntity? = sosDao.getById(id)?.let(::decrypt)

    suspend fun all(): List<SosAlertEntity> = sosDao.all().map(::decrypt)

    suspend fun createLocal(
        senderId: String,
        senderName: String,
        senderRole: UserRole,
        category: SosCategory,
        description: String,
        latitude: Double?,
        longitude: Double?,
        accuracyMeters: Float?,
        locationTimestamp: Long?,
        locationIsStale: Boolean,
        ttl: Int,
        altitudeMeters: Double? = null,
        verticalAccuracyMeters: Float? = null,
        speedMps: Float? = null,
        bearingDegrees: Float? = null,
        batteryPercent: Int? = null,
        gpsAvailable: Boolean? = null
    ): SosAlertEntity {
        val now = System.currentTimeMillis()
        val hasFix = latitude != null && longitude != null
        val alert = SosAlertEntity(
            id = IdFactory.sos(),
            senderId = senderId,
            senderName = senderName,
            senderRole = senderRole,
            category = category,
            description = protection.protect(description) ?: description,
            latitude = latitude,
            longitude = longitude,
            locationAccuracyMeters = accuracyMeters,
            locationTimestamp = locationTimestamp,
            locationIsStale = locationIsStale,
            createdAt = now,
            ttl = ttl,
            priority = category.priority,
            status = SosStatus.NEW,
            deliveryStatus = DeliveryStatus.QUEUED,
            isMine = true,
            updatedAt = now,
            altitudeMeters = altitudeMeters,
            verticalAccuracyMeters = verticalAccuracyMeters,
            speedMps = speedMps,
            bearingDegrees = bearingDegrees,
            batteryPercent = batteryPercent,
            gpsAvailable = gpsAvailable,
            locationSequence = 0L,
            locationUpdatedAt = if (hasFix) now else null
        )
        sosDao.upsert(alert)
        return decrypt(alert)
    }

    /**
     * Applies a location update to an alert only when it is newer than the stored position.
     * Returns true when the row changed. An older update never replaces a newer one.
     */
    suspend fun applyLocationUpdate(
        id: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        fixTime: Long,
        stale: Boolean,
        sequence: Long,
        altitudeMeters: Double? = null,
        verticalAccuracyMeters: Float? = null,
        speedMps: Float? = null,
        bearingDegrees: Float? = null,
        batteryPercent: Int? = null,
        gpsAvailable: Boolean? = null,
        updatedAt: Long = System.currentTimeMillis()
    ): Boolean {
        if (!com.resqnet.location.GeoMath.isValid(latitude, longitude)) return false
        val existing = sosDao.getById(id) ?: return false
        if (!com.resqnet.location.EmergencyLocationRules.isNewerLocation(
                candidateFixTime = fixTime,
                candidateSequence = sequence,
                currentFixTime = existing.locationTimestamp,
                currentSequence = existing.locationSequence
            )
        ) {
            return false
        }
        sosDao.updateLocation(
            id = id,
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            fixTime = fixTime,
            stale = stale,
            altitudeMeters = altitudeMeters,
            verticalAccuracyMeters = verticalAccuracyMeters,
            speedMps = speedMps,
            bearingDegrees = bearingDegrees,
            batteryPercent = batteryPercent,
            gpsAvailable = gpsAvailable,
            sequence = sequence,
            locationUpdatedAt = updatedAt
        )
        return true
    }

    /** Records a changed GPS/battery signal state without touching the stored coordinates. */
    suspend fun updateSignal(
        id: String,
        gpsAvailable: Boolean?,
        batteryPercent: Int?,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        sosDao.updateSignal(id, gpsAvailable, batteryPercent, updatedAt)
    }

    suspend fun saveIncoming(alert: SosAlertEntity): Boolean {
        val existing = sosDao.getById(alert.id)
        if (existing != null) return false
        sosDao.upsert(
            alert.copy(
                description = protection.protect(alert.description) ?: alert.description,
                notes = protection.protect(alert.notes)
            )
        )
        return true
    }

    suspend fun updateDelivery(id: String, status: DeliveryStatus, acknowledged: Boolean = false) {
        sosDao.updateDelivery(id, status, if (acknowledged) System.currentTimeMillis() else null)
    }

    suspend fun updateStatus(id: String, status: SosStatus, acknowledged: Boolean = false) {
        sosDao.updateStatus(
            id = id,
            status = status,
            updatedAt = System.currentTimeMillis(),
            acknowledgedAt = if (acknowledged) System.currentTimeMillis() else null
        )
    }

    /** Applies a cancellation that arrived from the reporter's device. The row is kept for audit. */
    suspend fun applyRemoteCancellation(id: String) {
        val existing = sosDao.getById(id) ?: return
        if (existing.status.isFinal) return
        sosDao.updateStatus(
            id = id,
            status = SosStatus.CANCELLED,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun assign(id: String, assignedTo: String, assignedToName: String, status: SosStatus) {
        sosDao.assign(id, assignedTo, assignedToName, status, System.currentTimeMillis())
    }

    suspend fun updateNotes(id: String, notes: String) {
        sosDao.updateNotes(id, protection.protect(notes) ?: notes, System.currentTimeMillis())
    }

    suspend fun setArchived(id: String, archived: Boolean) = sosDao.setArchived(id, archived)

    suspend fun cancelOwn(id: String) {
        val existing = sosDao.getById(id) ?: return
        if (existing.isMine) {
            sosDao.updateStatus(id, SosStatus.CANCELLED, System.currentTimeMillis())
        }
    }

    suspend fun pendingDelivery(): List<SosAlertEntity> = sosDao.pendingDelivery().map(::decrypt)

    // ------------------------------------------------------------------ retention / maintenance

    suspend fun retentionCount(cutoff: Long): Int = sosDao.countOlderThan(cutoff)

    suspend fun applyRetention(cutoff: Long): Int {
        val removed = sosDao.deleteOlderThan(cutoff)
        rescueDao.deleteOrphaned()
        return removed
    }

    suspend fun rawRows(): List<SosAlertEntity> = sosDao.all()

    suspend fun replaceContent(id: String, encryptedDescription: String, encryptedNotes: String?) =
        sosDao.updateContent(id, encryptedDescription, encryptedNotes)

    private fun decrypt(alert: SosAlertEntity): SosAlertEntity = alert.copy(
        description = protection.reveal(alert.description, "SOS description") ?: "",
        notes = protection.reveal(alert.notes, "SOS note")
    )
}
