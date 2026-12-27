package com.resqnet.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Straight-line (great-circle) math and the labels built from it. Values are checked against known
 * geodesic results with a tolerance that is much smaller than the distances themselves.
 */
class GeoMathTest {

    private fun assertClose(expected: Double, actual: Double?, tolerance: Double, message: String = "") {
        assertTrue("$message expected $expected but was $actual", actual != null)
        assertTrue(
            "$message difference ${abs(actual!! - expected)} exceeds $tolerance",
            abs(actual - expected) <= tolerance
        )
    }

    // ---------------------------------------------------------------- distance

    @Test
    fun `one degree of latitude is about 111 km`() {
        assertClose(111_194.9, GeoMath.distanceMeters(0.0, 0.0, 1.0, 0.0), 5.0)
    }

    @Test
    fun `one degree of longitude at the equator is about 111 km`() {
        assertClose(111_194.9, GeoMath.distanceMeters(0.0, 0.0, 0.0, 1.0), 5.0)
    }

    @Test
    fun `longitude degrees shrink towards the poles`() {
        val equator = GeoMath.distanceMeters(0.0, 0.0, 0.0, 1.0)!!
        val sixtyDegrees = GeoMath.distanceMeters(60.0, 0.0, 60.0, 1.0)!!
        assertClose(equator / 2, sixtyDegrees, 200.0)
    }

    @Test
    fun `London to Paris is about 343 km`() {
        assertClose(343_500.0, GeoMath.distanceMeters(51.5074, -0.1278, 48.8566, 2.3522), 3_000.0)
    }

    @Test
    fun `the two reported Stage 1 coordinates are about ten metres apart`() {
        // 11.03736, 76.92475 and 11.03743, 76.92469 from the field report. The old screen said
        // "under 10 m"; the measured value is about 10.2 m and is now shown as such.
        val distance = GeoMath.distanceMeters(11.03736, 76.92475, 11.03743, 76.92469)
        assertClose(10.2, distance, 1.0)
        assertEquals("10 m", GeoMath.formatDistance(distance))
        assertEquals("Approximately 10 m apart by reported coordinates.", GeoMath.distanceReport(distance, 7f, 117f)!!.text)
    }

    @Test
    fun `identical coordinates are zero apart`() {
        val distance = GeoMath.distanceMeters(12.34, 56.78, 12.34, 56.78)
        assertClose(0.0, distance, 0.0001)
        assertEquals("less than 1 m", GeoMath.formatDistance(distance))
    }

    @Test
    fun `a 100 m separation is measured in metres`() {
        // 0.0009 degrees of latitude is about 100 m.
        val distance = GeoMath.distanceMeters(10.0, 20.0, 10.0009, 20.0)
        assertClose(100.0, distance, 1.0)
        assertEquals("100 m", GeoMath.formatDistance(distance))
    }

    @Test
    fun `a one kilometre separation is used as the unit boundary`() {
        val distance = GeoMath.distanceMeters(10.0, 20.0, 10.009, 20.0)
        assertClose(1000.0, distance, 3.0)
        assertEquals("1.0 km", GeoMath.formatDistance(distance))
    }

    @Test
    fun `a ten kilometre separation stays in kilometres`() {
        val distance = GeoMath.distanceMeters(10.0, 20.0, 10.09, 20.0)
        assertClose(10_000.0, distance, 20.0)
        assertEquals("10 km", GeoMath.formatDistance(distance))
    }

    @Test
    fun `distance is symmetric`() {
        val forward = GeoMath.distanceMeters(10.0, 20.0, -5.0, 60.0)
        val backward = GeoMath.distanceMeters(-5.0, 60.0, 10.0, 20.0)
        assertClose(forward!!, backward, 0.001)
    }

    @Test
    fun `distance keeps the unrounded coordinate precision`() {
        // A one-metre difference in the sixth decimal must still change the result.
        val a = GeoMath.distanceMeters(11.037360, 76.924750, 11.037361, 76.924750)!!
        val b = GeoMath.distanceMeters(11.037360, 76.924750, 11.037362, 76.924750)!!
        assertTrue("one step $a", a > 0.05)
        assertTrue("two steps $b is larger than one step", b > a)
    }

    @Test
    fun `invalid coordinates give no distance`() {
        assertNull(GeoMath.distanceMeters(91.0, 0.0, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(-91.0, 0.0, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, 181.0, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, -181.0, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, 0.0, null, 0.0))
        assertNull(GeoMath.distanceMeters(Double.NaN, 0.0, 0.0, 0.0))
        assertNull(GeoMath.distanceMeters(0.0, 0.0, 0.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun `coordinate bounds are inclusive`() {
        assertTrue(GeoMath.isValid(-90.0, -180.0))
        assertTrue(GeoMath.isValid(90.0, 180.0))
        assertTrue(GeoMath.isValid(0.0, 0.0))
        assertTrue(!GeoMath.isValid(-90.0001, 0.0))
        assertTrue(!GeoMath.isValid(0.0, 180.0001))
    }

    // ---------------------------------------------------------------- bearing

    @Test
    fun `bearing to the cardinal points is correct`() {
        assertClose(0.0, GeoMath.bearingDegrees(0.0, 0.0, 1.0, 0.0), 0.01, "north")
        assertClose(90.0, GeoMath.bearingDegrees(0.0, 0.0, 0.0, 1.0), 0.01, "east")
        assertClose(180.0, GeoMath.bearingDegrees(0.0, 0.0, -1.0, 0.0), 0.01, "south")
        assertClose(270.0, GeoMath.bearingDegrees(0.0, 0.0, 0.0, -1.0), 0.01, "west")
    }

    @Test
    fun `bearing is always between zero and 360`() {
        val bearing = GeoMath.bearingDegrees(10.0, 170.0, -10.0, -170.0)!!
        assertTrue("bearing $bearing", bearing >= 0.0 && bearing < 360.0)
    }

    @Test
    fun `invalid bearing is null`() {
        assertNull(GeoMath.bearingDegrees(null, 0.0, 0.0, 0.0))
        assertNull(GeoMath.bearingDegrees(0.0, 0.0, 95.0, 0.0))
    }

    @Test
    fun `compass labels use eight directions`() {
        assertEquals("north", GeoMath.compassLabel(0.0))
        assertEquals("north-east", GeoMath.compassLabel(45.0))
        assertEquals("east", GeoMath.compassLabel(90.0))
        assertEquals("south-east", GeoMath.compassLabel(135.0))
        assertEquals("south", GeoMath.compassLabel(180.0))
        assertEquals("south-west", GeoMath.compassLabel(225.0))
        assertEquals("west", GeoMath.compassLabel(270.0))
        assertEquals("north-west", GeoMath.compassLabel(315.0))
        assertEquals("north", GeoMath.compassLabel(359.0))
        assertEquals("unknown", GeoMath.compassLabel(null))
    }

    // ---------------------------------------------------------------- text

    @Test
    fun `distance text uses metres and kilometres`() {
        assertEquals("not available", GeoMath.formatDistance(null))
        assertEquals("not available", GeoMath.formatDistance(-4.0))
        assertEquals("less than 1 m", GeoMath.formatDistance(0.4))
        assertEquals("3 m", GeoMath.formatDistance(3.2))
        assertEquals("9 m", GeoMath.formatDistance(8.7))
        assertEquals("450 m", GeoMath.formatDistance(450.0))
        assertEquals("1.2 km", GeoMath.formatDistance(1_234.0))
        assertEquals("12 km", GeoMath.formatDistance(12_345.0))
    }

    @Test
    fun `distance summary never says walking distance`() {
        val text = GeoMath.distanceSummary(1_200.0)
        assertEquals("Straight-line distance: 1.2 km", text)
        assertFalse(text.contains("walk", ignoreCase = true))
    }

    @Test
    fun `bearing summary contains the compass direction`() {
        val text = GeoMath.bearingSummary(42.0)
        assertTrue(text, text.contains("north-east") && text.contains("42"))
        assertEquals("Direction: unknown", GeoMath.bearingSummary(null))
    }

    // ---------------------------------------------------------------- accuracy

    @Test
    fun `accuracy bands follow the ten and thirty metre limits`() {
        assertEquals(AccuracyBand.UNKNOWN, GeoMath.accuracyBand(null))
        assertEquals(AccuracyBand.UNKNOWN, GeoMath.accuracyBand(0f))
        assertEquals(AccuracyBand.UNKNOWN, GeoMath.accuracyBand(-4f))
        assertEquals(AccuracyBand.GOOD, GeoMath.accuracyBand(5f))
        assertEquals(AccuracyBand.GOOD, GeoMath.accuracyBand(10f))
        assertEquals(AccuracyBand.MODERATE, GeoMath.accuracyBand(10.1f))
        assertEquals(AccuracyBand.MODERATE, GeoMath.accuracyBand(30f))
        assertEquals(AccuracyBand.POOR, GeoMath.accuracyBand(30.1f))
        assertEquals(AccuracyBand.POOR, GeoMath.accuracyBand(500f))
    }

    @Test
    fun `combined accuracy needs both values`() {
        assertEquals(124.0, GeoMath.combinedAccuracyMeters(7f, 117f))
        assertNull(GeoMath.combinedAccuracyMeters(null, 117f))
        assertNull(GeoMath.combinedAccuracyMeters(7f, 0f))
    }

    @Test
    fun `distance uncertainty is high when the accuracies exceed the distance`() {
        val report = GeoMath.distanceReport(8.7, 7f, 117f)
        assertNotNull(report)
        assertEquals(124.0, report!!.combinedAccuracyMeters)
        assertTrue(report.uncertaintyHigh)
        assertFalse(report.bearingReliable)
        assertEquals("Approximately 9 m apart by reported coordinates.", report.text)
        val notice = GeoMath.uncertaintyNotice(report)
        assertNotNull(notice)
        assertTrue(notice!!.contains("GPS uncertainty is high"))
    }

    @Test
    fun `distance uncertainty is not high for a good fix`() {
        val report = GeoMath.distanceReport(500.0, 5f, 8f)
        assertNotNull(report)
        assertFalse(report!!.uncertaintyHigh)
        assertTrue(report.bearingReliable)
        assertNull(GeoMath.uncertaintyNotice(report))
    }

    @Test
    fun `a very short distance hides the direction`() {
        val report = GeoMath.distanceReport(2.0, 5f, 5f)
        assertNotNull(report)
        assertFalse(report!!.bearingReliable)
    }

    @Test
    fun `missing accuracy still reports the distance`() {
        val report = GeoMath.distanceReport(120.0, null, 10f)
        assertNotNull(report)
        assertNull(report!!.combinedAccuracyMeters)
        assertFalse(report.uncertaintyHigh)
        assertEquals("Approximately 120 m apart by reported coordinates.", report.text)
    }

    // ---------------------------------------------------------------- freshness

    @Test
    fun `freshness follows the age of the fix`() {
        val now = 1_700_000_000_000L
        assertEquals(LocationFreshness.UNKNOWN, GeoMath.freshness(null, now = now))
        assertEquals(LocationFreshness.UNKNOWN, GeoMath.freshness(0L, now = now))
        assertEquals(LocationFreshness.FRESH, GeoMath.freshness(now - 10_000, now = now))
        assertEquals(LocationFreshness.RECENT, GeoMath.freshness(now - 45_000, now = now))
        assertEquals(LocationFreshness.OLD, GeoMath.freshness(now - 5 * 60_000, now = now))
        assertEquals(LocationFreshness.VERY_OLD, GeoMath.freshness(now - 15 * 60_000, now = now))
    }

    @Test
    fun `only old and very old fixes are stale`() {
        assertFalse(LocationFreshness.FRESH.isStale)
        assertFalse(LocationFreshness.RECENT.isStale)
        assertTrue(LocationFreshness.OLD.isStale)
        assertTrue(LocationFreshness.VERY_OLD.isStale)
        assertFalse(LocationFreshness.UNKNOWN.isStale)
    }

    @Test
    fun `a sender marked fix is stale even when the timestamp is new`() {
        val now = 1_700_000_000_000L
        assertEquals(
            LocationFreshness.VERY_OLD,
            GeoMath.freshness(now - 1_000, markedStale = true, now = now)
        )
    }

    @Test
    fun `a fix from the future is not treated as current`() {
        val now = 1_700_000_000_000L
        assertEquals(LocationFreshness.UNKNOWN, GeoMath.freshness(now + 60_000, now = now))
    }

    @Test
    fun `freshness boundaries are inclusive`() {
        val now = 1_700_000_000_000L
        assertEquals(
            LocationFreshness.FRESH,
            GeoMath.freshness(now - GeoMath.FRESH_WITHIN_MS, now = now)
        )
        assertEquals(
            LocationFreshness.RECENT,
            GeoMath.freshness(now - GeoMath.RECENT_WITHIN_MS, now = now)
        )
        assertEquals(
            LocationFreshness.OLD,
            GeoMath.freshness(now - GeoMath.OLD_WITHIN_MS, now = now)
        )
        assertEquals(
            LocationFreshness.VERY_OLD,
            GeoMath.freshness(now - GeoMath.OLD_WITHIN_MS - 1, now = now)
        )
    }
}
