package com.resqnet.ui.components

import com.resqnet.data.model.DeliveryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDeliveryLabelTest {

    @Test
    fun `queued chat explains whether a peer is connected`() {
        assertEquals(
            "Waiting for connection",
            chatDeliveryLabel(DeliveryStatus.QUEUED, peerConnected = false)
        )
        assertEquals(
            "Queued · sending",
            chatDeliveryLabel(DeliveryStatus.QUEUED, peerConnected = true)
        )
    }

    @Test
    fun `sent is never worded as delivered`() {
        val sent = chatDeliveryLabel(DeliveryStatus.SENT, peerConnected = true)
        assertTrue(sent.contains("Sent"))
        assertTrue(sent.contains("awaiting acknowledgement"))
        assertTrue(!sent.startsWith("Delivered"))
    }

    @Test
    fun `only delivered uses the delivered wording`() {
        val delivered = chatDeliveryLabel(DeliveryStatus.DELIVERED, peerConnected = true)
        assertTrue(delivered.startsWith("Delivered"))
        assertTrue(delivered.contains("acknowledged"))
        assertTrue(!chatDeliveryLabel(DeliveryStatus.FAILED, true).startsWith("Delivered"))
    }

    @Test
    fun `forwarded and failed states are honest about acknowledgement`() {
        val forwarded = chatDeliveryLabel(DeliveryStatus.FORWARDED, peerConnected = true)
        assertTrue(forwarded.contains("Relayed"))
        assertTrue(forwarded.contains("awaiting acknowledgement"))
        assertTrue(!forwarded.startsWith("Delivered"))

        val failed = chatDeliveryLabel(DeliveryStatus.FAILED, peerConnected = true)
        assertTrue(failed.startsWith("Failed"))
        assertTrue(failed.contains("not delivered"))
    }

    @Test
    fun `received state is shown for inbound messages`() {
        assertEquals("Received", chatDeliveryLabel(DeliveryStatus.RECEIVED, peerConnected = false))
    }

    @Test
    fun `no non-delivered state is ever shown as delivered`() {
        DeliveryStatus.entries.filter { it != DeliveryStatus.DELIVERED }.forEach { status ->
            val label = chatDeliveryLabel(status, peerConnected = true)
            assertTrue("$status showed $label", !label.startsWith("Delivered"))
        }
    }
}
