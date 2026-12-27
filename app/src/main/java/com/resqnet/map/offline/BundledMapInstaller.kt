package com.resqnet.map.offline

import android.content.Context
import com.resqnet.data.database.dao.MapPackDao
import com.resqnet.data.database.entity.MapPackEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

enum class BundledMapStatus { IDLE, CHECKING, COPYING, VALIDATING, INSTALLED, FAILED }

/** Progress and result of installing the map pack that is bundled inside the APK. */
data class BundledMapState(
    val status: BundledMapStatus = BundledMapStatus.IDLE,
    val bytesCopied: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String? = null
) {
    val isWorking: Boolean
        get() = status == BundledMapStatus.CHECKING ||
            status == BundledMapStatus.COPYING ||
            status == BundledMapStatus.VALIDATING

    val progress: Float
        get() = if (totalBytes <= 0L) 0f
        else (bytesCopied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

/**
 * Installs the Coimbatore MBTiles map pack that is stored in the app assets on first launch.
 *
 * The asset is an exact, uncompressed copy of `offline_maps/coimbatore-osm-z10-16.mbtiles`.
 * The installer copies it to the normal private map pack folder, checks the size, SHA-256,
 * SQLite/MBTiles structure, metadata, tile count and zoom range, and then registers it with
 * the existing Room catalog so it behaves exactly like an imported pack.
 *
 * The work runs on an IO thread. A small preferences record with the pack version, checksum and
 * registered file makes later launches skip the copy. An existing pack with the same name and
 * bounds (for example a manual import done before an app update) is reused and never overwritten.
 */
@Singleton
class BundledMapInstaller @Inject constructor(
    private val dao: MapPackDao,
    private val storage: MapPackStorage,
    @ApplicationContext private val context: Context
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(BundledMapState())
    val state: StateFlow<BundledMapState> = _state.asStateFlow()

    suspend fun installIfNeeded(force: Boolean = false) {
        mutex.withLock {
            if (_state.value.isWorking) return
            withContext(Dispatchers.IO) { installOnIo(force) }
        }
    }

    fun dismissMessage() {
        val current = _state.value
        if (current.status == BundledMapStatus.INSTALLED && current.message != null) {
            _state.value = current.copy(message = null)
        }
    }

    private suspend fun installOnIo(force: Boolean) {
        val temp = File(storage.directory, "bundled-$BASE_NAME.part")
        var savedTarget: File? = null
        try {
            if (!force && isMarkedInstalled()) {
                _state.value = BundledMapState(
                    status = BundledMapStatus.INSTALLED,
                    bytesCopied = SIZE_BYTES,
                    totalBytes = SIZE_BYTES,
                    message = null
                )
                return
            }

            _state.value = BundledMapState(
                status = BundledMapStatus.CHECKING,
                totalBytes = SIZE_BYTES,
                message = "Checking the Coimbatore offline map…"
            )

            val existing = findUsableExistingPack()
            if (existing != null) {
                markInstalled(existing)
                _state.value = BundledMapState(
                    status = BundledMapStatus.INSTALLED,
                    bytesCopied = SIZE_BYTES,
                    totalBytes = SIZE_BYTES,
                    message = "Coimbatore offline map is ready."
                )
                return
            }

            val free = storage.storageStats(0L).freeBytes
            val needed = SIZE_BYTES + FREE_SPACE_MARGIN_BYTES
            if (free < needed) {
                fail(
                    "Not enough free storage for the Coimbatore offline map. It needs " +
                        MapStorageStats.formatBytes(SIZE_BYTES) + " plus about " +
                        MapStorageStats.formatBytes(FREE_SPACE_MARGIN_BYTES) +
                        " extra during setup. Free space is " +
                        MapStorageStats.formatBytes(free) + ". Free some space and try again."
                )
                return
            }

            if (temp.exists()) temp.delete()

            _state.value = BundledMapState(
                status = BundledMapStatus.COPYING,
                totalBytes = SIZE_BYTES,
                message = "Installing the Coimbatore offline map…"
            )

            val digest = MessageDigest.getInstance("SHA-256")
            val opened = runCatching { context.assets.open(ASSET_PATH) }.getOrNull()
            if (opened == null) {
                fail("The bundled Coimbatore offline map is missing from this build.")
                return
            }
            opened.use { source ->
                temp.outputStream().use { target ->
                    val buffer = ByteArray(256 * 1024)
                    var total = 0L
                    var lastReportBytes = 0L
                    var lastReportTime = System.currentTimeMillis()
                    while (true) {
                        val read = source.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > SIZE_BYTES) {
                            error("The bundled map file is larger than expected.")
                        }
                        target.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        val now = System.currentTimeMillis()
                        if (total - lastReportBytes >= 1024L * 1024L || now - lastReportTime > 150L) {
                            lastReportBytes = total
                            lastReportTime = now
                            _state.value = BundledMapState(
                                status = BundledMapStatus.COPYING,
                                bytesCopied = total,
                                totalBytes = SIZE_BYTES,
                                message = "Installing the Coimbatore offline map…"
                            )
                        }
                    }
                    target.flush()
                }
            }

            _state.value = BundledMapState(
                status = BundledMapStatus.VALIDATING,
                bytesCopied = SIZE_BYTES,
                totalBytes = SIZE_BYTES,
                message = "Checking the Coimbatore offline map…"
            )

            val copied = temp.length()
            if (copied != SIZE_BYTES) {
                error("The bundled map copy is incomplete ($copied of $SIZE_BYTES bytes).")
            }
            val hash = digest.digest().toHex()
            if (!hash.equals(SHA256, ignoreCase = true)) {
                error("The bundled map file failed its checksum.")
            }

            val verification = MapPackArchive.verify(temp, requireCompleteMarker = true)
            if (!verification.ok) {
                error(verification.reason ?: "The bundled map pack is not valid.")
            }
            val info = verification.info
                ?: error("The bundled map pack has no readable metadata.")
            val bounds = info.bounds
                ?: error("The bundled map pack does not state valid bounds.")
            if (info.minZoom != MIN_ZOOM || info.maxZoom != MAX_ZOOM) {
                error("The bundled map pack has an unexpected zoom range.")
            }
            if (info.tileCount != TILE_COUNT) {
                error("The bundled map pack has an unexpected tile count.")
            }
            if (!info.name.equals(PACK_NAME, ignoreCase = true)) {
                error("The bundled map pack has unexpected metadata.")
            }

            val baseName = "$BASE_NAME.mbtiles"
            val desired = storage.packFile(baseName)
            // Never overwrite a file that is already in the folder. A manual import or other
            // user file with the same name gets a new unique name for the bundled copy.
            val fileName = if (desired.exists()) {
                MapPackArchive.uniqueFileName(storage.directory, BASE_NAME)
            } else {
                baseName
            }
            val target = storage.packFile(fileName)
            if (target.exists() && !target.delete()) {
                error("The bundled map pack could not be saved.")
            }
            if (!temp.renameTo(target)) {
                error("The bundled map pack could not be saved.")
            }
            savedTarget = target

            // Remove an older bundled record that pointed at a different or damaged file.
            runCatching { dao.all() }
                .getOrDefault(emptyList())
                .filter { it.id == PACK_ID && it.fileName != fileName }
                .forEach { old ->
                    dao.delete(old.id)
                    storage.deleteFiles(old.fileName)
                }

            val now = System.currentTimeMillis()
            val entity = MapPackEntity(
                id = PACK_ID,
                name = info.name,
                north = bounds.north,
                south = bounds.south,
                east = bounds.east,
                west = bounds.west,
                minZoom = info.minZoom,
                maxZoom = info.maxZoom,
                tileCount = info.tileCount.toInt(),
                downloadedTiles = info.tileCount.toInt(),
                sizeBytes = target.length(),
                createdAt = now,
                completedAt = now,
                source = info.attribution ?: MapPackEntity.SOURCE_OSM,
                status = MapPackEntity.STATUS_COMPLETE,
                verified = true,
                fileName = fileName
            )
            dao.upsert(entity)
            markInstalled(entity)

            _state.value = BundledMapState(
                status = BundledMapStatus.INSTALLED,
                bytesCopied = SIZE_BYTES,
                totalBytes = SIZE_BYTES,
                message = "Coimbatore offline map is ready."
            )
        } catch (e: CancellationException) {
            if (temp.exists()) temp.delete()
            savedTarget?.let { if (it.exists()) it.delete() }
            throw e
        } catch (e: Throwable) {
            if (temp.exists()) temp.delete()
            savedTarget?.let { if (it.exists()) it.delete() }
            fail(e.message?.takeIf { it.isNotBlank() } ?: "The Coimbatore offline map could not be installed.")
        }
    }

    private fun fail(message: String) {
        _state.value = BundledMapState(
            status = BundledMapStatus.FAILED,
            totalBytes = SIZE_BYTES,
            message = message
        )
    }

    /** Cheap reliable check for later launches: version, checksum, catalog record and file size. */
    private suspend fun isMarkedInstalled(): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_VERSION, -1) != VERSION) return false
        if (prefs.getString(KEY_SHA, null) != SHA256) return false
        val id = prefs.getString(KEY_ID, null) ?: return false
        val fileName = prefs.getString(KEY_FILE, null) ?: return false
        val pack = runCatching { dao.getById(id) }.getOrNull() ?: return false
        if (!pack.isComplete || pack.fileName != fileName) return false
        val file = storage.packFile(fileName)
        return file.isFile && file.length() == SIZE_BYTES && MapPackArchive.hasSqliteHeader(file)
    }

    private fun markInstalled(pack: MapPackEntity) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_VERSION, VERSION)
            .putString(KEY_SHA, SHA256)
            .putString(KEY_ID, pack.id)
            .putString(KEY_FILE, pack.fileName)
            .apply()
    }

    /**
     * A complete pack that is already the bundled Coimbatore pack, or a user-imported pack with
     * the same name, bounds, zoom range and tile count. It is checked and then reused, never
     * overwritten or copied a second time.
     */
    private suspend fun findUsableExistingPack(): MapPackEntity? {
        val packs = runCatching { dao.all() }.getOrDefault(emptyList())
            .filter { it.isComplete }
        return packs.firstOrNull { pack ->
            val file = storage.packFile(pack.fileName)
            if (!file.isFile || file.length() != SIZE_BYTES) return@firstOrNull false
            if (!MapPackArchive.hasSqliteHeader(file)) return@firstOrNull false
            val samePack = pack.id == PACK_ID || (
                pack.name.equals(PACK_NAME, ignoreCase = true) &&
                    pack.minZoom == MIN_ZOOM &&
                    pack.maxZoom == MAX_ZOOM &&
                    pack.tileCount.toLong() == TILE_COUNT &&
                    boundsMatch(pack)
                )
            if (!samePack) return@firstOrNull false
            val check = MapPackArchive.verify(file, requireCompleteMarker = false)
            val info = check.info
            check.ok && info != null &&
                info.tileCount == TILE_COUNT &&
                info.minZoom == MIN_ZOOM &&
                info.maxZoom == MAX_ZOOM
        }
    }

    private fun boundsMatch(pack: MapPackEntity): Boolean =
        kotlin.math.abs(pack.north - NORTH) <= 0.0001 &&
            kotlin.math.abs(pack.south - SOUTH) <= 0.0001 &&
            kotlin.math.abs(pack.east - EAST) <= 0.0001 &&
            kotlin.math.abs(pack.west - WEST) <= 0.0001

    private fun ByteArray.toHex(): String = joinToString("") { byte ->
        val value = byte.toInt() and 0xFF
        (if (value < 16) "0" else "") + value.toString(16)
    }

    companion object {
        const val ASSET_PATH = "maps/coimbatore-osm-z10-16.mbtiles"
        const val PACK_ID = "bundled-coimbatore-osm-z10-16"
        const val BASE_NAME = "coimbatore-osm-z10-16"
        const val PACK_NAME = "Coimbatore OSM (z10-16)"
        const val SHA256 = "068bb3d392116304e4c5c44131e0d0ac7dc6dda3228ca3417d839953a13bf7f8"
        const val SIZE_BYTES = 144_736_256L
        const val MIN_ZOOM = 10
        const val MAX_ZOOM = 16
        const val TILE_COUNT = 5645L
        const val VERSION = 1

        private const val NORTH = 11.18
        private const val SOUTH = 10.88
        private const val EAST = 77.20
        private const val WEST = 76.80

        private const val FREE_SPACE_MARGIN_BYTES = 24L * 1024L * 1024L
        private const val PREFS = "bundled_maps"
        private const val KEY_VERSION = "coimbatore_version"
        private const val KEY_SHA = "coimbatore_sha256"
        private const val KEY_ID = "coimbatore_pack_id"
        private const val KEY_FILE = "coimbatore_file_name"
    }
}
