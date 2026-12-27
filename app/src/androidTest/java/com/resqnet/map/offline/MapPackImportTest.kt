package com.resqnet.map.offline

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.resqnet.data.database.dao.MapPackDao
import com.resqnet.data.database.entity.MapPackEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Runs on a device or emulator. Follows the import path that the Offline Maps screen uses:
 * a document URI is validated, copied, checked, registered, and then opened the way the map screen
 * opens it. A bad file must be refused and must leave nothing behind.
 */
@RunWith(AndroidJUnit4::class)
class MapPackImportTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val storage = MapPackStorage(context)
    private val dao = FakeMapPackDao()
    private val repository = MapPackRepository(dao, storage, context)
    private val bounds = MapBounds(north = 13.10, south = 12.85, east = 77.75, west = 77.45)
    private val zoom = 10
    private val column = MapPackMath.tileX(77.5946, zoom)
    private val row = MapPackMath.tileY(12.9716, zoom)
    private val written = mutableListOf<File>()

    private fun tinyPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.argb(255, 210, 225, 240))
        return ByteArrayOutputStream().also {
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, it)
            bitmap.recycle()
        }.toByteArray()
    }

    /** Writes a valid pack into the folder the app can share from, as a received file would be. */
    private fun sourceFile(name: String = "import-test"): File {
        val file = File(storage.directory, "$name-${System.nanoTime()}.mbtiles")
        written += file
        val database = MapPackArchive.create(file)
        MapPackArchive.writeStandardMetadata(database, "Import Test", bounds, zoom, zoom)
        assertTrue(MapPackArchive.insertTile(database, zoom, column, row, tinyPng()))
        MapPackArchive.writeMetadata(database, mapOf(MapPackArchive.KEY_COMPLETE to "1"))
        database.close()
        return file
    }

    private fun uriOf(file: File) =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    @After
    fun cleanUp() {
        runBlocking {
            dao.all().forEach { storage.deleteFiles(it.fileName) }
        }
        written.forEach { if (it.exists()) it.delete() }
    }

    @Test
    fun importedPackIsCopiedVerifiedRegisteredAndOpens() = runBlocking {
        val source = sourceFile()
        val result = repository.import(uriOf(source))
        assertTrue(result.exceptionOrNull()?.message ?: "", result.isSuccess)
        val pack = result.getOrThrow()

        assertEquals("Import Test", pack.name)
        assertTrue(pack.isComplete)
        assertTrue(pack.verified)
        assertEquals(1, pack.tileCount)
        assertEquals(zoom, pack.minZoom)
        assertEquals(zoom, pack.maxZoom)
        assertTrue(pack.sizeBytes > 0L)
        // The catalog now holds exactly this one pack.
        assertEquals(listOf(pack.id), dao.all().map { it.id })

        // The copy is in the app's map folder and the source can go away.
        val copied = storage.packFile(pack.fileName)
        assertTrue("The pack file was not copied into the map folder", copied.isFile)
        assertTrue(source.delete())

        // The map screen opens the pack through OfflineMapTiles.
        val files = OfflineMapTiles.installedFiles(context)
        assertTrue(files.any { it.name == pack.fileName })
        val provider = OfflineMapTiles.provider(context, files)
        assertNotNull("The imported pack could not be opened by osmdroid", provider)

        val archive = MBTilesFileArchive.getDatabaseFileArchive(copied)
        archive.setIgnoreTileSource(true)
        val stream = archive.getInputStream(
            TileSourceFactory.MAPNIK,
            MapTileIndex.getTileIndex(zoom, column, row)
        )
        assertNotNull("The imported tile is not readable", stream)
        assertTrue(MapPackArchive.isImage(stream!!.readBytes()))
        archive.close()
        provider!!.detach()

        // A tile that was never stored stays missing, so the map does not invent data.
        val missing = MBTilesFileArchive.getDatabaseFileArchive(copied)
        missing.setIgnoreTileSource(true)
        assertNull(
            missing.getInputStream(
                TileSourceFactory.MAPNIK,
                MapTileIndex.getTileIndex(zoom, column + 1, row)
            )
        )
        missing.close()
    }

    @Test
    fun theSamePackIsNotImportedTwice() = runBlocking {
        val source = sourceFile("twice")
        assertTrue(repository.import(uriOf(source)).isSuccess)
        val countAfterFirst = dao.all().size

        val again = repository.import(uriOf(source))
        assertTrue(again.isFailure)
        assertTrue(
            again.exceptionOrNull()!!.message!!.contains("already installed", ignoreCase = true)
        )
        assertEquals(countAfterFirst, dao.all().size)
        // No half-written file is left behind.
        assertTrue(storage.installedFiles().none { it.name.endsWith(".part") })
    }

    @Test
    fun aCorruptFileIsRefusedAndLeavesNoRecordOrFile() = runBlocking {
        val corrupt = File(storage.directory, "corrupt-${System.nanoTime()}.mbtiles")
        written += corrupt
        corrupt.writeBytes(ByteArray(20_000) { 0x41 })

        val result = repository.import(uriOf(corrupt))
        assertTrue(result.isFailure)
        assertTrue(dao.all().isEmpty())
        assertTrue(storage.installedFiles().none { it.name.startsWith("import-") })
    }

    @Test
    fun aFileWithTheWrongExtensionIsRefused() = runBlocking {
        val text = File(storage.directory, "notes-${System.nanoTime()}.txt")
        written += text
        text.writeText("not a map pack")

        val result = repository.import(uriOf(text))
        assertTrue(result.isFailure)
        assertTrue(dao.all().isEmpty())
    }

    @Test
    fun deleteRemovesTheFileAndTheRecord() = runBlocking {
        val source = sourceFile("delete")
        val pack = repository.import(uriOf(source)).getOrThrow()
        val file = storage.packFile(pack.fileName)
        assertTrue(file.isFile)

        assertTrue(repository.delete(pack).isSuccess)
        assertFalse("The pack file must be removed", file.exists())
        assertTrue(dao.all().isEmpty())
    }

    /** In-memory catalog, so the test does not touch the encrypted app database. */
    private class FakeMapPackDao : MapPackDao {
        private val rows = mutableListOf<MapPackEntity>()

        override fun observeAll(): Flow<List<MapPackEntity>> =
            flowOf(rows.sortedByDescending { it.createdAt })

        override suspend fun all(): List<MapPackEntity> = rows.sortedByDescending { it.createdAt }

        override suspend fun getById(id: String): MapPackEntity? = rows.firstOrNull { it.id == id }

        override suspend fun countByFileName(fileName: String): Int =
            rows.count { it.fileName == fileName }

        override suspend fun upsert(pack: MapPackEntity) {
            rows.removeAll { it.id == pack.id }
            rows += pack
        }

        override suspend fun updateProgress(id: String, downloaded: Int, sizeBytes: Long) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) {
                rows[index] = rows[index].copy(downloadedTiles = downloaded, sizeBytes = sizeBytes)
            }
        }

        override suspend fun updateProgressAndStatus(
            id: String,
            status: String,
            downloaded: Int,
            sizeBytes: Long
        ) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) {
                rows[index] = rows[index].copy(
                    status = status,
                    downloadedTiles = downloaded,
                    sizeBytes = sizeBytes
                )
            }
        }

        override suspend fun updateStatus(id: String, status: String, error: String?) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(status = status, error = error)
        }

        override suspend fun markFinished(
            id: String,
            status: String,
            verified: Boolean,
            completedAt: Long?,
            downloaded: Int,
            sizeBytes: Long
        ) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) {
                rows[index] = rows[index].copy(
                    status = status,
                    verified = verified,
                    completedAt = completedAt,
                    downloadedTiles = downloaded,
                    sizeBytes = sizeBytes,
                    error = null
                )
            }
        }

        override suspend fun delete(id: String) {
            rows.removeAll { it.id == id }
        }
    }
}
