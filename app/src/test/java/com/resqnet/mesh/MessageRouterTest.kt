package com.resqnet.mesh

import com.resqnet.core.MeshConstants
import com.resqnet.data.model.TransportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRouterTest {

    private val router = MessageRouter()

    private fun envelope(
        id: String = "env-1",
        originId: String = "device-a",
        destinationId: String = MeshConstants.BROADCAST_DESTINATION,
        ttl: Int = 5,
        hopCount: Int = 0,
        path: List<String> = emptyList(),
        createdAt: Long = 1_000L,
        expiresAt: Long = System.currentTimeMillis() + 60_000L,
        payload: String = "ciphertext",
        signature: String = "signature",
        protocolVersion: Int = MeshConstants.PROTOCOL_VERSION
    ) = MeshEnvelope(
        protocolVersion = protocolVersion,
        id = id,
        originId = originId,
        originName = "Alice",
        originRole = "CITIZEN",
        originPublicKey = "pk",
        destinationId = destinationId,
        kind = "CHAT",
        refId = "msg-1",
        createdAt = createdAt,
        expiresAt = expiresAt,
        priority = "MEDIUM",
        ttl = ttl,
        hopCount = hopCount,
        path = path,
        payload = payload,
        signature = signature
    )

    @Test
    fun `forward targets skip sender, self, origin and visited nodes`() {
        val peers = listOf(
            PeerEndpoint("device-b", TransportType.BLUETOOTH),
            PeerEndpoint("device-c", TransportType.WIFI_DIRECT),
            PeerEndpoint("device-a", TransportType.BLUETOOTH),
            PeerEndpoint("me", TransportType.WIFI_DIRECT),
            PeerEndpoint("device-d", TransportType.BLUETOOTH)
        )
        val targets = router.forwardTargets(
            envelope = envelope(path = listOf("device-d")),
            peers = peers,
            excludePeerId = "device-b",
            myDeviceId = "me"
        )
        assertEquals(listOf("device-c"), targets.map { it.peerId })
    }

    @Test
    fun `duplicate endpoints on two transports collapse to one target`() {
        val peers = listOf(
            PeerEndpoint("device-b", TransportType.BLUETOOTH),
            PeerEndpoint("device-b", TransportType.WIFI_DIRECT)
        )
        assertEquals(1, router.forwardTargets(envelope(), peers).size)
    }

    @Test
    fun `expired ttl produces no targets`() {
        val peers = listOf(PeerEndpoint("device-b", TransportType.BLUETOOTH))
        assertTrue(router.forwardTargets(envelope(ttl = 0), peers).isEmpty())
    }

    @Test
    fun `next hop decrements ttl, increments hops and appends path`() {
        val next = router.nextHop(envelope(ttl = 4, hopCount = 1, path = listOf("device-b")), "me")
        assertEquals(3, next.ttl)
        assertEquals(2, next.hopCount)
        assertEquals(listOf("device-b", "me"), next.path)
    }

    @Test
    fun `addressed to me covers broadcast and direct destination`() {
        assertTrue(router.isAddressedToMe(envelope(), "me"))
        assertTrue(router.isAddressedToMe(envelope(destinationId = "me"), "me"))
        assertFalse(router.isAddressedToMe(envelope(destinationId = "other"), "me"))
    }

    @Test
    fun `valid envelope passes structural validation`() {
        assertTrue(router.isValid(envelope(), "me"))
    }

    @Test
    fun `foreign protocol version is rejected`() {
        assertFalse(router.isValid(envelope(protocolVersion = 99), "me"))
    }

    @Test
    fun `expired envelope is rejected`() {
        val now = System.currentTimeMillis()
        assertFalse(
            router.isValid(
                envelope(createdAt = now - 10_000L, expiresAt = now - 1_000L),
                "me"
            )
        )
    }

    @Test
    fun `envelope that already visited me is rejected`() {
        assertFalse(router.isValid(envelope(path = listOf("device-b", "me")), "me"))
    }

    @Test
    fun `envelope missing a signature is rejected`() {
        assertFalse(router.isValid(envelope(signature = ""), "me"))
    }

    @Test
    fun `forwarding requires auto-forward and remaining hops`() {
        assertTrue(router.canForward(envelope(ttl = 3), autoForward = true))
        assertFalse(router.canForward(envelope(ttl = 3), autoForward = false))
        assertFalse(router.canForward(envelope(ttl = 1), autoForward = true))
    }

    @Test
    fun `a repeated data envelope is acknowledged again`() {
        assertTrue(
            AcknowledgementRules.shouldReacknowledge(
                isDuplicate = true,
                kind = "CHAT",
                addressedToMe = true
            )
        )
        assertTrue(AcknowledgementRules.shouldReacknowledge(true, "SOS", true))
    }

    @Test
    fun `acks, foreign envelopes and first copies are never re-acknowledged`() {
        assertFalse(AcknowledgementRules.shouldReacknowledge(true, "ACKNOWLEDGEMENT", true))
        assertFalse(AcknowledgementRules.shouldReacknowledge(true, "CHAT", false))
        assertFalse(AcknowledgementRules.shouldReacknowledge(false, "CHAT", true))
    }

    @Test
    fun `path never exceeds the hop limit`() {
        val longPath = (1..MeshConstants.MAX_TTL).map { "peer-$it" }
        val next = router.nextHop(envelope(path = longPath), "me")
        assertEquals(MeshConstants.MAX_TTL, next.path.size)
        assertEquals("me", next.path.last())
    }
}
