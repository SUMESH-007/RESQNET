package com.resqnet.map.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPackMathTest {

    private val kochi = MapBounds(north = 10.10, south = 10.00, east = 76.40, west = 76.30)

    @Test
    fun `bounds require north above south and east above west`() {
        assertTrue(kochi.isValid)
        assertTrue(!MapBounds(north = 10.0, south = 10.1, east = 76.4, west = 76.3).isValid)
        assertTrue(!MapBounds(north = 10.1, south = 10.0, east = 76.3, west = 76.4).isValid)
        assertTrue(!MapBounds(north = 95.0, south = 10.0, east = 76.4, west = 76.3).isValid)
        assertTrue(!MapBounds(north = 10.1, south = 10.0, east = 181.0, west = 76.3).isValid)
        assertTrue(!MapBounds(Double.NaN, 10.0, 76.4, 76.3).isValid)
    }

    @Test
    fun `a point inside and outside the bounds is recognised`() {
        assertTrue(kochi.contains(10.05, 76.35))
        assertTrue(!kochi.contains(10.5, 76.35))
        assertTrue(!kochi.contains(10.05, 76.9))
    }

    @Test
    fun `bounds around a centre contain that centre`() {
        val area = MapPackMath.boundsAround(9.98, 76.28, 5.0)
        assertTrue(area.isValid)
        assertTrue(area.contains(9.98, 76.28))
        assertTrue(area.north > area.south)
        assertTrue(area.east > area.west)
    }

    @Test
    fun `tile count grows with each zoom level`() {
        val low = MapPackMath.tileCount(kochi, 12, 12)
        val twoLevels = MapPackMath.tileCount(kochi, 12, 13)
        assertTrue("low $low", low > 0)
        assertTrue("two levels $twoLevels", twoLevels > low)
    }

    @Test
    fun `one zoom level of a small area is a few tiles`() {
        val tiny = MapBounds(north = 10.001, south = 10.000, east = 76.301, west = 76.300)
        val tiles = MapPackMath.tileCount(tiny, 15, 15)
        assertTrue("tiles $tiles", tiles in 1..16)
    }

    @Test
    fun `tile indices stay inside the zoom grid`() {
        assertEquals(0, MapPackMath.tileX(-180.0, 10))
        assertEquals(1023, MapPackMath.tileX(179.9999, 10))
        // The Web-Mercator limit is 85.0511°; beyond it the row is clamped to the edge.
        assertEquals(0, MapPackMath.tileY(85.06, 10))
        assertEquals(1023, MapPackMath.tileY(-85.06, 10))
        assertEquals(1, MapPackMath.tileY(85.0, 10))
    }

    @Test
    fun `mbtiles rows are flipped from xyz`() {
        assertEquals(1023, MapPackMath.tmsRowFromXyz(0, 10))
        assertEquals(0, MapPackMath.tmsRowFromXyz(1023, 10))
        assertEquals(7, MapPackMath.tmsRowFromXyz(0, 3))
        assertEquals(0, MapPackMath.xyzRowFromTms(7, 3))
    }

    @Test
    fun `the tile iterator matches the tile count`() {
        val bounds = MapBounds(north = 10.002, south = 10.000, east = 76.302, west = 76.300)
        val count = MapPackMath.tileCount(bounds, 15, 16)
        val listed = MapPackMath.tiles(bounds, 15, 16).count().toLong()
        assertEquals(count, listed)
        assertTrue(listed > 0)
    }

    @Test
    fun `a tiny area is inside the limits`() {
        assertNull(MapPackMath.checkLimits(kochi, 12, 14))
    }

    @Test
    fun `a very large area or zoom range is rejected`() {
        val world = MapBounds(north = 80.0, south = -80.0, east = 170.0, west = -170.0)
        val reason = MapPackMath.checkLimits(world, 5, 16)
        assertNotNull(reason)
        assertTrue(
            reason == MapPackLimitReason.TOO_MANY_TILES || reason == MapPackLimitReason.TOO_LARGE
        )
    }

    @Test
    fun `invalid bounds and zoom ranges are rejected`() {
        val inverted = MapBounds(north = 10.0, south = 10.1, east = 76.4, west = 76.3)
        assertEquals(MapPackLimitReason.BAD_BOUNDS, MapPackMath.checkLimits(inverted, 12, 14))
        assertEquals(MapPackLimitReason.BAD_ZOOM, MapPackMath.checkLimits(kochi, 4, 14))
        assertEquals(MapPackLimitReason.BAD_ZOOM, MapPackMath.checkLimits(kochi, 17, 18))
        assertEquals(MapPackLimitReason.BAD_ZOOM, MapPackMath.checkLimits(kochi, 14, 12))
    }

    @Test
    fun `an empty zoom range below the minimum gives no tiles`() {
        assertEquals(0L, MapPackMath.tileCount(kochi, 0, 0))
    }

    @Test
    fun `the size estimate uses the average tile size`() {
        assertEquals(14_000L, MapPackMath.estimatedBytes(1))
        assertEquals(1_400_000L, MapPackMath.estimatedBytes(100))
        assertTrue(MapPackMath.estimateText(100).contains("MB"))
    }

    @Test
    fun `tile text is readable`() {
        assertEquals("1,500 tiles", MapPackMath.tileCountText(1_500))
    }
}
