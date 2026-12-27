package com.resqnet.map.offline

import android.content.Context
import android.util.Log
import com.resqnet.data.database.dao.MapPackDao
import com.resqnet.data.database.entity.MapPackEntity
import com.resqnet.data.model.ConnectivityWatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads one map area as an MBTiles file.
 *
 * The download is explicit, limited by [MapPackMath] and slow on purpose (one request at a time
 * with a pause between them). The tile source comes from [MapProviders]: when the build has no
 * licensed provider, no request is made at all and the pack fails with a clear message, because the
 * public OpenStreetMap tile servers do not allow offline or bulk downloads. The file is written to a
 * `.part` name and is renamed only after every tile is stored and the completeness marker is
 * written; a crash or a cancel therefore never leaves a file that looks complete.
 */
@Singleton
class MapPackDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: MapPackDao,
    private val storage: MapPackStorage,
    private val connectivity: ConnectivityWatcher,
    private val scope: CoroutineScope
) {
    private val jobs = ConcurrentHashMap<String, Job>()
    private val paused = ConcurrentHashMap.newKeySet<String>()

    fun isDownloading(id: String): Boolean = jobs[id]?.isActive == true

    fun start(pack: MapPackEntity) {
        if (jobs[pack.id]?.isActive == true) return
        paused.remove(pack.id)
        jobs[pack.id] = scope.launch { run(pack) }
    }

    fun pause(pack: MapPackEntity) {
        paused.add(pack.id)
        jobs.remove(pack.id)?.cancel()
        scope.launch {
            dao.updateStatus(pack.id, MapPackEntity.STATUS_PAUSED)
        }
    }

    fun retry(pack: MapPackEntity) {
        paused.remove(pack.id)
        jobs.remove(pack.id)?.cancel()
        start(pack)
    }

    /** Cancels a pack and removes its partial file. The metadata row is deleted. */
    fun cancel(pack: MapPackEntity) {
        paused.remove(pack.id)
        jobs.remove(pack.id)?.cancel()
        scope.launch {
            storage.deleteFiles(pack.fileName)
            dao.delete(pack.id)
        }
    }

    /** Deletes the finished file and the record. The caller asks the user first. */
    suspend fun delete(pack: MapPackEntity) {
        paused.remove(pack.id)
        jobs.remove(pack.id)?.cancel()
        storage.deleteFiles(pack.fileName)
        dao.delete(pack.id)
    }

    private suspend fun run(pack: MapPackEntity) {
        // Compliance gate: without a provider that allows offline downloads, nothing is requested.
        val source = MapProviders.downloadSource
        if (source == null) {
            dao.updateStatus(
                pack.id,
                MapPackEntity.STATUS_FAILED,
                MapProviders.DOWNLOAD_DISABLED_MESSAGE
            )
            jobs.remove(pack.id)
            return
        }
        if (connectivity.state.value.isOffline) {
            dao.updateStatus(
                pack.id,
                MapPackEntity.STATUS_FAILED,
                "No internet connection. Connect to Wi-Fi or mobile data and try again."
            )
            jobs.remove(pack.id)
            return
        }
        val part = storage.partFile(pack.fileName)
        var database: android.database.sqlite.SQLiteDatabase? = null
        try {
            database = MapPackArchive.create(part)
            val bounds = pack.bounds
            MapPackArchive.writeStandardMetadata(
                database,
                name = pack.name,
                bounds = bounds,
                minZoom = pack.minZoom,
                maxZoom = pack.maxZoom
            )

            var stored = MapPackArchive.tileCount(database).toInt()
            dao.updateProgressAndStatus(
                pack.id,
                MapPackEntity.STATUS_DOWNLOADING,
                stored,
                part.length()
            )

            var sinceSave = 0
            for (tile in MapPackMath.tiles(bounds, pack.minZoom, pack.maxZoom)) {
                if (paused.contains(pack.id)) {
                    runCatching { database.close() }
                    dao.updateProgressAndStatus(
                        pack.id,
                        MapPackEntity.STATUS_PAUSED,
                        stored,
                        part.length()
                    )
                    return
                }
                currentCoroutineContextActive()
                if (MapPackArchive.hasTile(database, tile.zoom, tile.x, tile.y)) continue

                val bytes = fetchTile(tile, source)
                if (bytes != null) {
                    if (!MapPackArchive.insertTile(database, tile.zoom, tile.x, tile.y, bytes)) {
                        throw IOException("A tile could not be written to the map file.")
                    }
                    stored++
                }
                sinceSave++
                if (sinceSave >= 20) {
                    sinceSave = 0
                    dao.updateProgress(pack.id, stored, part.length())
                }
                delay(REQUEST_SPACING_MS)
            }

            // Complete only now: the marker is the proof that every tile loop finished.
            MapPackArchive.writeMetadata(database, mapOf(MapPackArchive.KEY_COMPLETE to "1"))
            val finishedSize = part.length()
            database.close()
            database = null

            val target = storage.packFile(pack.fileName)
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                throw IOException("The finished map pack could not be moved into place.")
            }

            val verification = MapPackArchive.verify(target, requireCompleteMarker = true)
            if (!verification.ok) {
                target.delete()
                dao.markFinished(
                    pack.id,
                    MapPackEntity.STATUS_FAILED,
                    false,
                    null,
                    stored,
                    finishedSize
                )
                dao.updateStatus(
                    pack.id,
                    MapPackEntity.STATUS_FAILED,
                    verification.reason ?: "The downloaded map pack failed its check."
                )
                return
            }

            dao.markFinished(
                pack.id,
                MapPackEntity.STATUS_COMPLETE,
                true,
                System.currentTimeMillis(),
                verification.info?.tileCount?.toInt() ?: stored,
                target.length()
            )
        } catch (cancel: CancellationException) {
            runCatching { database?.close() }
            throw cancel
        } catch (error: Exception) {
            runCatching { database?.close() }
            Log.w(TAG, "Map pack download failed: ${error.javaClass.simpleName}")
            dao.updateStatus(
                pack.id,
                MapPackEntity.STATUS_FAILED,
                error.message ?: "The download stopped. Check your connection and try again."
            )
        } finally {
            jobs.remove(pack.id)
        }
    }

    private suspend fun currentCoroutineContextActive() {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
    }

    /** One tile request. Null means the tile does not exist on the server (404/410). */
    private fun fetchTile(tile: MapTileKey, source: MapProviders.DownloadSource): ByteArray? {
        val url = URL(
            source.urlTemplate
                .replace("{z}", tile.zoom.toString())
                .replace("{x}", tile.x.toString())
                .replace("{y}", tile.y.toString())
        )
        var attempt = 0
        while (true) {
            attempt++
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                when (val code = connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val bytes = connection.inputStream.use { input ->
                            val buffer = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(16 * 1024)
                            var total = 0
                            while (true) {
                                val read = input.read(chunk)
                                if (read <= 0) break
                                total += read
                                if (total > MAX_TILE_BYTES) throw IOException("A tile is too large.")
                                buffer.write(chunk, 0, read)
                            }
                            buffer.toByteArray()
                        }
                        if (!MapPackArchive.isImage(bytes)) throw IOException("The tile is not an image.")
                        return bytes
                    }
                    HttpURLConnection.HTTP_NOT_FOUND, HttpURLConnection.HTTP_GONE -> return null
                    else -> throw IOException("The map server answered $code.")
                }
            } catch (error: IOException) {
                if (attempt >= MAX_ATTEMPTS) throw error
                Thread.sleep(RETRY_DELAY_MS * attempt)
            } finally {
                connection.disconnect()
            }
        }
    }

    companion object {
        private const val TAG = "MapPackDownloader"

        /** About 10 requests per second at most. */
        private const val REQUEST_SPACING_MS = 100L
        private const val RETRY_DELAY_MS = 1_500L
        private const val MAX_ATTEMPTS = 3
        private const val MAX_TILE_BYTES = 2 * 1024 * 1024

        /** Identifies the app to the tile service, as its usage policy asks. */
        private const val USER_AGENT = "RESQNET/1.0 (offline emergency map; Android)"

    }
}
