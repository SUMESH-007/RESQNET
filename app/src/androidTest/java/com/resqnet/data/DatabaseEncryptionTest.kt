package com.resqnet.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.resqnet.data.database.DatabaseProtection
import com.resqnet.data.database.ResqNetDatabase
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.database.entity.RescueAssignmentEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.database.entity.UserEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MessageType
import com.resqnet.data.model.Priority
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import com.resqnet.data.model.UserRole
import com.resqnet.security.DatabaseKeyStore
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteDatabase as SqlCipherDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Runs on a device or emulator. Verifies the SQLCipher whole-database encryption:
 *  - a plaintext database is converted in place with every row and the schema version preserved,
 *  - the converted file cannot be read without the passphrase,
 *  - the Keystore wrapper is stable and never stores the passphrase as plaintext,
 *  - an interrupted conversion falls back to the plaintext file instead of losing data.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "resqnet-encryption-test.db"
    private val passphrase = "UnitTestPassphrase-32-Bytes-ABCDEFGH".toByteArray(Charsets.US_ASCII)

    private val databaseFile: File get() = context.getDatabasePath(dbName)
    private val backupFile: File get() = File(databaseFile.parentFile, dbName + ".plaintext-bak")
    private val markerFile: File get() = File(databaseFile.parentFile, dbName + ".migrating")

    @Before
    fun setUp() {
        System.loadLibrary("sqlcipher")
        deleteTestFiles()
    }

    @After
    fun tearDown() = deleteTestFiles()

    @Test
    fun plaintextDatabaseIsEncryptedAndStaysReadableThroughRoom() = runBlocking {
        seedPlaintextDatabase()
        assertTrue("fixture should start as plaintext", DatabaseProtection.isPlaintextFile(databaseFile))

        assertTrue(DatabaseProtection.encryptExistingFile(databaseFile, passphrase))
        assertFalse("the file must not keep the SQLite header", DatabaseProtection.isPlaintextFile(databaseFile))
        assertFalse("no plaintext backup may be left behind", backupFile.exists())
        assertFalse("the migration marker must be cleared", markerFile.exists())

        val encrypted = Room.databaseBuilder(context, ResqNetDatabase::class.java, dbName)
            .openHelperFactory(SupportOpenHelperFactory(passphrase))
            .build()
        try {
            // The encrypted file keeps the schema version of the current database (3 after the
            // additive map pack migration), so no table is recreated when it is opened.
            assertEquals(3, encrypted.openHelper.readableDatabase.version)

            val user = encrypted.userDao().getActive()
            assertNotNull("the local user must survive encryption", user)
            assertEquals("Ada", user!!.displayName)

            val messages = encrypted.messageDao().all()
            assertEquals(1, messages.size)
            assertEquals("hello offline world", messages.first().body)
            assertEquals(12.9716, messages.first().latitude!!, 0.00001)

            val alerts = encrypted.sosDao().all()
            assertEquals(1, alerts.size)
            assertEquals("Need insulin", alerts.first().description)
            assertEquals("device-peer", alerts.first().assignedTo)

            val assignments = encrypted.rescueDao().forSos("sos-1")
            assertEquals(1, assignments.size)
            assertEquals("Bring insulin", assignments.first().note)
        } finally {
            encrypted.close()
        }
    }

    @Test
    fun encryptedFileCannotBeReadWithAnotherKey() {
        runBlocking { seedPlaintextDatabase() }
        assertTrue(DatabaseProtection.encryptExistingFile(databaseFile, passphrase))

        val wrongKey = "NotTheDatabasePassphrase-0000000000".toByteArray(Charsets.US_ASCII)
        val readable = runCatching {
            val db = SqlCipherDatabase.openDatabase(
                databaseFile.absolutePath,
                wrongKey,
                null,
                SqlCipherDatabase.OPEN_READONLY,
                null
            )
            try {
                db.rawQuery("SELECT COUNT(*) FROM sqlite_master", null).use { cursor ->
                    cursor.moveToFirst()
                    cursor.getInt(0)
                }
            } finally {
                runCatching { db.close() }
            }
        }
        assertTrue(
            "a wrong passphrase must not be able to read the encrypted database",
            readable.isFailure
        )
    }

    @Test
    fun databaseKeyIsStableAndStoredOnlyAsCiphertext() {
        val store = DatabaseKeyStore(context)
        val first = requireNotNull(store.passphraseOrNull()) { "a key must be created on first use" }
        val second = requireNotNull(store.passphraseOrNull()) { "a stored key must be reusable" }
        assertArrayEquals("the same installation must always derive the same key", first, second)
        assertEquals("Base64 of 32 random bytes", 44, first.size)

        val wrapped = store.wrappedKeyForDiagnostics()
        assertNotNull("the key must be persisted in wrapped form", wrapped)
        assertTrue("a wrapped key means the database may be encrypted", store.hasStoredKey())
        assertNotEquals(
            "the stored value must be ciphertext, not the passphrase",
            String(first, Charsets.US_ASCII),
            wrapped
        )
    }

    @Test
    fun interruptedMigrationRestoresThePlaintextDatabase() = runBlocking {
        seedPlaintextDatabase()

        // Simulate a process death after the plaintext file was moved aside but before the
        // encrypted file was installed: only the backup and the marker exist.
        assertTrue(databaseFile.renameTo(backupFile))
        markerFile.writeText("migrating:0")
        assertFalse(databaseFile.exists())

        assertTrue(DatabaseProtection.encryptExistingFile(databaseFile, passphrase))

        assertTrue("the database must exist again", databaseFile.exists())
        assertFalse(backupFile.exists())
        assertFalse(markerFile.exists())
        assertFalse(DatabaseProtection.isPlaintextFile(databaseFile))

        val encrypted = Room.databaseBuilder(context, ResqNetDatabase::class.java, dbName)
            .openHelperFactory(SupportOpenHelperFactory(passphrase))
            .build()
        try {
            val messages = encrypted.messageDao().all()
            assertEquals(1, messages.size)
            assertEquals("hello offline world", messages.first().body)
        } finally {
            encrypted.close()
        }
    }

    private suspend fun seedPlaintextDatabase() {
        val plain = Room.databaseBuilder(context, ResqNetDatabase::class.java, dbName).build()
        try {
            plain.userDao().upsert(
                UserEntity(
                    userId = "device-self",
                    displayName = "Ada",
                    role = UserRole.CITIZEN,
                    pinHash = "hash",
                    pinSalt = "salt",
                    createdAt = 1_000,
                    updatedAt = 1_000
                )
            )
            plain.messageDao().upsert(
                MessageEntity(
                    id = "msg-1",
                    conversationKey = "peer:device-peer",
                    senderId = "device-self",
                    senderName = "Ada",
                    recipientId = "device-peer",
                    type = MessageType.CHAT,
                    body = "hello offline world",
                    latitude = 12.9716,
                    longitude = 77.5946,
                    createdAt = 500,
                    ttl = 5,
                    status = DeliveryStatus.DELIVERED,
                    isMine = true
                )
            )
            plain.sosDao().upsert(
                SosAlertEntity(
                    id = "sos-1",
                    senderId = "device-self",
                    senderName = "Ada",
                    category = SosCategory.MEDICAL,
                    description = "Need insulin",
                    latitude = 12.9716,
                    longitude = 77.5946,
                    createdAt = 1_000,
                    ttl = 8,
                    priority = Priority.CRITICAL,
                    status = SosStatus.ACKNOWLEDGED,
                    deliveryStatus = DeliveryStatus.DELIVERED,
                    isMine = true,
                    assignedTo = "device-peer",
                    assignedToName = "Grace",
                    updatedAt = 1_100
                )
            )
            plain.rescueDao().insert(
                RescueAssignmentEntity(
                    id = "assignment-1",
                    sosId = "sos-1",
                    assignedBy = "device-peer",
                    assignedByName = "Grace",
                    assignedTo = "device-peer",
                    assignedToName = "Grace",
                    status = SosStatus.RESCUE_ASSIGNED,
                    note = "Bring insulin",
                    createdAt = 1_050,
                    updatedAt = 1_100
                )
            )
        } finally {
            plain.close()
        }
    }

    private fun deleteTestFiles() {
        listOf("", "-wal", "-shm", ".enc-tmp", ".plaintext-bak", ".migrating").forEach { suffix ->
            File(databaseFile.parentFile, dbName + suffix).delete()
        }
    }
}
