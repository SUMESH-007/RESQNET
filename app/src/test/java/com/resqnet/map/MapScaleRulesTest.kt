package com.resqnet.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapScaleRulesTest {

    @Test
    fun `ground resolution matches Web Mercator at the equator`() {
        val mpp = MapScaleRules.metersPerPixel(0.0, 10.0)
        assertEquals(156_543.0339 / 1024.0, mpp, 0.2)
        val atSixty = MapScaleRules.metersPerPixel(60.0, 10.0)
        assertEquals(mpp * 0.5, atSixty, 0.2)
    }

    @Test
    fun `scale bar fits inside the requested width and zooms in with higher zoom`() {
        val bar = MapScaleRules.scaleBar(12.9716, 15.0, 100.0)
        assertNotNull(bar)
        assertTrue(bar!!.widthPx <= 100.0)
        assertTrue(bar.widthPx > 0.0)
        assertTrue(bar.label.isNotBlank())

        val zoomedIn = MapScaleRules.scaleBar(12.9716, 17.0, 100.0)!!
        assertTrue(zoomedIn.distanceMeters < bar.distanceMeters)
        assertTrue(zoomedIn.widthPx <= 100.0)
    }

    @Test
    fun `scale bar hides when the input cannot produce a valid scale`() {
        assertNull(MapScaleRules.scaleBar(0.0, 10.0, 0.0))
        assertNull(MapScaleRules.scaleBar(0.0, Double.NaN, 50.0))
        assertNull(MapScaleRules.scaleBar(0.0, 10.0, -5.0))
    }

    @Test
    fun `distance labels are readable in metres and kilometres`() {
        assertEquals("50 m", MapScaleRules.format(50.0))
        assertEquals("1 km", MapScaleRules.format(1_000.0))
        assertEquals("2.5 km", MapScaleRules.format(2_500.0))
    }
}
