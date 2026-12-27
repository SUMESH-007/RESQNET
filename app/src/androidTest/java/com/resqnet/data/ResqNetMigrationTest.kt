package com.resqnet.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.resqnet.data.database.ResqNetDatabase
import com.resqnet.data.database.ResqNetMigrations
import com.resqnet.data.database.entity.MapPackEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a device or emulator. Verifies the version 1 to 2 upgrade against the exported schema:
 * existing records survive, new columns receive their defaults, and opening the migrated file with
 * Room (which has no destructive fallback) keeps the data instead of recreating the database.
 *
 * The schema JSON files are packaged into the test APK by the `androidTest` assets source set in
 * app/build.gradle.kts.
 */
@RunWith(AndroidJUnit4::class)
class ResqNetMigrationTest {

    private val dbName = "resqnet-migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ResqNetDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    private fun seedVersionOne(): String {
        helper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO users (userId, displayName, role, pinHash, pinSalt, createdAt, updatedAt)
                VALUES ('device-self', 'Ada', 'CITIZEN', 'hash', 'salt', 1000, 1000)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO known_peers
                    (deviceId, displayName, role, publicKey, firstSeenAt, lastSeenAt, trustState, handshakeCount)
                VALUES ('device-peer', 'Grace', 'VOLUNTEER', 'peer-key', 100, 200, 'TRUSTED', 3)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO messages
                    (id, conversationKey, senderId, senderName, recipientId, type, body, latitude,
                     longitude, createdAt, receivedAt, ttl, hopCount, status, isMine, acknowledgedAt, failureReason)
                VALUES ('msg-1', 'peer:device-peer', 'device-self', 'Ada', 'device-peer', 'CHAT',
                        'hello offline world', 12.9716, 77.5946, 500, 600, 5, 1, 'DELIVERED', 1, 700, NULL)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO message_delivery_records
                    (messageId, peerId, transport, hopCount, state, recordedAt)
                VALUES ('msg-1', 'device-peer', 'BLUETOOTH', 1, 'DELIVERED', 800)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO sos_alerts
                    (id, senderId, senderName, senderRole, category, description, latitude, longitude,
                     locationAccuracyMeters, locationTimestamp, locationIsStale, createdAt, ttl, priority,
                     status, deliveryStatus, isMine, assignedTo, assignedToName, notes, updatedAt,
                     acknowledgedAt, hopCount)
                VALUES ('sos-1', 'device-self', 'Ada', 'CITIZEN', 'MEDICAL', 'Need insulin',
                        12.9716, 77.5946, 8.0, 900, 0, 1000, 8, 'CRITICAL', 'ACKNOWLEDGED', 'DELIVERED',
                        1, 'device-peer', 'Grace', 'On the way', 1100, 1050, 1)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO rescue_assignments
                    (id, sosId, assignedBy, assignedByName, assignedTo, assignedToName, status, note,
                     createdAt, updatedAt)
                VALUES ('assignment-1', 'sos-1', 'device-peer', 'Grace', 'device-peer', 'Grace',
                        'RESCUE_ASSIGNED', 'Bring insulin', 1050, 1100)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO outbox
                    (envelopeId, targetId, kind, refId, envelopeJson, createdAt, expiresAt, ttl, attempts,
                     lastAttemptAt, nextAttemptAt, state, lastError)
                VALUES ('env-1', 'device-peer', 'CHAT', 'msg-1', '{}', 500, 900, 5, 2, 700, 750, 'QUEUED', NULL)
                """.trimIndent()
            )
            close()
        }
        return dbName
    }

    @Test
    fun migrate1To2_keepsMessagesAlertsDeliveryRecordsAndOutbox() {
        seedVersionOne()

        val db = helper.runMigrationsAndValidate(
            dbName,
            2,
            true,
            ResqNetMigrations.MIGRATION_1_2
        )

        db.query("SELECT displayName, role FROM users").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Ada", cursor.getString(0))
            assertEquals("CITIZEN", cursor.getString(1))
        }

        db.query(
            "SELECT body, status, acknowledgedAt, locationIsStale, archived, " +
                "locationAccuracyMeters, locationTimestamp FROM messages"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("hello offline world", cursor.getString(0))
            assertEquals("DELIVERED", cursor.getString(1))
            assertEquals(700L, cursor.getLong(2))
            assertEquals(0, cursor.getInt(3))
            assertEquals(0, cursor.getInt(4))
            // A v1 message row had no attached location, so the two new nullable columns must stay
            // NULL rather than being filled with an invented fix.
            assertTrue(cursor.isNull(5))
            assertTrue(cursor.isNull(6))
        }

        db.query(
            "SELECT description, status, deliveryStatus, archived, assignedToName FROM sos_alerts"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Need insulin", cursor.getString(0))
            assertEquals("ACKNOWLEDGED", cursor.getString(1))
            assertEquals("DELIVERED", cursor.getString(2))
            assertEquals(0, cursor.getInt(3))
            assertEquals("Grace", cursor.getString(4))
        }

        db.query(
            "SELECT messageId, peerId, state, recordedAt FROM message_delivery_records"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("msg-1", cursor.getString(0))
            assertEquals("device-peer", cursor.getString(1))
            assertEquals("DELIVERED", cursor.getString(2))
            assertEquals(800L, cursor.getLong(3))
        }

        db.query(
            "SELECT id, sosId, assignedToName, status, note FROM rescue_assignments"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("assignment-1", cursor.getString(0))
            assertEquals("sos-1", cursor.getString(1))
            assertEquals("Grace", cursor.getString(2))
            assertEquals("RESCUE_ASSIGNED", cursor.getString(3))
            assertEquals("Bring insulin", cursor.getString(4))
        }

        db.query("SELECT envelopeId, refId, state, attempts FROM outbox").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("env-1", cursor.getString(0))
            assertEquals("msg-1", cursor.getString(1))
            assertEquals("QUEUED", cursor.getString(2))
            assertEquals(2, cursor.getInt(3))
        }

        db.query("SELECT COUNT(*) FROM sos_cancellations").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM rescue_trust").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.close()
    }

    /** A version 2 database with one row in each of the tables that existed before map packs. */
    private fun seedVersionTwo(): String {
        helper.createDatabase(dbName, 2).apply {
            execSQL(
                """
                INSERT INTO users (userId, displayName, role, pinHash, pinSalt, createdAt, updatedAt)
                VALUES ('device-self', 'Ada', 'CITIZEN', 'hash', 'salt', 1000, 1000)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO messages
                    (id, conversationKey, senderId, senderName, recipientId, type, body,
                     createdAt, receivedAt, ttl, hopCount, status, isMine,
                     locationAccuracyMeters, locationTimestamp, locationIsStale, archived)
                VALUES ('msg-2', 'peer:device-peer', 'device-peer', 'Grace', 'device-self', 'CHAT',
                        'on my way', 500, 600, 5, 1, 'RECEIVED', 0, 9.0, 480, 0, 0)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO sos_alerts
                    (id, senderId, senderName, senderRole, category, description, latitude, longitude,
                     locationAccuracyMeters, locationTimestamp, locationIsStale, createdAt, ttl, priority,
                     status, deliveryStatus, isMine, assignedTo, assignedToName, notes, updatedAt,
                     acknowledgedAt, hopCount, archived)
                VALUES ('sos-2', 'device-self', 'Ada', 'CITIZEN', 'FIRE', 'Smoke in the stairwell',
                        12.9716, 77.5946, 8.0, 900, 0, 1000, 8, 'CRITICAL', 'NEW', 'RECEIVED',
                        1, NULL, NULL, NULL, 1100, NULL, 1, 0)
                """.trimIndent()
            )
            close()
        }
        return dbName
    }

    @Test
    fun migrate2To3_createsMapPackTableAndKeepsUserData() {
        seedVersionTwo()

        val db = helper.runMigrationsAndValidate(
            dbName,
            3,
            true,
            ResqNetMigrations.MIGRATION_2_3
        )

        db.query("SELECT displayName FROM users").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Ada", cursor.getString(0))
        }
        db.query("SELECT body, status, archived FROM messages WHERE id = 'msg-2'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("on my way", cursor.getString(0))
            assertEquals("RECEIVED", cursor.getString(1))
            assertEquals(0, cursor.getInt(2))
        }
        db.query("SELECT description, status FROM sos_alerts WHERE id = 'sos-2'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Smoke in the stairwell", cursor.getString(0))
            assertEquals("NEW", cursor.getString(1))
        }

        // The new table exists, is empty, and accepts a map pack row with every column present.
        db.query("SELECT COUNT(*) FROM map_packs").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.execSQL(
            """
            INSERT INTO map_packs
                (id, name, north, south, east, west, minZoom, maxZoom, tileCount, downloadedTiles,
                 sizeBytes, createdAt, completedAt, source, formatVersion, status, verified, fileName, error)
            VALUES ('pack-1', 'Bengaluru', 13.1, 12.85, 77.75, 77.45, 10, 15, 120, 120,
                    4096, 1000, 1100, 'OpenStreetMap', 1, 'COMPLETE', 1, 'pack-1.mbtiles', NULL)
            """.trimIndent()
        )
        db.query(
            "SELECT name, minZoom, maxZoom, tileCount, status, verified FROM map_packs"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Bengaluru", cursor.getString(0))
            assertEquals(10, cursor.getInt(1))
            assertEquals(15, cursor.getInt(2))
            assertEquals(120, cursor.getInt(3))
            assertEquals("COMPLETE", cursor.getString(4))
            assertEquals(1, cursor.getInt(5))
        }
        db.close()
    }

    @Test
    fun migratedFileFromVersionOneReachesVersionThreeWithRoom() {
        seedVersionOne()
        helper.runMigrationsAndValidate(
            dbName,
            3,
            true,
            ResqNetMigrations.MIGRATION_1_2,
            ResqNetMigrations.MIGRATION_2_3
        ).close()

        val room = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ResqNetDatabase::class.java,
            dbName
        )
            .addMigrations(*ResqNetMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                assertEquals(1, room.messageDao().all().size)
                assertEquals(1, room.sosDao().all().size)
                assertEquals(0, room.mapPackDao().all().size)

                room.mapPackDao().upsert(
                    MapPackEntity(
                        id = "pack-room",
                        name = "Bengaluru",
                        north = 13.1,
                        south = 12.85,
                        east = 77.75,
                        west = 77.45,
                        minZoom = 10,
                        maxZoom = 15,
                        tileCount = 120,
                        downloadedTiles = 120,
                        sizeBytes = 4096L,
                        createdAt = 1000L,
                        completedAt = 1100L,
                        status = MapPackEntity.STATUS_COMPLETE,
                        verified = true,
                        fileName = "pack-room.mbtiles"
                    )
                )
                val stored = room.mapPackDao().all()
                assertEquals(1, stored.size)
                assertEquals("Bengaluru", stored.first().name)
                assertTrue(stored.first().isComplete)
                // The old records are still readable next to the new table.
                assertEquals("hello offline world", room.messageDao().all().first().body)
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun migratedFile_staysReadableThroughRoomWithoutDestructiveFallback() {
        seedVersionOne()
        helper.runMigrationsAndValidate(dbName, 2, true, ResqNetMigrations.MIGRATION_1_2).close()

        val room = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ResqNetDatabase::class.java,
            dbName
        )
            .addMigrations(*ResqNetMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val messages = room.messageDao().all()
                assertEquals(1, messages.size)
                assertEquals("hello offline world", messages.first().body)
                assertEquals(false, messages.first().archived)
                assertEquals(false, messages.first().locationIsStale)

                val alerts = room.sosDao().all()
                assertEquals(1, alerts.size)
                assertEquals("Need insulin", alerts.first().description)
                assertEquals(false, alerts.first().archived)

                val assignments = room.rescueDao().forSos("sos-1")
                assertEquals(1, assignments.size)
                assertEquals("Grace", assignments.first().assignedToName)
                assertEquals("Bring insulin", assignments.first().note)

                assertTrue(room.outboxDao().pendingCount() >= 0)
                assertEquals(0, room.sosCancellationDao().all().size)
                assertEquals(0, room.rescueTrustDao().all().size)
            }
        } finally {
            room.close()
        }
    }
}
