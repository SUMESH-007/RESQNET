package com.resqnet.location

import org.junit.Assert.*
import org.junit.Test

class IncomingLocationRulesTest {

    private val now = 1_700_000_000_000L
    private val farFuture = now + IncomingLocationRules.FUTURE_TOLERANCE_MS + 1000L
    private val nearFuture = now + 1000L
    private val past = now - 1000L

    @Test
    fun `sanitize keeps valid coordinates`() {
        val loc = IncomingLocationRules.sanitize(12.9716, 77.5946, 8.5f, now, false, now)
        assertTrue(loc.hasCoordinates)
        assertEquals(12.9716, loc.latitude!!, 0.0001)
        assertEquals(77.5946, loc.longitude!!, 0.0001)
        assertEquals(8.5f, loc.accuracyMeters)
        assertEquals(now, loc.fixTime)
        assertFalse(loc.markedStale)
    }

    @Test
    fun `sanitize drops latitude out of range`() {
        val loc = IncomingLocationRules.sanitize(91.0, 77.5, 8.5f, now, false, now)
        assertFalse(loc.hasCoordinates)
        assertNull(loc.latitude)
        assertNull(loc.longitude)
    }

    @Test
    fun `sanitize drops longitude out of range`() {
        val loc = IncomingLocationRules.sanitize(12.9, 181.0, 8.5f, now, false, now)
        assertFalse(loc.hasCoordinates)
    }

    @Test
    fun `sanitize drops NaN and infinite coordinates`() {
        assertFalse(IncomingLocationRules.sanitize(Double.NaN, 77.5, null, now, false, now).hasCoordinates)
        assertFalse(IncomingLocationRules.sanitize(Double.POSITIVE_INFINITY, 77.5, null, now, false, now).hasCoordinates)
        assertFalse(IncomingLocationRules.sanitize(12.9, Double.NaN, null, now, false, now).hasCoordinates)
        assertFalse(IncomingLocationRules.sanitize(12.9, Double.NEGATIVE_INFINITY, null, now, false, now).hasCoordinates)
    }

    @Test
    fun `sanitize drops bad accuracy`() {
        assertEquals(8.5f, IncomingLocationRules.sanitize(12.9, 77.5, 8.5f, now, false, now).accuracyMeters)
        assertNull(IncomingLocationRules.sanitize(12.9, 77.5, null, now, false, now).accuracyMeters)
        assertNull(IncomingLocationRules.sanitize(12.9, 77.5, Float.NaN, now, false, now).accuracyMeters)
        assertNull(IncomingLocationRules.sanitize(12.9, 77.5, 0f, now, false, now).accuracyMeters)
        assertNull(IncomingLocationRules.sanitize(12.9, 77.5, -1f, now, false, now).accuracyMeters)
    }

    @Test
    fun `sanitize drops bad fix times`() {
        assertEquals(now, IncomingLocationRules.sanitize(12.9, 77.5, null, now, false, now).fixTime)
        assertNull(IncomingLocationRules.sanitize(12.9, 77.5, null, 0L, false, now).fixTime)
        assertNull(IncomingLocationRules.sanitize(12.9, 77.5, null, -1L, false, now).fixTime)
        assertNull(IncomingLocationRules.sanitize(12.9, 77.5, null, farFuture, false, now).fixTime)
        assertEquals(nearFuture, IncomingLocationRules.sanitize(12.9, 77.5, null, nearFuture, false, now).fixTime)
        assertEquals(past, IncomingLocationRules.sanitize(12.9, 77.5, null, past, false, now).fixTime)
    }

    @Test
    fun `sanitize passes markedStale through`() {
        assertTrue(IncomingLocationRules.sanitize(12.9, 77.5, null, now, true, now).markedStale)
        assertFalse(IncomingLocationRules.sanitize(12.9, 77.5, null, now, false, now).markedStale)
    }

    @Test
    fun `isNewerFix returns false for invalid candidate`() {
        assertFalse(IncomingLocationRules.isNewerFix(null, 100L))
        assertFalse(IncomingLocationRules.isNewerFix(0L, 100L))
        assertFalse(IncomingLocationRules.isNewerFix(-1L, 100L))
    }

    @Test
    fun `isNewerFix returns true when current is missing`() {
        assertTrue(IncomingLocationRules.isNewerFix(100L, null))
        assertTrue(IncomingLocationRules.isNewerFix(100L, 0L))
    }

    @Test
    fun `isNewerFix compares timestamps`() {
        assertTrue(IncomingLocationRules.isNewerFix(200L, 100L))
        assertFalse(IncomingLocationRules.isNewerFix(100L, 200L))
        assertFalse(IncomingLocationRules.isNewerFix(100L, 100L))
    }
}
