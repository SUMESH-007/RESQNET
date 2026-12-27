package com.resqnet.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rescue state changes travel inside the chat payload so that v1 peers stay wire-compatible.
 * These tests pin both directions of that contract: the control block round-trips, and a payload
 * written by a peer that knows nothing about it still decodes.
 */
class RescueControlPayloadTest {

    private val codec = MeshEnvelopeCodec()

    @Test
    fun `control block survives encode and decode`() {
        val control = RescueControlPayload(
            sosId = "sos-123",
            action = RescueControlPayload.ASSIGNED,
            actorName = "Coordinator Ada",
            actorRole = "COORDINATOR",
            status = "RESCUE_ASSIGNED",
            targetId = "device-volunteer",
            targetName = "Volunteer Bo",
            note = "Assigned by Coordinator Ada"
        )
        val encoded = codec.encodeChat(ChatPayload(text = "RESQNET ASSIGNMENT …", control = control))
        val decoded = codec.decodeChat(encoded)

        assertNotNull(decoded)
        assertEquals("RESQNET ASSIGNMENT …", decoded!!.text)
        val roundTripped = decoded.control
        assertNotNull(roundTripped)
        assertEquals(control, roundTripped)
    }

    @Test
    fun `payload written without a control block still decodes`() {
        // This is the exact shape an older RESQNET peer produces.
        val legacy = """{"text":"plain offline message","latitude":null,"longitude":null}"""
        val decoded = codec.decodeChat(legacy)

        assertNotNull(decoded)
        assertEquals("plain offline message", decoded!!.text)
        assertNull(decoded.control)
    }

    @Test
    fun `unknown fields from a future peer do not break decoding`() {
        val future = """{"text":"hello","control":{"sosId":"s1","action":"STATUS","actorName":"A",
            "actorRole":"VOLUNTEER","status":"RESCUING","futureField":42}}"""
        val decoded = codec.decodeChat(future)

        assertNotNull(decoded)
        assertNotNull(decoded!!.control)
        assertEquals(RescueControlPayload.STATUS, decoded.control!!.action)
        assertEquals("RESCUING", decoded.control!!.status)
    }

    @Test
    fun `control actions are the values the mesh applies`() {
        val actions = setOf(
            RescueControlPayload.ACKNOWLEDGED,
            RescueControlPayload.ASSIGNED,
            RescueControlPayload.STATUS,
            RescueControlPayload.NOTE
        )
        assertTrue(actions.all { it.isNotBlank() })
        assertEquals(4, actions.size)
    }
}
