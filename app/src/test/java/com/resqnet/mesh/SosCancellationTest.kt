package com.resqnet.mesh

import com.resqnet.data.model.MessageType
import com.resqnet.security.SosCancellationRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A cancellation must be authenticated as coming from the reporter of the alert. These tests pin the
 * payload contract and the three-way identity check the mesh applies before it changes an alert.
 */
class SosCancellationTest {

    private val codec = MeshEnvelopeCodec()

    @Test
    fun `cancellation payload survives encode and decode`() {
        val payload = SosCancellationPayload(
            sosId = "sos-123",
            cancelledBy = "dev-reporter",
            cancelledByName = "Ada",
            reason = "False alarm",
            cancelledAt = 1_700_000_000_000L
        )
        val decoded = codec.decodeSosCancellation(codec.encodeSosCancellation(payload))

        assertNotNull(decoded)
        assertEquals(payload, decoded)
    }

    @Test
    fun `cancellation without a reason still decodes`() {
        val json = """{"sosId":"sos-1","cancelledBy":"dev-a","cancelledByName":"A","cancelledAt":5}"""
        val decoded = codec.decodeSosCancellation(json)

        assertNotNull(decoded)
        assertEquals("sos-1", decoded!!.sosId)
        assertEquals(null, decoded.reason)
    }

    @Test
    fun `unknown fields from a future peer are ignored`() {
        val json = """{"sosId":"sos-1","cancelledBy":"dev-a","cancelledByName":"A",
            "cancelledAt":5,"futureFlag":true}"""
        assertNotNull(codec.decodeSosCancellation(json))
    }

    @Test
    fun `only the reporter can cancel an alert`() {
        assertTrue(SosCancellationRules.isAuthenticReporter("dev-a", "dev-a", "dev-a"))
        // A different device signs the envelope.
        assertFalse(SosCancellationRules.isAuthenticReporter("dev-a", "dev-b", "dev-b"))
        // The alert does not belong to the signer.
        assertFalse(SosCancellationRules.isAuthenticReporter("dev-a", "dev-b", "dev-a"))
        // The payload claims a sender that did not sign it.
        assertFalse(SosCancellationRules.isAuthenticReporter("dev-a", "dev-a", "dev-b"))
        assertFalse(SosCancellationRules.isAuthenticReporter("", "", ""))
    }

    @Test
    fun `cancellation has its own envelope kind`() {
        assertEquals("SOS_CANCELLATION", MessageType.SOS_CANCELLATION.name)
        assertTrue(MessageType.entries.any { it.name == "SOS_CANCELLATION" })
    }
}
