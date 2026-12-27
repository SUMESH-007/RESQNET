package com.resqnet.ui.screens.chat

import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MessageType
import com.resqnet.location.IncomingLocationRules
import com.resqnet.location.LocationRequestRules
import com.resqnet.location.LocationProviderKind
import com.resqnet.ui.components.chatDeliveryLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Automated cases for the intermittent Chat crash and its recovery states.
 * These run on the JVM and cover the rules that the Chat screen and ViewModel use.
 */
class ChatResilienceTest {

    private fun message(
        id: String,
        conversationKey: String = "device-1",
        body: String = "hello",
        createdAt: Long = 100L,
        status: DeliveryStatus = DeliveryStatus.QUEUED,
        isMine: Boolean = true
    ) = MessageEntity(
        id = id,
        conversationKey = conversationKey,
        senderId = if (isMine) "me" else "peer",
        senderName = "Peer",
        recipientId = conversationKey,
        type = MessageType.CHAT,
        body = body,
        createdAt = createdAt,
        ttl = 5,
        status = status,
        isMine = isMine
    )

    @Test
    fun `chat with no conversation opens with a valid empty list`() {
        val result = Result.success(emptyList<MessageEntity>())
        assertEquals(emptyList<MessageEntity>(), ChatResilienceRules.messagesOrEmpty(result))
        assertTrue(ChatConversationRules.summarize(emptyList(), emptyMap()).isEmpty())
        assertEquals(-1, ChatResilienceRules.scrollTarget(0))
    }

    @Test
    fun `chat with no connected device keeps waiting for connection wording`() {
        assertEquals("Waiting for connection", chatDeliveryLabel(DeliveryStatus.QUEUED, false))
        assertEquals("Queued · sending", chatDeliveryLabel(DeliveryStatus.QUEUED, true))
        assertFalse(ChatConversationRules.isKnown("device-1", emptyMap()))
        assertEquals("Unknown device", ChatConversationRules.peerName("device-1", emptyMap()))
        val state = ChatConversationRules.summarize(
            listOf(message("m1", status = DeliveryStatus.QUEUED)),
            emptyMap()
        ).single()
        assertEquals(1, state.pending)
        assertEquals("Unknown device", state.peerName)
    }

    @Test
    fun `approximate location permission only never requests gps`() {
        assertEquals(
            listOf(LocationProviderKind.NETWORK),
            LocationRequestRules.providerSequence(gpsEnabled = true, networkEnabled = true, fineGranted = false)
        )
        assertEquals(
            "Approximate location only",
            ChatResilienceRules.locationStatusLabel(
                permissionGranted = true,
                fineGranted = false,
                serviceEnabled = true
            )
        )
        assertTrue(
            ChatResilienceRules.locationUnavailableMessage(
                permissionGranted = true,
                fineGranted = false,
                serviceEnabled = true
            ).contains("approximate")
        )
    }

    @Test
    fun `precise location permission requests gps first`() {
        assertEquals(
            listOf(LocationProviderKind.GPS, LocationProviderKind.NETWORK),
            LocationRequestRules.providerSequence(gpsEnabled = true, networkEnabled = true, fineGranted = true)
        )
        assertEquals(
            "Precise location",
            ChatResilienceRules.locationStatusLabel(
                permissionGranted = true,
                fineGranted = true,
                serviceEnabled = true
            )
        )
    }

    @Test
    fun `location permission denied opens chat with a clear message`() {
        assertTrue(
            ChatResilienceRules.locationStatusLabel(
                permissionGranted = false,
                fineGranted = false,
                serviceEnabled = true
            ).contains("not granted")
        )
        assertTrue(
            ChatResilienceRules.locationUnavailableMessage(
                permissionGranted = false,
                fineGranted = false,
                serviceEnabled = true
            ).contains("Chat messages still work")
        )
        assertTrue(LocationRequestRules.providerCandidates(fineGranted = false).none { it == "gps" })
    }

    @Test
    fun `gps unavailable does not crash chat and gives a reason`() {
        assertNull(
            LocationRequestRules.providerFor(
                gpsEnabled = false,
                networkEnabled = false,
                fineGranted = true
            )
        )
        assertEquals(
            "Location services are off",
            ChatResilienceRules.locationStatusLabel(
                permissionGranted = true,
                fineGranted = true,
                serviceEnabled = false
            )
        )
        assertTrue(
            ChatResilienceRules.locationUnavailableMessage(
                permissionGranted = true,
                fineGranted = true,
                serviceEnabled = false
            ).contains("Location services are off")
        )
    }

    @Test
    fun `database loading failure becomes a retry state and an empty list`() {
        val error = IllegalStateException("database unavailable")
        val result = Result.failure<List<MessageEntity>>(error)
        assertTrue(ChatResilienceRules.messagesOrEmpty(result).isEmpty())
        val text = ChatResilienceRules.loadErrorMessage(error)
        assertTrue(text.contains("Retry"))
        assertTrue(text.contains("Nothing was deleted"))
        assertTrue(ChatResilienceRules.isRetryAvailable(result.isFailure))
        assertFalse(
            ChatResilienceRules.isRetryAvailable(Result.success(emptyList<MessageEntity>()).isFailure)
        )
        assertEquals(0, ChatResilienceRules.scrollTarget(1))
    }

    @Test
    fun `invalid incoming message and invalid coordinates are rejected safely`() {
        val codec = com.resqnet.mesh.MeshEnvelopeCodec()
        assertNull(codec.decodeChat("not-json"))
        assertNull(codec.decodeChat(""))
        assertNull(codec.decodeSos("{broken"))
        val invalid = IncomingLocationRules.sanitize(
            latitude = Double.NaN,
            longitude = 77.5,
            accuracyMeters = -1f,
            fixTime = -5L,
            markedStale = false
        )
        assertFalse(invalid.hasCoordinates)
        assertNull(invalid.latitude)
        assertNull(invalid.longitude)
        assertNull(invalid.accuracyMeters)
        assertNull(invalid.fixTime)
        val conversations = ChatConversationRules.summarize(
            listOf(message("m1", conversationKey = "", body = "[encrypted message unavailable on this device]")),
            emptyMap()
        )
        assertEquals(1, conversations.size)
        assertTrue(conversations.single().isBroadcast)
    }

    @Test
    fun `peer disconnect during chat initialization keeps the screen state usable`() {
        val connected = ChatConversationRules.summarize(
            listOf(message("m1", isMine = false, body = "are you safe?", status = DeliveryStatus.RECEIVED)),
            mapOf("device-1" to "Phone A")
        ).single()
        val disconnected = ChatConversationRules.summarize(
            listOf(message("m1", isMine = false, body = "are you safe?", status = DeliveryStatus.RECEIVED)),
            emptyMap()
        ).single()
        assertEquals("Phone A", connected.peerName)
        assertEquals("Unknown device", disconnected.peerName)
        assertFalse(ChatConversationRules.isKnown("device-1", emptyMap()))
        assertEquals("Received", chatDeliveryLabel(DeliveryStatus.RECEIVED, false))
    }

    @Test
    fun `repeated navigation and duplicate rows cannot create duplicate list keys`() {
        assertEquals("device-1", ChatConversationRules.peerKey(" device-1 "))
        assertEquals("device-1", ChatConversationRules.peerKey("device-1"))
        assertTrue(ChatResilienceRules.sameConversation("device-1", "device-1"))
        assertFalse(ChatResilienceRules.sameConversation("device-1", "device-2"))
        val messages = listOf(message("m1"), message("m1", body = "duplicate"), message("m2"))
        val unique = ChatResilienceRules.uniqueMessages(messages)
        assertEquals(2, unique.size)
        assertEquals(listOf("m1", "m2"), unique.map { it.id })
    }

    @Test
    fun `lifecycle cancellation is rethrown and not hidden as an error`() = runBlocking {
        var reported = false
        try {
            ChatResilienceRules.runGuarded<Unit>(
                block = { throw CancellationException("screen left") },
                onError = { reported = true }
            )
            fail("CancellationException must propagate")
        } catch (expected: CancellationException) {
            // expected: the ViewModel coroutine still cancels normally
        }
        assertFalse(reported)

        var failure: Exception? = null
        val value = ChatResilienceRules.runGuarded(
            block = { throw IllegalStateException("provider missing") },
            onError = { failure = it }
        )
        assertNull(value)
        assertTrue(failure is IllegalStateException)
    }

    @Test
    fun `screen recreation restores a safe peer key and clamped scroll position`() {
        assertEquals(ChatConversationRules.BROADCAST_KEY, ChatConversationRules.peerKey(null))
        assertTrue(ChatConversationRules.isValid(null) == false)
        assertEquals(2, ChatResilienceRules.scrollTarget(3))
        assertEquals(-1, ChatResilienceRules.scrollTarget(0))
    }
}
