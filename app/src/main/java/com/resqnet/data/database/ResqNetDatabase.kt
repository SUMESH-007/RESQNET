package com.resqnet.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import com.resqnet.data.database.dao.BroadcastDao
import com.resqnet.data.database.dao.DeliveryRecordDao
import com.resqnet.data.database.dao.DeviceDao
import com.resqnet.data.database.dao.KnownPeerDao
import com.resqnet.data.database.dao.MapPackDao
import com.resqnet.data.database.dao.MessageDao
import com.resqnet.data.database.dao.NetworkEventDao
import com.resqnet.data.database.dao.OutboxDao
import com.resqnet.data.database.dao.RescueDao
import com.resqnet.data.database.dao.RescueTrustDao
import com.resqnet.data.database.dao.SafetyDao
import com.resqnet.data.database.dao.SeenEnvelopeDao
import com.resqnet.data.database.dao.SosDao
import com.resqnet.data.database.dao.SosCancellationDao
import com.resqnet.data.database.dao.UserDao
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.database.entity.DeviceEntity
import com.resqnet.data.database.entity.KnownPeerEntity
import com.resqnet.data.database.entity.MapPackEntity
import com.resqnet.data.database.entity.MessageDeliveryRecordEntity
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.database.entity.NetworkEventEntity
import com.resqnet.data.database.entity.OutboxEntity
import com.resqnet.data.database.entity.RescueAssignmentEntity
import com.resqnet.data.database.entity.RescueTrustEntity
import com.resqnet.data.database.entity.SafetyStatusEntity
import com.resqnet.data.database.entity.SeenEnvelopeEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.database.entity.SosCancellationEntity
import com.resqnet.data.database.entity.UserEntity

@Database(
    entities = [
        UserEntity::class,
        DeviceEntity::class,
        KnownPeerEntity::class,
        MessageEntity::class,
        SosAlertEntity::class,
        BroadcastEntity::class,
        RescueAssignmentEntity::class,
        SafetyStatusEntity::class,
        MessageDeliveryRecordEntity::class,
        NetworkEventEntity::class,
        SeenEnvelopeEntity::class,
        OutboxEntity::class,
        SosCancellationEntity::class,
        RescueTrustEntity::class,
        MapPackEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class ResqNetDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun deviceDao(): DeviceDao
    abstract fun knownPeerDao(): KnownPeerDao
    abstract fun messageDao(): MessageDao
    abstract fun deliveryRecordDao(): DeliveryRecordDao
    abstract fun sosDao(): SosDao
    abstract fun broadcastDao(): BroadcastDao
    abstract fun rescueDao(): RescueDao
    abstract fun safetyDao(): SafetyDao
    abstract fun networkEventDao(): NetworkEventDao
    abstract fun seenEnvelopeDao(): SeenEnvelopeDao
    abstract fun outboxDao(): OutboxDao
    abstract fun sosCancellationDao(): SosCancellationDao
    abstract fun rescueTrustDao(): RescueTrustDao
    abstract fun mapPackDao(): MapPackDao
}

/**
 * Schema migrations. Version 1 is the initial schema; every future schema change must add a
 * [Migration] here (and bump the version) rather than fall back to destructive migration, so that
 * pending SOS alerts and queued messages are never lost on upgrade. See DATABASE_SCHEMA.md for the
 * documented upgrade procedure and an example.
 */
object ResqNetMigrations {

    /**
     * v1 → v2: chat location metadata, retention archive flags, the SOS cancellation audit table and
     * the local rescue trust table. Only additive statements, so no existing record can be lost.
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `locationAccuracyMeters` REAL")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `locationTimestamp` INTEGER")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `locationIsStale` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `archived` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `archived` INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sos_cancellations` (" +
                    "`id` TEXT NOT NULL, `sosId` TEXT NOT NULL, `cancelledBy` TEXT NOT NULL, " +
                    "`cancelledByName` TEXT NOT NULL, `reason` TEXT, `createdAt` INTEGER NOT NULL, " +
                    "`receivedAt` INTEGER, `isMine` INTEGER NOT NULL, `deliveryStatus` TEXT NOT NULL, " +
                    "`acknowledgedAt` INTEGER, `acknowledgedByName` TEXT, PRIMARY KEY(`id`))"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sos_cancellations_sosId` " +
                    "ON `sos_cancellations` (`sosId`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sos_cancellations_createdAt` " +
                    "ON `sos_cancellations` (`createdAt`)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `rescue_trust` (" +
                    "`deviceId` TEXT NOT NULL, `displayName` TEXT NOT NULL, `publicKey` TEXT NOT NULL, " +
                    "`role` TEXT NOT NULL, `issuedByDeviceId` TEXT NOT NULL, " +
                    "`issuedByName` TEXT NOT NULL, `issuedAt` INTEGER NOT NULL, `revokedAt` INTEGER, " +
                    "`note` TEXT, PRIMARY KEY(`deviceId`))"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_rescue_trust_publicKey` " +
                    "ON `rescue_trust` (`publicKey`)"
            )
        }
    }

    /**
     * v2 → v3: offline map pack metadata. Only one new table, so existing chats, SOS alerts and
     * keys are untouched. The tiles themselves stay outside the database in MBTiles files.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `map_packs` (" +
                    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `north` REAL NOT NULL, " +
                    "`south` REAL NOT NULL, `east` REAL NOT NULL, `west` REAL NOT NULL, " +
                    "`minZoom` INTEGER NOT NULL, `maxZoom` INTEGER NOT NULL, " +
                    "`tileCount` INTEGER NOT NULL, `downloadedTiles` INTEGER NOT NULL, " +
                    "`sizeBytes` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "`completedAt` INTEGER, `source` TEXT NOT NULL, " +
                    "`formatVersion` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                    "`verified` INTEGER NOT NULL, `fileName` TEXT NOT NULL, `error` TEXT, " +
                    "PRIMARY KEY(`id`))"
            )
        }
    }

    /**
     * v3 → v4: emergency location packet fields on SOS alerts (altitude, vertical accuracy, speed,
     * bearing, battery, GPS availability, location sequence and last update time). Only additive
     * columns with defaults, so existing alerts and all other tables are untouched.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `altitudeMeters` REAL")
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `verticalAccuracyMeters` REAL")
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `speedMps` REAL")
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `bearingDegrees` REAL")
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `batteryPercent` INTEGER")
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `gpsAvailable` INTEGER")
            db.execSQL(
                "ALTER TABLE `sos_alerts` ADD COLUMN `locationSequence` INTEGER NOT NULL DEFAULT 0"
            )
            db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `locationUpdatedAt` INTEGER")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}
