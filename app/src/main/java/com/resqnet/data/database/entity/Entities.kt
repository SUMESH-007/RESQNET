package com.resqnet.data.database.entity

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey
import com.resqnet.data.model.BroadcastCategory
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MessageType
import com.resqnet.data.model.Priority
import com.resqnet.data.model.SafetyStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import com.resqnet.data.model.TrustState
import com.resqnet.data.model.UserRole

/**
 * The local profile. One profile per physical device; [userId] equals the device identity id.
 * Emergency contact fields are stored encrypted by [com.resqnet.security.SecretBox].
 */
@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val role: UserRole,
    val pinHash: String,
    val pinSalt: String,
    val emergencyContactName: String? = null,
    val emergencyContactPhone: String? = null,
    val photoPath: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

/** Directory of peer devices this installation has ever talked to. */
@Entity(tableName = "devices", indices = [Index("lastSeenAt")])
data class DeviceEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val role: UserRole,
    val publicKey: String?,
    val transport: String?,
    val lastAddress: String? = null,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val connectCount: Int = 1,
    val isSelf: Boolean = false
)

/** Trust-on-first-use pin of a peer's long-term signing key. */
@Entity(tableName = "known_peers")
data class KnownPeerEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val role: UserRole,
    val publicKey: String,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val trustState: TrustState,
    val handshakeCount: Int = 1
)

@Entity(
    tableName = "messages",
    indices = [Index("conversationKey"), Index("createdAt"), Index("status")]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationKey: String,
    val senderId: String,
    val senderName: String,
    val recipientId: String,
    val type: MessageType,
    val body: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val createdAt: Long,
    val receivedAt: Long? = null,
    val ttl: Int,
    val hopCount: Int = 0,
    val status: DeliveryStatus,
    val isMine: Boolean,
    val acknowledgedAt: Long? = null,
    val failureReason: String? = null,
    /** Optional location attached to a chat message; null for plain text messages. */
    val locationAccuracyMeters: Float? = null,
    val locationTimestamp: Long? = null,
    @ColumnInfo(defaultValue = "0") val locationIsStale: Boolean = false,
    /** Archived messages are exempt from the retention sweep. */
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false
)

@Entity(tableName = "sos_alerts", indices = [Index("createdAt"), Index("status")])
data class SosAlertEntity(
    @PrimaryKey val id: String,
    val senderId: String,
    val senderName: String,
    val senderRole: UserRole = UserRole.CITIZEN,
    val category: SosCategory,
    val description: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracyMeters: Float? = null,
    val locationTimestamp: Long? = null,
    val locationIsStale: Boolean = false,
    val createdAt: Long,
    val ttl: Int,
    val priority: Priority,
    val status: SosStatus,
    val deliveryStatus: DeliveryStatus,
    val isMine: Boolean,
    val assignedTo: String? = null,
    val assignedToName: String? = null,
    val notes: String? = null,
    val updatedAt: Long,
    val acknowledgedAt: Long? = null,
    val hopCount: Int = 0,
    /** Archived alerts are exempt from the retention sweep. */
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    /** Emergency location packet fields. Null means the value was not reported. */
    val altitudeMeters: Double? = null,
    val verticalAccuracyMeters: Float? = null,
    val speedMps: Float? = null,
    val bearingDegrees: Float? = null,
    val batteryPercent: Int? = null,
    val gpsAvailable: Boolean? = null,
    /** Position update counter; higher is newer. */
    @ColumnInfo(defaultValue = "0") val locationSequence: Long = 0L,
    /** When the last accepted location update arrived from the sender (or was sent by us). */
    val locationUpdatedAt: Long? = null
)

@Entity(tableName = "emergency_broadcasts", indices = [Index("createdAt")])
data class BroadcastEntity(
    @PrimaryKey val id: String,
    val senderId: String,
    val senderName: String,
    val category: BroadcastCategory,
    val content: String,
    val priority: Priority,
    val createdAt: Long,
    val expiresAt: Long,
    val receivedAt: Long? = null,
    val isMine: Boolean,
    val deliveryStatus: DeliveryStatus,
    val hopCount: Int = 0
)

@Entity(tableName = "rescue_assignments", indices = [Index("sosId")])
data class RescueAssignmentEntity(
    @PrimaryKey val id: String,
    val sosId: String,
    val assignedBy: String,
    val assignedByName: String,
    val assignedTo: String,
    val assignedToName: String,
    val status: SosStatus,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "safety_statuses", indices = [Index("updatedAt")])
data class SafetyStatusEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val role: UserRole,
    val status: SafetyStatus,
    val note: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val updatedAt: Long,
    val isMine: Boolean = false
)

/** Per-hop delivery evidence for a message; used for the delivery-tracking UI. */
@Entity(tableName = "message_delivery_records", indices = [Index("messageId")])
data class MessageDeliveryRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: String,
    val peerId: String,
    val transport: String,
    val hopCount: Int,
    val state: DeliveryStatus,
    val recordedAt: Long
)

@Entity(tableName = "network_events", indices = [Index("timestamp")])
data class NetworkEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val type: String,
    val detail: String,
    val transport: String? = null,
    val peerId: String? = null
)

/** Persistent duplicate-detection cache (bounded, pruned by count). */
@Entity(tableName = "seen_envelopes", indices = [Index("seenAt")])
data class SeenEnvelopeEntity(
    @PrimaryKey val envelopeId: String,
    val originId: String,
    val seenAt: Long,
    val hopCount: Int
)

/**
 * Store-and-forward queue. Every outgoing envelope is persisted *before* transmission so that a
 * pending SOS survives process death and is retried when a peer reappears.
 */
@Entity(tableName = "outbox", indices = [Index("nextAttemptAt")])
data class OutboxEntity(
    @PrimaryKey val envelopeId: String,
    val targetId: String,
    val kind: String,
    val refId: String,
    val envelopeJson: String,
    val createdAt: Long,
    val expiresAt: Long,
    val ttl: Int,
    val attempts: Int = 0,
    val lastAttemptAt: Long? = null,
    val nextAttemptAt: Long,
    val state: DeliveryStatus,
    val lastError: String? = null
)

/**
 * Audit record of a distributed SOS cancellation.
 *
 * The row id is also the envelope id of the signed cancellation message, so a duplicate cancellation
 * (same event arriving twice over two paths) is stored once. Rows are never deleted by a cancellation
 * itself: the alert keeps its history and the cancellation keeps its delivery/acknowledgement state.
 */
@Entity(tableName = "sos_cancellations", indices = [Index("sosId"), Index("createdAt")])
data class SosCancellationEntity(
    @PrimaryKey val id: String,
    val sosId: String,
    val cancelledBy: String,
    val cancelledByName: String,
    val reason: String? = null,
    val createdAt: Long,
    val receivedAt: Long? = null,
    val isMine: Boolean,
    val deliveryStatus: DeliveryStatus,
    val acknowledgedAt: Long? = null,
    val acknowledgedByName: String? = null
)

/**
 * Local trust record for rescue authority (prototype model).
 *
 * A record means the owner of this device compared the coordinator's key fingerprint out of band and
 * decided to trust that exact key. It is *not* an official credential: no authority infrastructure
 * exists, so the app labels the whole model as a prototype. Revocation keeps the row for audit.
 */
@Entity(tableName = "rescue_trust", indices = [Index("publicKey")])
data class RescueTrustEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val publicKey: String,
    val role: UserRole,
    val issuedByDeviceId: String,
    val issuedByName: String,
    val issuedAt: Long,
    val revokedAt: Long? = null,
    val note: String? = null
)
