package com.resqnet.map.offline

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.tileprovider.modules.MBTilesFileArchive
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Device checks for real MBTiles files: geographic coverage, invalid tile coordinates, invalid tile
 * images, zoom clamping, and TMS/XYZ row normalization before osmdroid reads the pack.
 */
@RunWith(AndroidJUnit4::class)
class MapPackValidationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val files = mutableListOf<File>()
    private val kochi = MapBounds(north = 13.10, south = 12.85, east = 77.75, west = 77.45)
    private val zoom = 10

    private fun tinyPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.argb(255, 200, 220, 240))
        return ByteArrayOutputStream().also {
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, it)
            bitmap.recycle()
        }.toByteArray()
    }

    private fun newFile(name: String): File {
        val file = File(context.cacheDir, "$name-${System.nanoTime()}.mbtiles")
        files += file
        return file
    }

    private fun packWithTile(
        name: String,
        bounds: MapBounds,
        latitude: Double,
        longitude: Double,
        tileZoom: Int = zoom,
        tileBytes: ByteArray = tinyPng(),
        xyzRows: Boolean = false
    ): File {
        val file = newFile(name)
        val database = MapPackArchive.create(file)
        MapPackArchive.writeStandardMetadata(database, name, bounds, tileZoom, tileZoom)
        val column = MapPackMath.tileX(longitude, tileZoom)
        val xyzRow = MapPackMath.tileY(latitude, tileZoom)
        if (xyzRows) {
            database.execSQL(
                "INSERT OR REPLACE INTO tiles (zoom_level, tile_column, tile_row, tile_data) VALUES (?, ?, ?, ?)",
                arrayOf(tileZoom, column, xyzRow, tileBytes)
            )
            MapPackArchive.writeMetadata(database, mapOf("scheme" to "xyz"))
        } else {
            assertTrue(
                MapPackArchive.insertTile(database, tileZoom, column, xyzRow, tileBytes)
            )
        }
        MapPackArchive.writeMetadata(database, mapOf(MapPackArchive.KEY_COMPLETE to "1"))
        database.close()
        return file
    }

    @After
    fun cleanUp() {
        files.forEach { if (it.exists()) it.delete() }
    }

    @Test
    fun tilesMustMatchTheDeclaredGeographicArea() {
        // Metadata claims Kochi, but the only tile is in Delhi.
        val file = packWithTile("wrong-area", kochi, 28.6139, 77.2090)
        val verification = MapPackArchive.verify(file)
        assertTrue("Pack with tiles outside its bounds must be rejected", !verification.ok)
        assertTrue(
            verification.reason ?: "",
            verification.reason!!.contains("geographic", ignoreCase = true)
        )
    }

    @Test
    fun tileCoordinatesOutsideTheZoomGridAreRejected() {
        val file = newFile("bad-coords")
        val database = MapPackArchive.create(file)
        MapPackArchive.writeStandardMetadata(database, "bad", kochi, zoom, zoom)
        assertTrue(
            MapPackArchive.insertTile(database, zoom, 5000, 10, tinyPng())
        )
        MapPackArchive.writeMetadata(database, mapOf(MapPackArchive.KEY_COMPLETE to "1"))
        database.close()

        val verification = MapPackArchive.verify(file)
        assertTrue(!verification.ok)
        assertTrue(verification.reason ?: "", verification.reason!!.contains("grid", ignoreCase = true))
    }

    @Test
    fun invalidTileDataIsRejected() {
        val file = packWithTile(
            "bad-image",
            kochi,
            12.9716,
            77.5946,
            tileBytes = "this is not an image".toByteArray()
        )
        val verification = MapPackArchive.verify(file)
        assertTrue(!verification.ok)
        assertTrue(verification.reason ?: "", verification.reason!!.contains("image", ignoreCase = true))
    }

    @Test
    fun probeFindsOnlyRealTilesAndClampsThePreferredZoom() {
        val broad = MapBounds(north = 13.60, south = 12.60, east = 78.60, west = 77.00)
        val file = packWithTile("probe", broad, 12.9716, 77.5946)
        val verification = MapPackArchive.verify(file)
        assertTrue(verification.reason ?: "", verification.ok)

        // Preferred zoom 16 is above the pack range (10..10): the probe uses zoom 10.
        assertEquals(
            zoom,
            MapPackArchive.probeTileZoom(file, 12.9716, 77.5946, 16, zoom, zoom)
        )
        // The metadata bounds cover this point, but no tile exists for it.
        assertNull(MapPackArchive.probeTileZoom(file, 13.50, 78.40, zoom, zoom, zoom))
        assertNull(MapPackArchive.probeTileZoom(file, 28.6139, 77.2090, zoom, zoom, zoom))
    }

    @Test
    fun xyzRowsAreNormalisedBeforeOsmdroidReadsThePack() {
        val file = packWithTile("xyz-pack", kochi, 12.9716, 77.5946, xyzRows = true)
        val before = MapPackArchive.verify(file)
        assertTrue(before.reason ?: "", before.ok)
        assertEquals(TileOrientation.XYZ, MapPackArchive.detectOrientation(file, kochi))

        assertTrue(MapPackArchive.normalizeOrientation(file, kochi))
        assertEquals(TileOrientation.TMS, MapPackArchive.detectOrientation(file, kochi))
        val after = MapPackArchive.verify(file)
        assertTrue(after.reason ?: "", after.ok)

        val column = MapPackMath.tileX(77.5946, zoom)
        val xyzRow = MapPackMath.tileY(12.9716, zoom)
        val archive = MBTilesFileArchive.getDatabaseFileArchive(file)
        archive.setIgnoreTileSource(true)
        val stream = archive.getInputStream(
            TileSourceFactory.MAPNIK,
            MapTileIndex.getTileIndex(zoom, column, xyzRow)
        )
        assertNotNull("Normalised pack is not readable by osmdroid", stream)
        assertTrue(MapPackArchive.isImage(stream!!.readBytes()))
        archive.close()
        assertEquals(zoom, MapPackArchive.probeTileZoom(file, 12.9716, 77.5946, 15, zoom, zoom))
    }
}
