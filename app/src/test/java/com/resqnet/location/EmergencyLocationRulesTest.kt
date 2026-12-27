package com.resqnet.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyLocationRulesTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `a fresh valid fix is acceptable`() {
        assertTrue(
            EmergencyLocationRules.isAcceptableFix(
                latitude = 11.0168,
                longitude = 76.9558,
                fixTime = now - 5_000,
                accuracyMeters = 8f,
                now = now
            )
        )
    }

    @Test
    fun `invalid and stale fixes are rejected`() {
        assertFalse(EmergencyLocationRules.isAcceptableFix(91.0, 76.9, now, 8f, now))
        assertFalse(EmergencyLocationRules.isAcceptableFix(11.0, 76.9, null, 8f, now))
        assertFalse(
            EmergencyLocationRules.isAcceptableFix(
                latitude = 11.0,
                longitude = 76.9,
                fixTime = now - EmergencyLocationRules.MAX_FIX_AGE_MS - 1,
                accuracyMeters = 8f,
                now = now
            )
        )
        assertFalse(
            EmergencyLocationRules.isAcceptableFix(
                latitude = 11.0,
                longitude = 76.9,
                fixTime = now + EmergencyLocationRules.FUTURE_TOLERANCE_MS + 1,
                accuracyMeters = 8f,
                now = now
            )
        )
        assertFalse(EmergencyLocationRules.isAcceptableFix(11.0, 76.9, now, 0f, now))
    }

    @Test
    fun `a higher sequence is newer and a lower sequence never overwrites`() {
        assertTrue(EmergencyLocationRules.isNewerLocation(now, 3, now - 10_000, 2))
        assertFalse(EmergencyLocationRules.isNewerLocation(now, 1, now - 10_000, 2))
    }

    @Test
    fun `same sequence uses the newer fix timestamp`() {
        assertTrue(EmergencyLocationRules.isNewerLocation(now, 2, now - 5_000, 2))
        assertFalse(EmergencyLocationRules.isNewerLocation(now - 5_000, 2, now, 2))
        assertFalse(EmergencyLocationRules.isNewerLocation(now, 2, now, 2))
        assertFalse(EmergencyLocationRules.isNewerLocation(null, 5, now, 1))
    }

    @Test
    fun `first fix and meaningful movement trigger an update`() {
        assertTrue(EmergencyLocationRules.shouldSendUpdate(null, null, 0L, 11.0, 76.9, now))
        // Moved about 111 m north, after the minimum interval.
        assertTrue(EmergencyLocationRules.shouldSendUpdate(11.0, 76.9, now - 30_000, 11.001, 76.9, now))
        // Same point before the minimum interval: no send.
        assertFalse(EmergencyLocationRules.shouldSendUpdate(11.0, 76.9, now - 5_000, 11.0, 76.9, now))
        // Same point after the heartbeat interval: send.
        assertTrue(
            EmergencyLocationRules.shouldSendUpdate(
                lastLatitude = 11.0,
                lastLongitude = 76.9,
                lastSentAt = now - EmergencyLocationRules.MAX_UPDATE_INTERVAL_MS - 1,
                latitude = 11.0,
                longitude = 76.9,
                now = now
            )
        )
    }

    @Test
    fun `invalid candidate coordinates never trigger an update`() {
        assertFalse(EmergencyLocationRules.shouldSendUpdate(11.0, 76.9, now - 60_000, 95.0, 76.9, now))
    }

    @Test
    fun `signal, altitude, speed, bearing and battery labels never invent values`() {
        assertEquals("No location fix yet", EmergencyLocationRules.gpsSignalLabel(true, false, false))
        assertEquals(
            "GPS signal lost — last known location",
            EmergencyLocationRules.gpsSignalLabel(false, true, false)
        )
        assertEquals(
            "Location fix is old — last known location",
            EmergencyLocationRules.gpsSignalLabel(true, true, false)
        )
        assertEquals("GPS fix available", EmergencyLocationRules.gpsSignalLabel(true, true, true))

        assertEquals("not reported", EmergencyLocationRules.formatAltitude(null))
        assertEquals("not reported", EmergencyLocationRules.formatSpeed(null))
        assertEquals("not reported", EmergencyLocationRules.formatBearing(null))
        assertEquals("not reported", EmergencyLocationRules.formatBattery(null))
        assertEquals("62%", EmergencyLocationRules.formatBattery(62))
    }

    @Test
    fun `out of range metadata is dropped`() {
        assertNull(EmergencyLocationRules.sanitizeBatteryPercent(-1))
        assertNull(EmergencyLocationRules.sanitizeBatteryPercent(101))
        assertEquals(55, EmergencyLocationRules.sanitizeBatteryPercent(55))
        assertNull(EmergencyLocationRules.sanitizeAltitude(Double.NaN))
        assertNull(EmergencyLocationRules.sanitizeSpeed(Float.NaN))
        assertNull(EmergencyLocationRules.sanitizeBearing(Float.POSITIVE_INFINITY))
        assertEquals(350f, EmergencyLocationRules.sanitizeBearing(-10f)!!, 0.001f)
    }
}
