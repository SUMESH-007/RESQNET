package com.resqnet.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Location messages reuse the encrypted chat payload. The extra fields must round-trip, and a payload
 * written by an older peer (no location metadata) must still decode.
 */
class ChatLocationPayloadTest {

    private val codec = MeshEnvelopeCodec()

    @Test
    fun `location metadata survives encode and decode`() {
        val payload = ChatPayload(
            text = "I am under the stairwell",
            latitude = 12.9716,
            longitude = 77.5946,
            accuracyMeters = 8.5f,
            locationTimestamp = 1_700_000_000_000L,
            locationIsStale = true
        )
        val decoded = codec.decodeChat(codec.encodeChat(payload))

        assertNotNull(decoded)
        assertEquals(payload, decoded)
        assertTrue(decoded!!.locationIsStale)
        assertEquals(8.5f, decoded.accuracyMeters)
    }

    @Test
    fun `older payload without location metadata still decodes`() {
        val legacy = """{"text":"plain offline message","latitude":null,"longitude":null}"""
        val decoded = codec.decodeChat(legacy)

        assertNotNull(decoded)
        assertEquals("plain offline message", decoded!!.text)
        assertNull(decoded.accuracyMeters)
        assertNull(decoded.locationTimestamp)
        assertFalse(decoded.locationIsStale)
    }

    @Test
    fun `live location flag and sequence survive encode and decode`() {
        val payload = ChatPayload(
            text = "Live location",
            latitude = 12.9716,
            longitude = 77.5946,
            accuracyMeters = 7f,
            locationTimestamp = 1_700_000_000_000L,
            liveLocation = true,
            locationSequence = 42L
        )
        val decoded = codec.decodeChat(codec.encodeChat(payload))

        assertNotNull(decoded)
        assertTrue(decoded!!.liveLocation)
        assertEquals(42L, decoded.locationSequence)
    }

    @Test
    fun `an older peer payload has live location off and no sequence`() {
        val legacy = """{"text":"hello","latitude":12.9,"longitude":77.5}"""
        val decoded = codec.decodeChat(legacy)

        assertNotNull(decoded)
        assertFalse(decoded!!.liveLocation)
        assertNull(decoded.locationSequence)
    }

    @Test
    fun `a message may carry coordinates without a rescue control block`() {
        val payload = ChatPayload(text = "Shared location", latitude = -33.86, longitude = 151.20)
        val decoded = codec.decodeChat(codec.encodeChat(payload))

        assertNotNull(decoded)
        assertNull(decoded!!.control)
        assertEquals(-33.86, decoded.latitude!!, 0.0)
        assertEquals(151.20, decoded.longitude!!, 0.0)
    }
}
