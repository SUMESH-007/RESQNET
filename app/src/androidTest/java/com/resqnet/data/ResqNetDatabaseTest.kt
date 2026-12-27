package com.resqnet.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.resqnet.data.database.ResqNetDatabase
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.database.entity.SeenEnvelopeEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MessageType
import com.resqnet.data.model.Priority
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import com.resqnet.data.model.UserRole
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a device or emulator. Verifies that the version-1 schema is created by Room and that the
 * DAO queries the app relies on (SOS lifecycle, chat ordering, duplicate cache) behave as expected.
 */
@RunWith(AndroidJUnit4::class)
class ResqNetDatabaseTest {

    private lateinit var db: ResqNetDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ResqNetDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun sos(id: String, createdAt: Long, status: SosStatus = SosStatus.NEW) = SosAlertEntity(
        id = id,
        senderId = "device-a",
        senderName = "Alice",
        senderRole = UserRole.CITIZEN,
        category = SosCategory.TRAPPED,
        description = "Trapped on the second floor",
        latitude = 12.9716,
        longitude = 77.5946,
        locationAccuracyMeters = 8f,
        locationTimestamp = createdAt,
        createdAt = createdAt,
        ttl = 8,
        priority = Priority.CRITICAL,
        status = status,
        deliveryStatus = DeliveryStatus.QUEUED,
        isMine = true,
        updatedAt = createdAt
    )

    @Test
    fun sosAlertSurvivesStatusAndAssignmentUpdates() = runBlocking {
        val dao = db.sosDao()
        dao.upsert(sos("sos-1", System.currentTimeMillis()))

        val stored = dao.getById("sos-1")
        assertNotNull(stored)
        assertEquals(SosCategory.TRAPPED, stored!!.category)
        assertEquals(12.9716, stored.latitude!!, 0.00001)

        dao.updateStatus("sos-1", SosStatus.ACKNOWLEDGED, System.currentTimeMillis(), System.currentTimeMillis())
        dao.assign("sos-1", "device-v", "Volunteer Vic", SosStatus.RESCUE_ASSIGNED, System.currentTimeMillis())

        val updated = dao.getById("sos-1")!!
        assertEquals(SosStatus.RESCUE_ASSIGNED, updated.status)
        assertEquals("Volunteer Vic", updated.assignedToName)
        assertTrue(updated.acknowledgedAt != null)

        val all = dao.all()
        assertEquals(1, all.size)
    }

    @Test
    fun conversationFlowIsOrderedOldestFirst() = runBlocking {
        val dao = db.messageDao()
        val now = System.currentTimeMillis()
        listOf(
            "msg-b" to now + 2_000,
            "msg-a" to now,
            "msg-c" to now + 4_000
        ).forEach { (id, at) ->
            dao.upsert(
                MessageEntity(
                    id = id,
                    conversationKey = "device-peer",
                    senderId = "device-a",
                    senderName = "Alice",
                    recipientId = "device-peer",
                    type = MessageType.CHAT,
                    body = "Message $id",
                    createdAt = at,
                    ttl = 5,
                    status = DeliveryStatus.QUEUED,
                    isMine = true
                )
            )
        }

        val conversation = dao.observeConversation("device-peer").first()
        assertEquals(listOf("msg-a", "msg-b", "msg-c"), conversation.map { it.id })
        assertEquals(3, dao.pending().size)
    }

    @Test
    fun seenEnvelopeCacheSuppressesDuplicatesAcrossReads() = runBlocking {
        val dao = db.seenEnvelopeDao()
        assertFalse(dao.exists("env-1"))
        dao.insert(SeenEnvelopeEntity("env-1", "device-a", System.currentTimeMillis(), 0))
        // A second insert with the same primary key must be ignored, not throw.
        dao.insert(SeenEnvelopeEntity("env-1", "device-a", System.currentTimeMillis(), 1))
        assertTrue(dao.exists("env-1"))
        assertEquals(1, dao.count())

        dao.clear()
        assertEquals(0, dao.count())
    }

    @Test
    fun expiredBroadcastsAreRemovedByPrune() = runBlocking {
        val now = System.currentTimeMillis()
        val repo = com.resqnet.data.repository.BroadcastRepository(
            db.broadcastDao(),
            com.resqnet.data.repository.ContentProtection(com.resqnet.security.NoopSecretBox())
        )
        repo.createLocal(
            senderId = "device-a",
            senderName = "Alice",
            category = com.resqnet.data.model.BroadcastCategory.EVACUATION,
            content = "Move to the school",
            validForMs = -1_000L
        )
        repo.pruneExpired()
        assertTrue(db.broadcastDao().observeAll().first().isEmpty())
        assertTrue(now > 0)
    }
}
