package com.resqnet.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingLocationTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `a valid payload is kept`() {
        val location = IncomingLocationRules.sanitize(
            latitude = 11.03736,
            longitude = 76.92475,
            accuracyMeters = 7f,
            fixTime = now - 5_000,
            markedStale = false,
            now = now
        )
        assertTrue(location.hasCoordinates)
        assertEquals(11.03736, location.latitude!!, 0.0)
        assertEquals(7f, location.accuracyMeters)
        assertEquals(now - 5_000, location.fixTime)
    }

    @Test
    fun `NaN and infinite coordinates are dropped`() {
        val nan = IncomingLocationRules.sanitize(Double.NaN, 76.9, 5f, now, false, now)
        assertFalse(nan.hasCoordinates)
        assertNull(nan.latitude)
        assertNull(nan.longitude)

        val infinite = IncomingLocationRules.sanitize(11.0, Double.POSITIVE_INFINITY, 5f, now, false, now)
        assertFalse(infinite.hasCoordinates)
    }

    @Test
    fun `out of range coordinates are dropped`() {
        assertFalse(
            IncomingLocationRules.sanitize(91.0, 76.9, 5f, now, false, now).hasCoordinates
        )
        assertFalse(
            IncomingLocationRules.sanitize(11.0, -181.0, 5f, now, false, now).hasCoordinates
        )
        assertFalse(
            IncomingLocationRules.sanitize(11.0, null, 5f, now, false, now).hasCoordinates
        )
    }

    @Test
    fun `a missing or impossible accuracy becomes null`() {
        assertNull(
            IncomingLocationRules.sanitize(11.0, 76.9, 0f, now, false, now).accuracyMeters
        )
        assertNull(
            IncomingLocationRules.sanitize(11.0, 76.9, -3f, now, false, now).accuracyMeters
        )
        assertNull(
            IncomingLocationRules.sanitize(11.0, 76.9, Float.NaN, now, false, now).accuracyMeters
        )
    }

    @Test
    fun `a timestamp from far in the future is dropped`() {
        val future = now + IncomingLocationRules.FUTURE_TOLERANCE_MS + 1
        assertNull(IncomingLocationRules.sanitize(11.0, 76.9, 5f, future, false, now).fixTime)
        // A small clock difference is tolerated.
        assertEquals(
            now + 30_000,
            IncomingLocationRules.sanitize(11.0, 76.9, 5f, now + 30_000, false, now).fixTime
        )
    }

    @Test
    fun `a sender marked stale flag is kept`() {
        val location = IncomingLocationRules.sanitize(11.0, 76.9, 5f, now - 1_000, true, now)
        assertTrue(location.markedStale)
        assertTrue(location.hasCoordinates)
    }

    @Test
    fun `an older fix never replaces a newer one`() {
        assertTrue(IncomingLocationRules.isNewerFix(now, now - 60_000))
        assertFalse(IncomingLocationRules.isNewerFix(now - 60_000, now))
        assertFalse(IncomingLocationRules.isNewerFix(now, now))
        assertFalse(IncomingLocationRules.isNewerFix(null, now))
        assertTrue(IncomingLocationRules.isNewerFix(now, null))
    }
}
