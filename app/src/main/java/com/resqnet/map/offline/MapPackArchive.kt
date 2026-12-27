package com.resqnet.map.offline

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.min

/**
 * Reads and writes the MBTiles file format (SQLite with a `tiles` and a `metadata` table).
 *
 * MBTiles was chosen because osmdroid 6.1 already contains a reader for it
 * (`org.osmdroid.tileprovider.modules.MBTilesFileArchive`), so the displayed tiles come from one
 * well-defined local file and no new map library is needed. The tiles are downloaded as individual
 * images, which keeps the download resumable and easy to verify.
 */
object MapPackArchive {

    const val TABLE_TILES = "tiles"
    const val TABLE_METADATA = "metadata"

    /** Metadata key written last, so a half-finished file is never mistaken for a complete pack. */
    const val KEY_COMPLETE = "resqnet_complete"

    /** Largest file this app will import, to protect storage and memory. */
    const val MAX_IMPORT_BYTES = 600L * 1024L * 1024L

    data class Info(
        val name: String,
        val bounds: MapBounds?,
        val minZoom: Int?,
        val maxZoom: Int?,
        val tileCount: Long,
        val sizeBytes: Long,
        val attribution: String?
    )

    data class Verification(val ok: Boolean, val reason: String?, val info: Info?) {
        companion object {
            fun failed(reason: String): Verification = Verification(false, reason, null)
        }
    }

    /** Creates an empty MBTiles file. The caller owns the returned database and must close it. */
    fun create(file: File): SQLiteDatabase {
        val database = SQLiteDatabase.openOrCreateDatabase(file, null)
        database.execSQL(
            "CREATE TABLE IF NOT EXISTS $TABLE_METADATA (name TEXT, value TEXT)"
        )
        database.execSQL(
            "CREATE TABLE IF NOT EXISTS $TABLE_TILES (" +
                "zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)"
        )
        database.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS tile_index " +
                "ON $TABLE_TILES (zoom_level, tile_column, tile_row)"
        )
        return database
    }

    fun writeMetadata(database: SQLiteDatabase, values: Map<String, String>) {
        val statement = database.compileStatement(
            "INSERT OR REPLACE INTO $TABLE_METADATA (name, value) VALUES (?, ?)"
        )
        database.beginTransaction()
        try {
            values.forEach { (name, value) ->
                statement.clearBindings()
                statement.bindString(1, name)
                statement.bindString(2, value)
                statement.executeInsert()
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
            statement.close()
        }
    }

    /** Stores one tile. [row] is the XYZ row; the file gets the flipped TMS row. */
    fun insertTile(
        database: SQLiteDatabase,
        zoom: Int,
        column: Int,
        xyzRow: Int,
        bytes: ByteArray
    ): Boolean {
        val tmsRow = MapPackMath.tmsRowFromXyz(xyzRow, zoom)
        val statement = database.compileStatement(
            "INSERT OR REPLACE INTO $TABLE_TILES " +
                "(zoom_level, tile_column, tile_row, tile_data) VALUES (?, ?, ?, ?)"
        )
        return runCatching {
            statement.bindLong(1, zoom.toLong())
            statement.bindLong(2, column.toLong())
            statement.bindLong(3, tmsRow.toLong())
            statement.bindBlob(4, bytes)
            statement.executeInsert()
            true
        }.getOrDefault(false).also { statement.close() }
    }

    fun hasTile(database: SQLiteDatabase, zoom: Int, column: Int, xyzRow: Int): Boolean {
        val tmsRow = MapPackMath.tmsRowFromXyz(xyzRow, zoom)
        database.rawQuery(
            "SELECT 1 FROM $TABLE_TILES WHERE zoom_level = ? AND tile_column = ? AND tile_row = ? LIMIT 1",
            arrayOf(zoom.toString(), column.toString(), tmsRow.toString())
        ).use { cursor -> return cursor.moveToFirst() }
    }

    fun tileCount(database: SQLiteDatabase): Long =
        database.rawQuery("SELECT COUNT(*) FROM $TABLE_TILES", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }

    fun writeStandardMetadata(
        database: SQLiteDatabase,
        name: String,
        bounds: MapBounds,
        minZoom: Int,
        maxZoom: Int
    ) {
        writeMetadata(
            database,
            mapOf(
                "name" to name,
                "format" to "png",
                "type" to "baselayer",
                "version" to "1",
                "description" to "RESQNET offline map pack",
                "attribution" to MapProviders.ATTRIBUTION,
                "license" to MapProviders.LICENCE,
                "bounds" to "${bounds.west},${bounds.south},${bounds.east},${bounds.north}",
                "minzoom" to minZoom.toString(),
                "maxzoom" to maxZoom.toString()
            )
        )
    }

    /** First bytes of a SQLite file. A copied or renamed file that is not SQLite is rejected. */
    fun hasSqliteHeader(file: File): Boolean {
        if (!file.isFile || file.length() < 512L) return false
        return runCatching {
            RandomAccessFile(file, "r").use { handle ->
                val header = ByteArray(16)
                handle.readFully(header)
                String(header, Charsets.US_ASCII) == "SQLite format 3\u0000"
            }
        }.getOrDefault(false)
    }

    /** Opens a pack for reading and returns what the file says about itself. */
    fun inspect(file: File): Info? = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            val metadata = readMetadata(database)
            Info(
                name = metadata["name"] ?: file.nameWithoutExtension,
                bounds = parseBounds(metadata["bounds"]),
                minZoom = metadata["minzoom"]?.toIntOrNull(),
                maxZoom = metadata["maxzoom"]?.toIntOrNull(),
                tileCount = tileCount(database),
                sizeBytes = file.length(),
                attribution = metadata["attribution"]
            )
        }
    }.getOrNull()

    /**
     * Full check before a pack is shown on the map or marked as complete.
     *
     * It checks the SQLite header, the two tables, the metadata, the zoom limits, at least one
     * tile, and the image header of up to [SAMPLE_TILES] stored tiles. A pack that fails is never
     * marked complete.
     */
    fun verify(file: File, requireCompleteMarker: Boolean = false): Verification {
        if (!file.isFile) return Verification.failed("The map file does not exist.")
        if (file.length() < 8 * 1024L) return Verification.failed("The map file is too small to be complete.")
        if (file.length() > MAX_IMPORT_BYTES) {
            return Verification.failed("The map file is larger than this app can import.")
        }
        if (!hasSqliteHeader(file)) return Verification.failed("The file is not an MBTiles (SQLite) file.")

        return try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
                val tables = mutableSetOf<String>()
                database.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type = 'table'", null
                ).use { cursor ->
                    while (cursor.moveToNext()) tables.add(cursor.getString(0))
                }
                if (TABLE_TILES !in tables || TABLE_METADATA !in tables) {
                    return Verification.failed("The file has no tiles table. It is not a map pack.")
                }
                val metadata = readMetadata(database)
                if (requireCompleteMarker && metadata[KEY_COMPLETE] != "1") {
                    return Verification.failed("The download did not finish, so the pack is incomplete.")
                }
                val bounds = parseBounds(metadata["bounds"])
                val minZoom = metadata["minzoom"]?.toIntOrNull()
                val maxZoom = metadata["maxzoom"]?.toIntOrNull()
                val count = tileCount(database)
                if (count <= 0L) return Verification.failed("The pack contains no tiles.")
                if (minZoom == null || maxZoom == null || minZoom > maxZoom) {
                    return Verification.failed("The pack does not state a valid zoom range.")
                }
                if (minZoom < 0 || maxZoom > 22) {
                    return Verification.failed("The pack zoom range is not supported.")
                }
                if (bounds == null) return Verification.failed("The pack does not state valid bounds.")
                val stats = tileZoomStats(database)
                if (stats.any { !MapPackTileRules.isValidZoom(it.zoom) }) {
                    return Verification.failed("The pack contains zoom levels that are not supported.")
                }
                if (stats.any { zoomStats ->
                        val size = MapPackTileRules.gridSize(zoomStats.zoom) ?: return@any true
                        zoomStats.minColumn < 0 || zoomStats.minRow < 0 ||
                            zoomStats.maxColumn >= size || zoomStats.maxRow >= size
                    }
                ) {
                    return Verification.failed("The pack contains tile coordinates outside its zoom grid.")
                }
                if (stats.none { it.zoom in minZoom..maxZoom }) {
                    return Verification.failed("The pack contains no tiles at its stated zoom levels.")
                }
                val orientation = detectOrientation(database, metadata, bounds)
                if (!hasTileInBounds(database, bounds, minZoom, maxZoom, orientation)) {
                    return Verification.failed(
                        "The pack does not contain tiles for its stated geographic area."
                    )
                }
                if (!sampleTilesAreImages(database)) {
                    return Verification.failed("Some stored tiles are not images.")
                }
                Verification(
                    ok = true,
                    reason = null,
                    info = Info(
                        name = metadata["name"] ?: file.nameWithoutExtension,
                        bounds = bounds,
                        minZoom = minZoom,
                        maxZoom = maxZoom,
                        tileCount = count,
                        sizeBytes = file.length(),
                        attribution = metadata["attribution"]
                    )
                )
            }
        } catch (e: SQLiteException) {
            Verification.failed("The map file cannot be read.")
        } catch (e: Exception) {
            Verification.failed("The map file is damaged.")
        }
    }

    /** True when the file extension is one osmdroid can open as a tile archive. */
    fun isSupportedExtension(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("mbtiles", "sqlite")

    // ------------------------------------------------------------ tile grid and orientation

    private data class TileZoomStats(
        val zoom: Int,
        val minColumn: Int,
        val maxColumn: Int,
        val minRow: Int,
        val maxRow: Int,
        val count: Long
    )

    private fun tileZoomStats(database: SQLiteDatabase): List<TileZoomStats> {
        val result = mutableListOf<TileZoomStats>()
        database.rawQuery(
            "SELECT zoom_level, MIN(tile_column), MAX(tile_column), " +
                "MIN(tile_row), MAX(tile_row), COUNT(*) FROM $TABLE_TILES GROUP BY zoom_level",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    TileZoomStats(
                        zoom = cursor.getInt(0),
                        minColumn = cursor.getInt(1),
                        maxColumn = cursor.getInt(2),
                        minRow = cursor.getInt(3),
                        maxRow = cursor.getInt(4),
                        count = cursor.getLong(5)
                    )
                )
            }
        }
        return result
    }

    private fun sampleTiles(database: SQLiteDatabase, limit: Int = 200): List<MapTileSample> {
        val samples = mutableListOf<MapTileSample>()
        database.rawQuery(
            "SELECT zoom_level, tile_column, tile_row FROM $TABLE_TILES LIMIT $limit", null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                samples.add(MapTileSample(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2)))
            }
        }
        return samples
    }

    /**
     * Stored row layout: explicit `scheme` metadata wins; otherwise the real tile positions against
     * the declared bounds decide. A file with no clear answer is treated as spec-compliant TMS.
     */
    fun detectOrientation(
        database: SQLiteDatabase,
        metadata: Map<String, String>,
        bounds: MapBounds
    ): TileOrientation {
        return when (metadata["scheme"]?.trim()?.lowercase()) {
            "xyz" -> TileOrientation.XYZ
            "tms" -> TileOrientation.TMS
            else -> MapPackTileRules.inferOrientation(sampleTiles(database), bounds)
                ?: TileOrientation.TMS
        }
    }

    fun detectOrientation(file: File, bounds: MapBounds? = null): TileOrientation? = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            val metadata = readMetadata(database)
            val area = bounds ?: parseBounds(metadata["bounds"]) ?: return@use null
            detectOrientation(database, metadata, area)
        }
    }.getOrNull()

    /**
     * Converts an XYZ-row pack to the TMS rows that MBTiles and osmdroid expect. Returns true when
     * the file is already TMS or was converted, false when it could not be converted.
     */
    fun normalizeOrientation(file: File, bounds: MapBounds? = null): Boolean = runCatching {
        // Check orientation read-only first. A pack that is already TMS must not be opened
        // read-write, so its bytes and SHA-256 stay unchanged after import.
        val readOnly = SQLiteDatabase.openDatabase(
            file.path, null, SQLiteDatabase.OPEN_READONLY
        )
        val orientation = try {
            val metadata = readMetadata(readOnly)
            val area = bounds ?: parseBounds(metadata["bounds"])
            if (area != null) {
                detectOrientation(readOnly, metadata, area)
            } else if (metadata["scheme"]?.trim()?.lowercase() == "xyz") {
                TileOrientation.XYZ
            } else {
                TileOrientation.TMS
            }
        } finally {
            runCatching { readOnly.close() }
        }
        if (orientation == TileOrientation.TMS) return@runCatching true

        val database = SQLiteDatabase.openDatabase(
            file.path, null, SQLiteDatabase.OPEN_READWRITE
        )
        try {
            val metadata = readMetadata(database)
            val area = bounds ?: parseBounds(metadata["bounds"])
            val current = if (area != null) {
                detectOrientation(database, metadata, area)
            } else {
                if (metadata["scheme"]?.trim()?.lowercase() == "xyz") {
                    TileOrientation.XYZ
                } else {
                    TileOrientation.TMS
                }
            }
            if (current == TileOrientation.TMS) return@runCatching true
            val stats = tileZoomStats(database)
            if (stats.any { !MapPackTileRules.isValidZoom(it.zoom) }) return@runCatching false
            database.beginTransaction()
            try {
                stats.forEach { zoomStats ->
                    val lastRow = MapPackTileRules.gridSize(zoomStats.zoom)!! - 1
                    database.execSQL(
                        "UPDATE $TABLE_TILES SET tile_row = ? - tile_row WHERE zoom_level = ?",
                        arrayOf(lastRow.toString(), zoomStats.zoom.toString())
                    )
                }
                database.execSQL("DELETE FROM $TABLE_METADATA WHERE name = ?", arrayOf("scheme"))
                database.execSQL(
                    "INSERT INTO $TABLE_METADATA (name, value) VALUES (?, ?)",
                    arrayOf("scheme", "tms")
                )
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            true
        } finally {
            runCatching { database.close() }
        }
    }.getOrDefault(false)

    private fun hasTileInBounds(
        database: SQLiteDatabase,
        bounds: MapBounds,
        minZoom: Int,
        maxZoom: Int,
        orientation: TileOrientation
    ): Boolean {
        val low = minZoom.coerceIn(0, 22)
        val high = maxZoom.coerceIn(low, 22)
        for (zoom in low..high) {
            val size = MapPackTileRules.gridSize(zoom) ?: continue
            val firstX = MapPackMath.tileX(bounds.west, zoom)
            val lastX = MapPackMath.tileX(bounds.east, zoom)
            val northY = MapPackMath.tileY(bounds.north, zoom)
            val southY = MapPackMath.tileY(bounds.south, zoom)
            if (lastX < firstX || southY < northY) continue
            val firstRow: Int
            val lastRow: Int
            if (orientation == TileOrientation.TMS) {
                firstRow = size - 1 - southY
                lastRow = size - 1 - northY
            } else {
                firstRow = northY
                lastRow = southY
            }
            val found = database.rawQuery(
                "SELECT 1 FROM $TABLE_TILES WHERE zoom_level = ? AND " +
                    "tile_column BETWEEN ? AND ? AND tile_row BETWEEN ? AND ? LIMIT 1",
                arrayOf(
                    zoom.toString(), firstX.toString(), lastX.toString(),
                    firstRow.toString(), lastRow.toString()
                )
            ).use { cursor -> cursor.moveToFirst() }
            if (found) return true
        }
        return false
    }

    private fun hasImageTile(
        database: SQLiteDatabase,
        zoom: Int,
        column: Int,
        row: Int
    ): Boolean {
        database.rawQuery(
            "SELECT tile_data FROM $TABLE_TILES WHERE zoom_level = ? AND tile_column = ? " +
                "AND tile_row = ? LIMIT 1",
            arrayOf(zoom.toString(), column.toString(), row.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst()) return false
            val bytes = cursor.getBlob(0) ?: return false
            return isImage(bytes)
        }
    }

    /**
     * Finds a zoom level that has a real image tile at this exact coordinate. The preferred zoom is
     * clamped into the pack range; lower zooms are tried first, then higher ones. Null means no tile
     * exists for this point, so the pack must not be shown as covering it.
     */
    fun probeTileZoom(
        file: File,
        latitude: Double,
        longitude: Double,
        preferredZoom: Int,
        minZoom: Int,
        maxZoom: Int
    ): Int? = runCatching {
        if (!com.resqnet.location.GeoMath.isValid(latitude, longitude)) return@runCatching null
        if (!file.isFile || !hasSqliteHeader(file)) return@runCatching null
        val low = minZoom.coerceIn(0, 22)
        val high = maxZoom.coerceIn(low, 22)
        if (low > high) return@runCatching null
        val preferred = preferredZoom.coerceIn(low, high)
        val order = (preferred downTo low) + ((preferred + 1)..high)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            // TMS is the normal layout (and what osmdroid reads). XYZ is checked as a fallback for a
            // pack that could not be normalised in place, so coverage is still reported honestly.
            for (zoom in order) {
                val column = MapPackMath.tileX(longitude, zoom)
                for (orientation in listOf(TileOrientation.TMS, TileOrientation.XYZ)) {
                    val row = MapPackTileRules.storedRow(latitude, longitude, zoom, orientation)
                        ?: continue
                    if (hasImageTile(database, zoom, column, row)) return@use zoom
                }
            }
            null
        }
    }.getOrNull()

    private const val SAMPLE_TILES = 20

    private fun sampleTilesAreImages(database: SQLiteDatabase): Boolean {
        var checked = 0
        database.rawQuery(
            "SELECT tile_data FROM $TABLE_TILES ORDER BY RANDOM() LIMIT $SAMPLE_TILES", null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val bytes = cursor.getBlob(0) ?: return false
                if (!isImage(bytes)) return false
                checked++
            }
        }
        return checked > 0
    }

    /** PNG or JPEG signature. Anything else is not a rendered tile. */
    fun isImage(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val png = bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
        val jpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        return png || jpeg
    }

    private fun readMetadata(database: SQLiteDatabase): Map<String, String> {
        val values = mutableMapOf<String, String>()
        database.rawQuery("SELECT name, value FROM $TABLE_METADATA", null).use { cursor ->
            while (cursor.moveToNext()) {
                values[cursor.getString(0)] = cursor.getString(1) ?: ""
            }
        }
        return values
    }

    private fun parseBounds(text: String?): MapBounds? {
        if (text == null) return null
        val parts = text.split(',').mapNotNull { it.trim().toDoubleOrNull() }
        if (parts.size != 4) return null
        val bounds = MapBounds(north = parts[3], south = parts[1], east = parts[2], west = parts[0])
        return bounds.takeIf { it.isValid }
    }

    /** Chooses a unique file name inside [directory]; never uses a name from another app. */
    fun uniqueFileName(directory: File, base: String): String {
        val clean = base.lowercase().replace(Regex("[^a-z0-9_-]"), "-").take(40)
            .ifBlank { "pack" }
        var candidate = "$clean-${System.currentTimeMillis()}.mbtiles"
        var index = 1
        while (File(directory, candidate).exists()) {
            candidate = "$clean-${System.currentTimeMillis()}-$index.mbtiles"
            index++
        }
        return candidate
    }

    /** Combines a stored range with a new one, for imported files that state a wider range. */
    fun mergedZoom(first: Int?, second: Int?): Pair<Int?, Int?> =
        max(first ?: 0, second ?: 0) to min(first ?: 0, second ?: 0)
}
