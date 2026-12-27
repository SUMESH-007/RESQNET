package com.resqnet.map.offline

import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.resqnet.data.database.dao.MapPackDao
import com.resqnet.data.database.entity.MapPackEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.tileprovider.modules.MBTilesFileArchive
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import java.io.File

/**
 * Device test for the real Coimbatore MBTiles pack.
 *
 * The pack is not bundled in the test APK (it is a large map file). Push it to one of these
 * locations before running:
 *
 *   adb push offline_maps/coimbatore-osm-z10-16.mbtiles \
 *     /data/local/tmp/coimbatore-osm-z10-16.mbtiles
 *
 * or, when the app's map folder already exists, directly to
 * `/sdcard/Android/data/com.resqnet.dev/files/map_packs/coimbatore-osm-z10-16.mbtiles`.
 * A copy staged in `/data/local/tmp` is copied into the app's map folder by this test.
 * When the file is absent this test is skipped, so the normal instrumentation suite still runs.
 */
@RunWith(AndroidJUnit4::class)
class CoimbatoreMapPackTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val storage = MapPackStorage(context)
    private val file: File = File(storage.directory, "coimbatore-osm-z10-16.mbtiles")
    private val staged: File = File("/data/local/tmp/coimbatore-osm-z10-16.mbtiles")

    private val points = listOf(
        "Coimbatore city centre" to (11.0170 to 76.9670),
        "R.S. Puram" to (11.0060 to 76.9490),
        "Peelamedu" to (11.0260 to 77.0050),
        "Ukkadam lake" to (10.9920 to 76.9555),
        "Airport" to (11.0300 to 77.0400),
        "Madukkarai" to (10.9000 to 77.0050)
    )

    @Before
    fun requirePack() {
        // The normal test setup pushes the pack into the app's map folder. On a fresh install
        // that folder may not exist yet, so an adb-staged copy in /data/local/tmp is copied in
        // by the app process first. If neither exists the test is skipped.
        if (!file.isFile && staged.isFile) {
            runCatching {
                staged.inputStream().use { input ->
                    file.outputStream().use { output -> input.copyTo(output, 128 * 1024) }
                }
            }
        }
        assumeTrue("Coimbatore MBTiles pack is not staged on the device", file.isFile)
    }

    @Test
    fun realPackPassesResqnetVerification() {
        val result = MapPackArchive.verify(file, requireCompleteMarker = true)
        assertTrue(result.reason ?: "unknown", result.ok)
        val info = result.info!!
        assertEquals("Coimbatore OSM (z10-16)", info.name)
        assertEquals(10, info.minZoom)
        assertEquals(16, info.maxZoom)
        assertTrue("tile count was ${info.tileCount}", info.tileCount >= 5000L)
        assertTrue("size was ${info.sizeBytes}", info.sizeBytes in 8_000L..(500L * 1024L * 1024L))
        val bounds = info.bounds!!
        assertEquals(10.88, bounds.south, 0.0001)
        assertEquals(11.18, bounds.north, 0.0001)
        assertEquals(76.80, bounds.west, 0.0001)
        assertEquals(77.20, bounds.east, 0.0001)
        assertTrue(info.attribution!!.contains("OpenStreetMap"))
    }

    @Test
    fun coverageProbeFindsTilesAtRepresentativeLocationsAndNotOutside() {
        points.forEach { (name, latLon) ->
            val zoom = MapPackArchive.probeTileZoom(file, latLon.first, latLon.second, 15, 10, 16)
            assertEquals("No real tile found at $name", 15, zoom)
        }
        // A valid point outside Coimbatore must never be reported as covered.
        assertNull(MapPackArchive.probeTileZoom(file, 13.0827, 80.2707, 15, 10, 16))
        assertNull(MapPackArchive.probeTileZoom(file, 28.6139, 77.2090, 15, 10, 16))
    }

    @Test
    fun osmdroidReadsAndDecodesRealRenderedTiles() {
        val archive = MBTilesFileArchive.getDatabaseFileArchive(file)
        archive.setIgnoreTileSource(true)
        try {
            points.forEach { (name, latLon) ->
                val lat = latLon.first
                val lon = latLon.second
                val x = MapPackMath.tileX(lon, 16)
                val y = MapPackMath.tileY(lat, 16)
                val stream = archive.getInputStream(
                    TileSourceFactory.MAPNIK,
                    MapTileIndex.getTileIndex(16, x, y)
                )
                assertNotNull("osmdroid did not find the z16 tile at $name", stream)
                val bytes = stream!!.readBytes()
                assertTrue("Tile at $name is not a PNG/JPEG image", MapPackArchive.isImage(bytes))
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                assertNotNull("Tile at $name did not decode", bitmap)
                assertEquals(256, bitmap.width)
                assertEquals(256, bitmap.height)
                // The tile must contain drawn map content, not one flat colour.
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val distinct = pixels.toHashSet()
                assertTrue("Tile at $name looks blank (${distinct.size} colours)", distinct.size >= 6)
                bitmap.recycle()
            }
        } finally {
            archive.close()
        }
    }

    @Test
    fun offlineProviderOpensTheWholePack() {
        val provider = OfflineMapTiles.provider(context, listOf(file))
        assertNotNull("OfflineTileProvider could not open the Coimbatore pack", provider)
        val direct = runCatching {
            org.osmdroid.tileprovider.modules.OfflineTileProvider(
                org.osmdroid.tileprovider.util.SimpleRegisterReceiver(context), arrayOf(file)
            )
        }.getOrNull()
        assertNotNull(direct)
        assertEquals(1, direct!!.getArchives().size)
        direct.detach()
    }

    @Test
    fun realPackImportsThroughTheExistingOfflineMapsFlow() = runBlocking {
        val dao = FakeMapPackDao()
        val repository = MapPackRepository(dao, storage, context)
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val result = repository.import(uri)
        assertTrue(result.exceptionOrNull()?.message ?: "import failed", result.isSuccess)
        val pack = result.getOrThrow()
        try {
            assertEquals("Coimbatore OSM (z10-16)", pack.name)
            assertEquals(10, pack.minZoom)
            assertEquals(16, pack.maxZoom)
            assertEquals(5645, pack.tileCount)
            assertEquals(5645, pack.downloadedTiles)
            assertTrue(pack.verified)
            assertTrue(pack.isComplete)
            assertEquals(144_736_256L, pack.sizeBytes)
            assertEquals(10.88, pack.south, 0.0001)
            assertEquals(11.18, pack.north, 0.0001)
            assertEquals(76.80, pack.west, 0.0001)
            assertEquals(77.20, pack.east, 0.0001)
            assertTrue(pack.source.contains("OpenStreetMap"))
            val copied = storage.packFile(pack.fileName)
            assertTrue("The imported copy is missing", copied.isFile)
            assertTrue("The source must not be used as the installed copy", copied.name != file.name)
            assertEquals(listOf(pack.id), dao.all().map { it.id })
            val copiedVerify = MapPackArchive.verify(copied, requireCompleteMarker = true)
            assertTrue("Imported copy failed verification: ${copiedVerify.reason}", copiedVerify.ok)
            assertEquals(5645, copiedVerify.info!!.tileCount)

            // Real coverage check used by the Map screen after import.
            val city = repository.availability(11.0170, 76.9670, 15)
            assertTrue("Map should be available in Coimbatore city", city.canShowMap)
            assertEquals(15, city.effectiveZoom)
            assertEquals(pack.name, city.packName)
            assertTrue(city.files.any { it.name == copied.name })
            assertEquals(10..16, city.zoomRange)

            // A valid point outside Coimbatore must not be reported as covered.
            val chennai = repository.availability(13.0827, 80.2707, 15)
            assertTrue("Pack should be installed", chennai.installed)
            assertFalse("Chennai is outside the Coimbatore pack", chennai.covered)
            assertFalse(chennai.canShowMap)
        } finally {
            repository.delete(pack)
        }
        assertFalse("The imported copy must be removed after delete", storage.packFile(pack.fileName).exists())
        assertTrue("The original pushed source file must stay", file.isFile)
    }

    /** In-memory catalog so the test never touches the encrypted app database. */
    private class FakeMapPackDao : MapPackDao {
        private val rows = mutableListOf<MapPackEntity>()
        override fun observeAll(): Flow<List<MapPackEntity>> = flowOf(rows.sortedByDescending { it.createdAt })
        override suspend fun all(): List<MapPackEntity> = rows.sortedByDescending { it.createdAt }
        override suspend fun getById(id: String): MapPackEntity? = rows.firstOrNull { it.id == id }
        override suspend fun countByFileName(fileName: String): Int = rows.count { it.fileName == fileName }
        override suspend fun upsert(pack: MapPackEntity) {
            rows.removeAll { it.id == pack.id }
            rows += pack
        }
        override suspend fun updateProgress(id: String, downloaded: Int, sizeBytes: Long) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(downloadedTiles = downloaded, sizeBytes = sizeBytes)
        }
        override suspend fun updateProgressAndStatus(id: String, status: String, downloaded: Int, sizeBytes: Long) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(status = status, downloadedTiles = downloaded, sizeBytes = sizeBytes)
        }
        override suspend fun updateStatus(id: String, status: String, error: String?) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(status = status, error = error)
        }
        override suspend fun markFinished(id: String, status: String, verified: Boolean, completedAt: Long?, downloaded: Int, sizeBytes: Long) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(status = status, verified = verified, completedAt = completedAt, downloadedTiles = downloaded, sizeBytes = sizeBytes, error = null)
        }
        override suspend fun delete(id: String) {
            rows.removeAll { it.id == id }
        }
    }
}
