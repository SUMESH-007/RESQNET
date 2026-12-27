package com.resqnet.map.offline

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.resqnet.data.database.dao.MapPackDao
import com.resqnet.data.database.entity.MapPackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Map pack catalog: the Room metadata plus the MBTiles files.
 *
 * Import and export work through the Android file picker (Storage Access Framework), so no storage
 * permission is needed and no other app's path is ever trusted. Every imported file is copied to a
 * temporary name, checked, and only then renamed into the map directory.
 */
@Singleton
class MapPackRepository @Inject constructor(
    private val dao: MapPackDao,
    private val storage: MapPackStorage,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    fun observeAll(): Flow<List<MapPackEntity>> = dao.observeAll()

    fun observeStorage(): Flow<MapStorageStats> = dao.observeAll().map { packs ->
        storage.storageStats(packs.filter { it.isComplete }.sumOf { it.sizeBytes })
    }

    suspend fun all(): List<MapPackEntity> = dao.all()

    suspend fun installedFiles(): List<File> = withContext(Dispatchers.IO) {
        val known = dao.all().filter { it.isComplete }.map { it.fileName }.toSet()
        storage.installedFiles().filter { it.name in known }
    }

    /** True when an installed pack covers this point and zoom level. */
    fun covers(packs: List<MapPackEntity>, latitude: Double, longitude: Double, zoom: Int): Boolean =
        MapPackCoverage.covers(packs, latitude, longitude, zoom)

    /**
     * Converts any installed XYZ-row pack to TMS, which is the layout osmdroid reads. Safe to call
     * often: an already-TMS file is only inspected. Runs on an IO thread.
     */
    suspend fun ensureReadablePacks(): Boolean = withContext(Dispatchers.IO) {
        var changed = false
        val packs = runCatching { dao.all() }.getOrDefault(emptyList())
        packs.filter { it.isComplete }.forEach { pack ->
            val file = storage.packFile(pack.fileName)
            if (!file.isFile || !MapPackArchive.hasSqliteHeader(file)) return@forEach
            val orientation = runCatching {
                MapPackArchive.detectOrientation(file, pack.bounds)
            }.getOrNull()
            if (orientation == TileOrientation.XYZ) {
                if (MapPackArchive.normalizeOrientation(file, pack.bounds)) changed = true
            }
        }
        changed
    }

    /**
     * Real availability check for a position. A pack counts as covering the point only when its
     * file exists, its coordinates are valid, and an actual image tile exists for the point at a
     * zoom in the pack's range. A valid MBTiles file for another area is not covered.
     */
    suspend fun availability(
        latitude: Double?,
        longitude: Double?,
        preferredZoom: Int
    ): MapAvailability = withContext(Dispatchers.IO) {
        runCatching {
            val packs = dao.all().filter { it.isComplete }
            val packFiles = packs.mapNotNull { pack ->
                val file = storage.packFile(pack.fileName)
                file.takeIf {
                    it.isFile && it.length() > 0L && MapPackArchive.hasSqliteHeader(it)
                }?.let { pack to it }
            }
            if (packFiles.isEmpty()) return@runCatching MapAvailability.none()
            val files = packFiles.map { it.second }
            if (latitude == null || longitude == null ||
                !com.resqnet.location.GeoMath.isValid(latitude, longitude)
            ) {
                return@runCatching MapAvailability.installedOnly(files)
            }
            val candidates = MapPackCoverage.candidates(packs, latitude, longitude, preferredZoom)
            for ((pack, candidateZoom) in candidates) {
                val file = packFiles.firstOrNull { it.first.id == pack.id }?.second ?: continue
                val zoom = MapPackArchive.probeTileZoom(
                    file = file,
                    latitude = latitude,
                    longitude = longitude,
                    preferredZoom = candidateZoom,
                    minZoom = pack.minZoom,
                    maxZoom = pack.maxZoom
                ) ?: continue
                return@runCatching MapAvailability(
                    installed = true,
                    covered = true,
                    effectiveZoom = zoom,
                    zoomRange = pack.minZoom..pack.maxZoom,
                    packName = pack.name,
                    files = files
                )
            }
            MapAvailability.installedOnly(files)
        }.getOrElse { MapAvailability.none() }
    }

    /**
     * Creates a pending download record after the limits and the free space are checked.
     * Nothing is written to the tile file here.
     */
    suspend fun prepare(
        name: String,
        bounds: MapBounds,
        minZoom: Int,
        maxZoom: Int
    ): Result<MapPackEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val limit = MapPackMath.checkLimits(bounds, minZoom, maxZoom)
            require(limit == null) { limit?.message ?: "This area cannot be downloaded." }
            val tiles = MapPackMath.tileCount(bounds, minZoom, maxZoom)
            val free = storage.storageStats(0L).freeBytes
            require(MapPackMath.estimatedBytes(tiles) < free) {
                "There is not enough free storage for this map pack."
            }
            val id = "pack-" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)
            val entity = MapPackEntity(
                id = id,
                name = name.trim().ifBlank { "Map area" },
                north = bounds.north,
                south = bounds.south,
                east = bounds.east,
                west = bounds.west,
                minZoom = minZoom,
                maxZoom = maxZoom,
                tileCount = tiles.toInt(),
                downloadedTiles = 0,
                sizeBytes = 0L,
                createdAt = System.currentTimeMillis(),
                status = MapPackEntity.STATUS_PENDING,
                verified = false,
                fileName = "$id.mbtiles"
            )
            dao.upsert(entity)
            entity
        }
    }

    /** Deletes the matching partial file when its record is gone. */
    suspend fun tidyPartialFiles() = withContext(Dispatchers.IO) {
        storage.removeOrphanParts(dao.all().map { it.fileName }.toSet())
    }

    suspend fun delete(pack: MapPackEntity): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            storage.deleteFiles(pack.fileName)
            dao.delete(pack.id)
        }
    }

    /**
     * Copies a map pack from a document the user picked.
     *
     * Checks, in this order: extension, size, SQLite header and tables, metadata, bounds, zoom
     * range, tile count, tile image signatures, and an existing pack with the same name and bounds.
     * A file that fails any check is deleted and never replaces a valid pack.
     */
    suspend fun import(uri: Uri): Result<MapPackEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryDisplayName(uri) ?: "map pack"
            require(MapPackArchive.isSupportedExtension(displayName)) {
                "Choose an .mbtiles or .sqlite map pack file."
            }
            val temp = File(storage.directory, "import-${System.currentTimeMillis()}.part")
            var total = 0L
            try {
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("The selected file cannot be opened.")
                input.use { source ->
                    temp.outputStream().use { target ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = source.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > MapPackArchive.MAX_IMPORT_BYTES) {
                                error("The file is larger than this app can import.")
                            }
                            target.write(buffer, 0, read)
                        }
                    }
                }

                val verification = MapPackArchive.verify(temp, requireCompleteMarker = false)
                require(verification.ok) {
                    verification.reason ?: "The selected file is not a valid map pack."
                }
                val info = verification.info
                    ?: error("The map pack has no readable metadata.")

                val duplicate = dao.all().firstOrNull { existing ->
                    existing.isComplete &&
                        existing.name.equals(info.name, ignoreCase = true) &&
                        existing.north == info.bounds?.north &&
                        existing.south == info.bounds?.south &&
                        existing.east == info.bounds?.east &&
                        existing.west == info.bounds?.west
                }
                require(duplicate == null) { "This map pack is already installed." }

                val bounds = info.bounds ?: error("The map pack does not state valid bounds.")
                // osmdroid reads TMS rows. An XYZ-row pack is converted before it is registered,
                // so the map never shows tiles from the wrong part of the world.
                require(MapPackArchive.normalizeOrientation(temp, bounds)) {
                    "The map pack could not be prepared for the map."
                }
                val fileName = MapPackArchive.uniqueFileName(
                    storage.directory,
                    displayName.substringBeforeLast('.').ifBlank { "map-pack" }
                )
                val target = storage.packFile(fileName)
                require(temp.renameTo(target)) { "The map pack could not be saved." }

                val entity = MapPackEntity(
                    id = "pack-" + java.util.UUID.randomUUID().toString().replace("-", "").take(20),
                    name = info.name.ifBlank { "Map pack" },
                    north = bounds.north,
                    south = bounds.south,
                    east = bounds.east,
                    west = bounds.west,
                    minZoom = info.minZoom ?: 0,
                    maxZoom = info.maxZoom ?: 0,
                    tileCount = info.tileCount.toInt(),
                    downloadedTiles = info.tileCount.toInt(),
                    sizeBytes = target.length(),
                    createdAt = System.currentTimeMillis(),
                    completedAt = System.currentTimeMillis(),
                    source = info.attribution ?: MapPackEntity.SOURCE_OSM,
                    status = MapPackEntity.STATUS_COMPLETE,
                    verified = true,
                    fileName = fileName
                )
                dao.upsert(entity)
                entity
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    /** Copies a finished pack to a document the user picked. */
    suspend fun export(pack: MapPackEntity, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val file = storage.packFile(pack.fileName)
            require(file.isFile) { "The map pack file is missing on this phone." }
            val output = context.contentResolver.openOutputStream(uri)
                ?: error("The selected destination cannot be written.")
            output.use { target -> file.inputStream().use { it.copyTo(target) } }
            Unit
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()
}
