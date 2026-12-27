package com.resqnet.location

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class GeoMathEdgeCasesTest {

    @Test
    fun `isValidLatitude accepts valid and rejects invalid`() {
        assertTrue(GeoMath.isValidLatitude(0.0))
        assertTrue(GeoMath.isValidLatitude(90.0))
        assertTrue(GeoMath.isValidLatitude(-90.0))
        assertFalse(GeoMath.isValidLatitude(null))
        assertFalse(GeoMath.isValidLatitude(Double.NaN))
        assertFalse(GeoMath.isValidLatitude(Double.POSITIVE_INFINITY))
        assertFalse(GeoMath.isValidLatitude(90.000_001))
        assertFalse(GeoMath.isValidLatitude(-90.000_001))
    }

    @Test
    fun `isValidLongitude accepts valid and rejects invalid`() {
        assertTrue(GeoMath.isValidLongitude(0.0))
        assertTrue(GeoMath.isValidLongitude(180.0))
        assertTrue(GeoMath.isValidLongitude(-180.0))
        assertFalse(GeoMath.isValidLongitude(null))
        assertFalse(GeoMath.isValidLongitude(Double.NaN))
        assertFalse(GeoMath.isValidLongitude(Double.POSITIVE_INFINITY))
        assertFalse(GeoMath.isValidLongitude(180.000_001))
    }

    @Test
    fun `isValid combines both`() {
        assertTrue(GeoMath.isValid(0.0, 0.0))
        assertFalse(GeoMath.isValid(null, 0.0))
        assertFalse(GeoMath.isValid(0.0, null))
        assertFalse(GeoMath.isValid(Double.NaN, 0.0))
    }

    @Test
    fun `distanceMeters returns zero for identical points`() {
        assertEquals(0.0, GeoMath.distanceMeters(0.0, 0.0, 0.0, 0.0)!!, 0.0)
        assertEquals(0.0, GeoMath.distanceMeters(-33.86, 151.20, -33.86, 151.20)!!, 0.0)
    }

    @Test
    fun `distanceMeters returns null for invalid inputs`() {
        assertNull(GeoMath.distanceMeters(null, 0.0, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, null, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, 0.0, null, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, 0.0, 0.0, null))
        assertNull(GeoMath.distanceMeters(Double.NaN, 0.0, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, 0.0, 0.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun `distanceMeters computes a known meridian distance`() {
        val d = GeoMath.distanceMeters(0.0, 0.0, 1.0, 0.0)!!
        assertTrue("expected about 111195 m, got $d", abs(d - 111195.0) < 2.0)
    }

    @Test
    fun `distanceMeters does not throw for antipodal points`() {
        val d = GeoMath.distanceMeters(0.0, 0.0, 0.0, 180.0)!!
        assertTrue("expected about 20015 km, got $d", d in 20_010_000.0..20_020_000.0)
    }

    @Test
    fun `freshness returns UNKNOWN for missing or non-positive fix time`() {
        assertEquals(LocationFreshness.UNKNOWN, GeoMath.freshness(null))
        assertEquals(LocationFreshness.UNKNOWN, GeoMath.freshness(0L))
        assertEquals(LocationFreshness.UNKNOWN, GeoMath.freshness(-1L))
    }

    @Test
    fun `freshness returns UNKNOWN for a future fix`() {
        val now = 1_700_000_000_000L
        assertEquals(LocationFreshness.UNKNOWN, GeoMath.freshness(now + 1000L, now = now))
    }

    @Test
    fun `freshness respects markedStale`() {
        val now = 1_700_000_000_000L
        assertEquals(LocationFreshness.VERY_OLD, GeoMath.freshness(now - 1000L, markedStale = true, now = now))
    }

    @Test
    fun `freshness buckets by age`() {
        val now = 1_700_000_000_000L
        assertEquals(LocationFreshness.FRESH, GeoMath.freshness(now - 10_000L, now = now))
        assertEquals(LocationFreshness.RECENT, GeoMath.freshness(now - 60_000L, now = now))
        assertEquals(LocationFreshness.OLD, GeoMath.freshness(now - 6 * 60_000L, now = now))
        assertEquals(LocationFreshness.VERY_OLD, GeoMath.freshness(now - 15 * 60_000L, now = now))
    }

    @Test
    fun `bearingDegrees returns null for invalid inputs`() {
        assertNull(GeoMath.bearingDegrees(null, 0.0, 0.0, 0.0))
        assertNull(GeoMath.bearingDegrees(0.0, 0.0, Double.NaN, 0.0))
    }

    @Test
    fun `formatDistance returns not available for invalid values`() {
        assertEquals("not available", GeoMath.formatDistance(null))
        assertEquals("not available", GeoMath.formatDistance(Double.NaN))
        assertEquals("not available", GeoMath.formatDistance(Double.POSITIVE_INFINITY))
        assertEquals("not available", GeoMath.formatDistance(-1.0))
    }

    @Test
    fun `formatDistance formats small and large distances`() {
        assertEquals("less than 1 m", GeoMath.formatDistance(0.5))
        assertEquals("3 m", GeoMath.formatDistance(3.0))
        assertEquals("1.2 km", GeoMath.formatDistance(1200.0))
    }

    @Test
    fun `combinedAccuracyMeters returns null for missing or non-positive`() {
        assertNull(GeoMath.combinedAccuracyMeters(null, 5f))
        assertNull(GeoMath.combinedAccuracyMeters(5f, null))
        assertNull(GeoMath.combinedAccuracyMeters(Float.NaN, 5f))
        assertNull(GeoMath.combinedAccuracyMeters(0f, 5f))
        assertNull(GeoMath.combinedAccuracyMeters(-1f, 5f))
        assertEquals(13.0, GeoMath.combinedAccuracyMeters(5f, 8f)!!, 0.0)
    }

    @Test
    fun `accuracyBand returns UNKNOWN for missing or non-positive`() {
        assertEquals(AccuracyBand.UNKNOWN, GeoMath.accuracyBand(null))
        assertEquals(AccuracyBand.UNKNOWN, GeoMath.accuracyBand(Float.NaN))
        assertEquals(AccuracyBand.UNKNOWN, GeoMath.accuracyBand(0f))
        assertEquals(AccuracyBand.GOOD, GeoMath.accuracyBand(7f))
        assertEquals(AccuracyBand.MODERATE, GeoMath.accuracyBand(15f))
        assertEquals(AccuracyBand.POOR, GeoMath.accuracyBand(50f))
    }
}
