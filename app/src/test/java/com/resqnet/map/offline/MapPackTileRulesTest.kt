package com.resqnet.map.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure checks for tile coordinates, zoom bounds, TMS/XYZ rows and geographic coverage. */
class MapPackTileRulesTest {

    private val bounds = MapBounds(north = 13.10, south = 12.85, east = 77.75, west = 77.45)
    private val zoom = 10
    private val column = MapPackMath.tileX(77.5946, zoom)
    private val xyzRow = MapPackMath.tileY(12.9716, zoom)

    @Test
    fun `tile coordinates must be inside the zoom grid`() {
        assertTrue(MapPackTileRules.isValidTile(0, 0, 0))
        assertFalse(MapPackTileRules.isValidTile(0, 1, 0))
        assertFalse(MapPackTileRules.isValidTile(10, -1, 5))
        assertFalse(MapPackTileRules.isValidTile(10, 1024, 5))
        assertFalse(MapPackTileRules.isValidTile(10, 5, 1024))
        assertFalse(MapPackTileRules.isValidTile(-1, 0, 0))
        assertFalse(MapPackTileRules.isValidTile(23, 0, 0))
    }

    @Test
    fun `tms and xyz rows convert both ways and reject out of range rows`() {
        assertEquals(1023, MapPackTileRules.tmsRow(0, 10))
        assertEquals(0, MapPackTileRules.tmsRow(1023, 10))
        assertEquals(0, MapPackTileRules.xyzRow(1023, 10))
        assertEquals(1023, MapPackTileRules.xyzRow(0, 10))
        assertNull(MapPackTileRules.tmsRow(1024, 10))
        assertNull(MapPackTileRules.tmsRow(-1, 10))
        assertNull(MapPackTileRules.tmsRow(0, 30))
        assertNull(MapPackTileRules.xyzRow(1024, 10))
    }

    @Test
    fun `stored row follows the orientation and rejects invalid input`() {
        assertEquals(
            MapPackTileRules.tmsRow(xyzRow, zoom),
            MapPackTileRules.storedRow(12.9716, 77.5946, zoom, TileOrientation.TMS)
        )
        assertEquals(
            xyzRow,
            MapPackTileRules.storedRow(12.9716, 77.5946, zoom, TileOrientation.XYZ)
        )
        assertNull(MapPackTileRules.storedRow(Double.NaN, 77.5946, zoom))
        assertNull(MapPackTileRules.storedRow(12.9716, 200.0, zoom))
        assertNull(MapPackTileRules.storedRow(12.9716, 77.5946, -1))
    }

    @Test
    fun `tile rectangle is on the correct side of the world for each orientation`() {
        val tms = MapTileSample(zoom, column, MapPackTileRules.tmsRow(xyzRow, zoom)!!)
        val tmsRect = MapPackTileRules.tileRect(tms, TileOrientation.TMS)!!
        assertTrue(tmsRect.north in 12.0..14.5)
        assertTrue(tmsRect.south in 12.0..14.5)
        assertTrue(tmsRect.west in 77.0..78.5)
        assertTrue(tmsRect.east in 77.0..78.5)

        val xyz = MapTileSample(zoom, column, xyzRow)
        val xyzRect = MapPackTileRules.tileRect(xyz, TileOrientation.XYZ)!!
        assertEquals(tmsRect.north, xyzRect.north, 0.0001)
        assertEquals(tmsRect.south, xyzRect.south, 0.0001)
    }

    @Test
    fun `orientation is inferred from real samples against the declared bounds`() {
        val tmsSample = MapTileSample(zoom, column, MapPackTileRules.tmsRow(xyzRow, zoom)!!)
        val xyzSample = MapTileSample(zoom, column, xyzRow)

        assertEquals(
            TileOrientation.TMS,
            MapPackTileRules.inferOrientation(listOf(tmsSample), bounds)
        )
        assertEquals(
            TileOrientation.XYZ,
            MapPackTileRules.inferOrientation(listOf(xyzSample), bounds)
        )
        assertNull(MapPackTileRules.inferOrientation(emptyList(), bounds))
        assertNull(MapPackTileRules.inferOrientation(listOf(tmsSample), MapBounds(10.0, 10.0, 20.0, 20.0)))
    }

    @Test
    fun `a tile covers a point only when it has the expected column and row`() {
        assertTrue(
            MapPackTileRules.tileCouldCover(12.9716, 77.5946, zoom, column, xyzRow, TileOrientation.XYZ)
        )
        assertTrue(
            MapPackTileRules.tileCouldCover(
                12.9716, 77.5946, zoom, column,
                MapPackTileRules.tmsRow(xyzRow, zoom)!!, TileOrientation.TMS
            )
        )
        assertFalse(
            MapPackTileRules.tileCouldCover(12.9716, 77.5946, zoom, column + 1, xyzRow, TileOrientation.XYZ)
        )
        assertFalse(
            MapPackTileRules.tileCouldCover(12.9716, 77.5946, zoom, 99999, xyzRow, TileOrientation.XYZ)
        )
    }

    @Test
    fun `a tile far from the declared area does not overlap the bounds`() {
        val delhiColumn = MapPackMath.tileX(77.2090, zoom)
        val delhiRow = MapPackMath.tileY(28.6139, zoom)
        val delhi = MapTileSample(zoom, delhiColumn, MapPackTileRules.tmsRow(delhiRow, zoom)!!)
        val rect = MapPackTileRules.tileRect(delhi, TileOrientation.TMS)
        assertNotNull(rect)
        assertFalse(MapPackTileRules.intersects(rect!!, bounds))
    }
}
