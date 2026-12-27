package com.resqnet.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Overlay geometry must use the real reported accuracy and never invent a better position. */
class MapOverlayMathTest {

    private val lat = 12.9716
    private val lon = 77.5946

    @Test
    fun `destination point is the requested distance and bearing away`() {
        val point = MapOverlayMath.destinationPoint(lat, lon, 1_000.0, 90.0)
        assertNotNull(point)
        val distance = GeoMath.distanceMeters(lat, lon, point!!.first, point.second)!!
        assertEquals(1_000.0, distance, 1.0)
        val bearing = GeoMath.bearingDegrees(lat, lon, point.first, point.second)!!
        assertEquals(90.0, bearing, 0.5)
    }

    @Test
    fun `accuracy circle uses the exact reported radius and has a stable point count`() {
        val points = MapOverlayMath.accuracyCirclePoints(lat, lon, 100f)
        assertEquals(MapOverlayMath.ACCURACY_CIRCLE_SEGMENTS, points.size)
        points.forEach { point ->
            val distance = GeoMath.distanceMeters(lat, lon, point.first, point.second)!!
            assertEquals(100.0, distance, 0.5)
        }
        val poor = MapOverlayMath.accuracyCirclePoints(lat, lon, 255f)
        val poorDistance = GeoMath.distanceMeters(lat, lon, poor.first().first, poor.first().second)!!
        assertEquals(255.0, poorDistance, 1.0)
    }

    @Test
    fun `missing or invalid accuracy produces no circle`() {
        assertTrue(MapOverlayMath.accuracyCirclePoints(lat, lon, null).isEmpty())
        assertTrue(MapOverlayMath.accuracyCirclePoints(lat, lon, 0f).isEmpty())
        assertTrue(MapOverlayMath.accuracyCirclePoints(lat, lon, Float.NaN).isEmpty())
        assertTrue(MapOverlayMath.accuracyCirclePoints(lat, lon, Float.POSITIVE_INFINITY).isEmpty())
        assertTrue(MapOverlayMath.accuracyCirclePoints(Double.NaN, lon, 10f).isEmpty())
    }

    @Test
    fun `heading cone is drawn only for a real heading with usable accuracy`() {
        assertTrue(MapOverlayMath.isHeadingReliable(90f, 10f))
        assertTrue(MapOverlayMath.isHeadingReliable(0f, 30f))
        assertFalse(MapOverlayMath.isHeadingReliable(null, 10f))
        assertFalse(MapOverlayMath.isHeadingReliable(Float.NaN, 10f))
        assertFalse(MapOverlayMath.isHeadingReliable(Float.POSITIVE_INFINITY, 10f))
        assertFalse(MapOverlayMath.isHeadingReliable(90f, null))
        assertFalse(MapOverlayMath.isHeadingReliable(90f, 31f))
        assertFalse(MapOverlayMath.isHeadingReliable(90f, 0f))
    }

    @Test
    fun `heading cone points in the reported direction`() {
        val points = MapOverlayMath.headingConePoints(lat, lon, 90f, 10f)
        assertEquals(1 + MapOverlayMath.HEADING_CONE_SEGMENTS + 1, points.size)
        assertEquals(lat, points.first().first, 0.0)
        assertEquals(lon, points.first().second, 0.0)
        val middle = points[points.size / 2]
        val bearing = GeoMath.bearingDegrees(lat, lon, middle.first, middle.second)!!
        assertTrue("bearing was $bearing", abs(bearing - 90.0) < 2.0)
    }

    @Test
    fun `no heading cone is drawn without reliable data`() {
        assertTrue(MapOverlayMath.headingConePoints(lat, lon, null, 10f).isEmpty())
        assertTrue(MapOverlayMath.headingConePoints(lat, lon, 90f, 120f).isEmpty())
        assertTrue(MapOverlayMath.headingConePoints(Double.NaN, lon, 90f, 10f).isEmpty())
    }

    @Test
    fun `accuracy treatment separates good, moderate, poor and unknown`() {
        assertEquals(AccuracyTreatment.GOOD, MapOverlayMath.accuracyTreatment(8f))
        assertEquals(AccuracyTreatment.MODERATE, MapOverlayMath.accuracyTreatment(25f))
        assertEquals(AccuracyTreatment.POOR, MapOverlayMath.accuracyTreatment(155f))
        assertEquals(AccuracyTreatment.UNKNOWN, MapOverlayMath.accuracyTreatment(null))
    }

    @Test
    fun `source label names the real provider`() {
        assertEquals("GPS", MapOverlayMath.sourceLabel("gps"))
        assertEquals("Network", MapOverlayMath.sourceLabel("network"))
        assertEquals("Unknown source", MapOverlayMath.sourceLabel(null))
        assertEquals("Custom", MapOverlayMath.sourceLabel("custom"))
    }
}
