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
import org.osmdroid.tileprovider.modules.OfflineTileProvider
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Runs on a device or emulator. Proves that a pack this app writes is read by the osmdroid classes
 * that serve the map: [OfflineTileProvider] and [MBTilesFileArchive].
 *
 * The checks are synchronous on purpose. [OfflineTileProvider.getMapTile] loads in the background,
 * so the archive reader that it uses is asked directly for the same tile index.
 */
@RunWith(AndroidJUnit4::class)
class OfflinePackProviderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val bounds = MapBounds(north = 13.10, south = 12.85, east = 77.75, west = 77.45)
    private val zoom = 10
    private val column = MapPackMath.tileX(77.5946, zoom)
    private val row = MapPackMath.tileY(12.9716, zoom)
    private val files = mutableListOf<File>()

    private fun tinyPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.argb(255, 200, 220, 240))
        return ByteArrayOutputStream().also {
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, it)
            bitmap.recycle()
        }.toByteArray()
    }

    /** Writes a valid pack with one tile, using the same writer the app uses. */
    private fun validPack(name: String = "provider-test"): File {
        val file = File(context.cacheDir, "$name-${System.currentTimeMillis()}.mbtiles")
        files += file
        val database = MapPackArchive.create(file)
        MapPackArchive.writeStandardMetadata(database, name, bounds, zoom, zoom)
        assertTrue(
            MapPackArchive.insertTile(database, zoom, column, row, tinyPng())
        )
        MapPackArchive.writeMetadata(database, mapOf(MapPackArchive.KEY_COMPLETE to "1"))
        database.close()
        return file
    }

    @After
    fun cleanUp() {
        files.forEach { if (it.exists()) it.delete() }
    }

    @Test
    fun offlineProviderOpensThePackAndArchiveReturnsTheTile() {
        val file = validPack()
        val verification = MapPackArchive.verify(file, requireCompleteMarker = true)
        assertTrue(verification.reason, verification.ok)

        val provider = runCatching {
            OfflineTileProvider(SimpleRegisterReceiver(context), arrayOf(file))
        }.getOrNull()
        assertNotNull("OfflineTileProvider could not open the pack", provider)
        assertEquals(1, provider!!.getArchives().size)

        val archive = MBTilesFileArchive.getDatabaseFileArchive(file)
        archive.setIgnoreTileSource(true)
        val stream = archive.getInputStream(
            TileSourceFactory.MAPNIK,
            MapTileIndex.getTileIndex(zoom, column, row)
        )
        assertNotNull("The stored tile was not found by osmdroid", stream)
        val bytes = stream!!.readBytes()
        assertTrue("The tile is not an image", MapPackArchive.isImage(bytes))
        archive.close()
        provider.detach()
    }

    @Test
    fun missingTileReturnsNothing() {
        val file = validPack("missing")
        val archive = MBTilesFileArchive.getDatabaseFileArchive(file)
        archive.setIgnoreTileSource(true)
        val missing = archive.getInputStream(
            TileSourceFactory.MAPNIK,
            MapTileIndex.getTileIndex(zoom, column + 1, row)
        )
        assertNull("A missing tile must never be invented", missing)
        archive.close()
    }

    @Test
    fun onlyTheStoredZoomLevelsReturnTiles() {
        val file = validPack("zoom")
        val provider = runCatching {
            OfflineTileProvider(SimpleRegisterReceiver(context), arrayOf(file))
        }.getOrNull()
        assertNotNull(provider)
        // osmdroid takes the map zoom limits from the tile source name, not from the file, so the
        // provider reports the platform range (0 to 22). The pack's own range comes from metadata
        // and is what the app shows and uses for the coverage check.
        assertEquals(0, provider!!.getMinimumZoomLevel())
        assertEquals(org.osmdroid.util.TileSystem.getMaximumZoomLevel(), provider.getMaximumZoomLevel())

        val info = MapPackArchive.inspect(file)
        assertEquals(zoom, info!!.minZoom)
        assertEquals(zoom, info.maxZoom)

        val archive = MBTilesFileArchive.getDatabaseFileArchive(file)
        archive.setIgnoreTileSource(true)
        val aboveRange = archive.getInputStream(
            TileSourceFactory.MAPNIK,
            MapTileIndex.getTileIndex(zoom + 1, column, row)
        )
        assertNull(aboveRange)
        archive.close()
        provider.detach()
    }

    @Test
    fun corruptedFileIsRejectedAndNotOpened() {
        val file = File(context.cacheDir, "corrupt-${System.currentTimeMillis()}.mbtiles")
        files += file
        file.writeBytes(ByteArray(20_000) { 0x41 })
        assertTrue(file.length() > 8 * 1024L)

        val verification = MapPackArchive.verify(file)
        assertTrue(!verification.ok)
        assertNotEmpty(verification.reason)

        // The app's own guard must refuse to hand a corrupt file to osmdroid.
        assertNull(OfflineMapTiles.provider(context, listOf(file)))
    }

    @Test
    fun fileWithNoTilesIsRejected() {
        val file = File(context.cacheDir, "empty-${System.currentTimeMillis()}.mbtiles")
        files += file
        val database = MapPackArchive.create(file)
        MapPackArchive.writeStandardMetadata(database, "empty", bounds, zoom, zoom)
        database.close()

        val verification = MapPackArchive.verify(file)
        assertTrue(!verification.ok)
    }

    @Test
    fun metadataBoundsDescribeTheDownloadedArea() {
        val file = validPack("bounds")
        val info = MapPackArchive.inspect(file)
        assertNotNull(info)
        assertEquals(bounds.north, info!!.bounds!!.north, 0.0001)
        assertEquals(bounds.south, info.bounds!!.south, 0.0001)
        assertEquals(bounds.east, info.bounds!!.east, 0.0001)
        assertEquals(bounds.west, info.bounds!!.west, 0.0001)
        assertTrue(info.bounds!!.contains(12.9716, 77.5946))
        // A point outside the area is not covered, so the map can warn about it.
        assertEquals(false, info.bounds!!.contains(28.6139, 77.2090))
        assertEquals(zoom, info.minZoom)
        assertEquals(zoom, info.maxZoom)
        assertEquals(1L, info.tileCount)
        assertEquals(MapProviders.ATTRIBUTION, info.attribution)
    }

    private fun assertNotEmpty(value: String?) {
        assertTrue("A reason must be given", !value.isNullOrBlank())
    }
}
