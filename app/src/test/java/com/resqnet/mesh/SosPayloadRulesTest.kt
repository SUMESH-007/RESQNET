package com.resqnet.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SosPayloadRulesTest {

    private val codec = MeshEnvelopeCodec()
    private val now = 1_700_000_000_000L

    private fun packet() = SosPayload(
        category = "MEDICAL",
        description = "Need help",
        latitude = 11.0168,
        longitude = 76.9558,
        accuracyMeters = 8f,
        locationTimestamp = now - 2_000,
        locationIsStale = false,
        packetVersion = 1,
        emergencyId = "sos-1",
        senderId = "dev-1",
        sequence = 3L,
        altitudeMeters = 411.5,
        verticalAccuracyMeters = 12f,
        speedMps = 1.4f,
        bearingDegrees = 42f,
        batteryPercent = 73,
        gpsAvailable = true,
        locationAgeMs = 2_000L
    )

    @Test
    fun `structured emergency location packet survives encode and decode`() {
        val decoded = codec.decodeSos(codec.encodeSos(packet()))
        assertNotNull(decoded)
        assertEquals(packet(), decoded)
        assertEquals("sos-1", decoded!!.emergencyId)
        assertEquals(3L, decoded.sequence)
        assertEquals(411.5, decoded.altitudeMeters!!, 0.0)
        assertEquals(73, decoded.batteryPercent)
        assertTrue(decoded.gpsAvailable == true)
    }

    @Test
    fun `older SOS payload without the new fields still decodes`() {
        val legacy = """{"category":"FIRE","description":"smoke","latitude":11.0,"longitude":76.9,"accuracyMeters":10.0,"locationTimestamp":1699999990000,"locationIsStale":false}"""
        val decoded = codec.decodeSos(legacy)
        assertNotNull(decoded)
        assertEquals("FIRE", decoded!!.category)
        assertEquals(1, decoded.packetVersion)
        assertEquals(0L, decoded.sequence)
        assertNull(decoded.altitudeMeters)
        assertNull(decoded.batteryPercent)
        assertTrue(SosPayloadRules.isValid(decoded, now))
    }

    @Test
    fun `invalid fields are dropped and valid fields stay`() {
        val dirty = packet().copy(
            latitude = 95.0,
            longitude = Double.NaN,
            accuracyMeters = -4f,
            batteryPercent = 250,
            altitudeMeters = Double.NaN,
            sequence = -9L,
            packetVersion = 9
        )
        val clean = SosPayloadRules.sanitize(dirty, now)
        assertNull(clean.latitude)
        assertNull(clean.longitude)
        assertNull(clean.accuracyMeters)
        assertNull(clean.batteryPercent)
        assertNull(clean.altitudeMeters)
        assertEquals(0L, clean.sequence)
        assertEquals(1, clean.packetVersion)
        assertEquals("sos-1", clean.emergencyId)
        assertFalse(SosPayloadRules.isValid(dirty, now))
    }

    @Test
    fun `a future fix timestamp is rejected as invalid`() {
        val future = packet().copy(
            locationTimestamp = now + 10 * 60 * 1000L,
            latitude = 11.0,
            longitude = 76.9
        )
        assertFalse(SosPayloadRules.isValid(future, now))
        val clean = SosPayloadRules.sanitize(future, now)
        assertNull(clean.locationTimestamp)
    }

    @Test
    fun `an alert without coordinates is still a valid packet`() {
        val noFix = packet().copy(
            latitude = null,
            longitude = null,
            accuracyMeters = null,
            locationTimestamp = null,
            gpsAvailable = false
        )
        assertTrue(SosPayloadRules.isValid(noFix, now))
        val clean = SosPayloadRules.sanitize(noFix, now)
        assertNull(clean.latitude)
        assertEquals(false, clean.gpsAvailable)
    }
}
