package com.resqnet.ui.screens.chat

import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MessageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat screens must survive an empty database, a missing navigation argument and a peer that is
 * not in the local directory. These tests cover exactly those rules.
 */
class ChatConversationRulesTest {

    private fun message(
        id: String,
        conversationKey: String,
        body: String,
        createdAt: Long,
        isMine: Boolean = true,
        status: DeliveryStatus = DeliveryStatus.QUEUED,
        senderName: String = "Peer"
    ) = MessageEntity(
        id = id,
        conversationKey = conversationKey,
        senderId = if (isMine) "me" else "peer",
        senderName = senderName,
        recipientId = conversationKey,
        type = MessageType.CHAT,
        body = body,
        createdAt = createdAt,
        ttl = 5,
        status = status,
        isMine = isMine
    )

    @Test
    fun `no conversations yet produces an empty list`() {
        val conversations = ChatConversationRules.summarize(emptyList(), emptyMap())
        assertTrue(conversations.isEmpty())
    }

    @Test
    fun `missing navigation argument falls back to the broadcast channel`() {
        assertEquals(ChatConversationRules.BROADCAST_KEY, ChatConversationRules.peerKey(null))
        assertEquals(ChatConversationRules.BROADCAST_KEY, ChatConversationRules.peerKey(""))
        assertEquals(ChatConversationRules.BROADCAST_KEY, ChatConversationRules.peerKey("   "))
    }

    @Test
    fun `missing navigation argument is reported as invalid`() {
        assertFalse(ChatConversationRules.isValid(null))
        assertFalse(ChatConversationRules.isValid("  "))
        assertTrue(ChatConversationRules.isValid("device-1"))
    }

    @Test
    fun `a device id is trimmed and used unchanged`() {
        assertEquals("device-1", ChatConversationRules.peerKey(" device-1 "))
    }

    @Test
    fun `broadcast channel is recognised and named`() {
        assertTrue(ChatConversationRules.isBroadcast(ChatConversationRules.BROADCAST_KEY))
        assertFalse(ChatConversationRules.isBroadcast("device-1"))
        assertEquals(
            "Broadcast channel",
            ChatConversationRules.peerName(ChatConversationRules.BROADCAST_KEY, emptyMap())
        )
    }

    @Test
    fun `a peer outside the local directory keeps a safe name`() {
        assertEquals(
            ChatConversationRules.UNKNOWN_NAME,
            ChatConversationRules.peerName("gone", emptyMap())
        )
        assertFalse(ChatConversationRules.isKnown("gone", emptyMap()))
        assertEquals("Tester B", ChatConversationRules.peerName("device-2", mapOf("device-2" to "Tester B")))
        assertTrue(ChatConversationRules.isKnown("device-2", mapOf("device-2" to "Tester B")))
    }

    @Test
    fun `messages are grouped per device with the newest body first`() {
        val messages = listOf(
            message("m1", "device-1", "older", createdAt = 100),
            message("m2", "device-1", "newer", createdAt = 300),
            message("m3", "device-2", "other", createdAt = 200)
        )

        val conversations = ChatConversationRules.summarize(
            messages,
            mapOf("device-1" to "Tester A", "device-2" to "Tester B")
        )

        assertEquals(2, conversations.size)
        assertEquals("device-1", conversations[0].peerId)
        assertEquals("newer", conversations[0].lastBody)
        assertEquals(300, conversations[0].lastAt)
        assertEquals("Tester A", conversations[0].peerName)
        assertEquals("other", conversations[1].lastBody)
    }

    @Test
    fun `queued and failed counts only look at own messages`() {
        val messages = listOf(
            message("m1", "device-1", "queued", createdAt = 100),
            message("m2", "device-1", "failed", createdAt = 200, status = DeliveryStatus.FAILED),
            message("m3", "device-1", "inbound", createdAt = 300, isMine = false, status = DeliveryStatus.RECEIVED)
        )

        val conversation = ChatConversationRules.summarize(messages, emptyMap()).single()

        assertEquals(1, conversation.pending)
        assertEquals(1, conversation.failed)
        assertEquals("inbound", conversation.lastBody)
        assertFalse(conversation.isBroadcast)
    }

    @Test
    fun `repeated location taps are ignored while a share sheet is busy or a send is running`() {
        assertTrue(ChatSendRules.canStartLocationShare(sending = false, busyShareSheet = false))
        assertFalse(ChatSendRules.canStartLocationShare(sending = true, busyShareSheet = false))
        assertFalse(ChatSendRules.canStartLocationShare(sending = false, busyShareSheet = true))
        assertFalse(ChatSendRules.canStartLocationShare(sending = true, busyShareSheet = true))
    }

    @Test
    fun `a stored message with a blank conversation key never crashes the list`() {
        val conversations = ChatConversationRules.summarize(
            listOf(message("m1", "", "orphan", createdAt = 10)),
            emptyMap()
        )

        assertEquals(1, conversations.size)
        assertTrue(conversations[0].isBroadcast)
        assertEquals(ChatConversationRules.BROADCAST_KEY, conversations[0].peerId)
    }
}
