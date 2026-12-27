package com.resqnet.map.offline

import com.resqnet.location.GeoMath
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

/** How the tile rows in an MBTiles file are numbered. The MBTiles specification uses TMS. */
enum class TileOrientation { TMS, XYZ }

data class MapTileSample(val zoom: Int, val column: Int, val row: Int)

data class MapTileRect(
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double
)

/**
 * Pure rules for MBTiles tile coordinates, zoom bounds and row orientation.
 *
 * The map must never report a pack as usable because its metadata says so. These rules check the
 * real tile grid and can tell the TMS (row counted from the south) and XYZ (row counted from the
 * north) layouts apart, so an imported pack can be normalised before osmdroid reads it.
 */
object MapPackTileRules {

    const val MIN_SUPPORTED_ZOOM = 0
    const val MAX_SUPPORTED_ZOOM = 22

    fun isValidZoom(zoom: Int): Boolean = zoom in MIN_SUPPORTED_ZOOM..MAX_SUPPORTED_ZOOM

    /** Number of tiles on one axis at this zoom, or null outside the supported range. */
    fun gridSize(zoom: Int): Int? = if (isValidZoom(zoom)) 1 shl zoom else null

    fun isValidTile(zoom: Int, column: Int, row: Int): Boolean {
        val size = gridSize(zoom) ?: return false
        return column in 0 until size && row in 0 until size
    }

    fun isValidTile(sample: MapTileSample): Boolean =
        isValidTile(sample.zoom, sample.column, sample.row)

    /** Converts an XYZ row (north = 0) to the TMS row stored in MBTiles (south = 0). */
    fun tmsRow(xyzRow: Int, zoom: Int): Int? {
        val size = gridSize(zoom) ?: return null
        if (xyzRow !in 0 until size) return null
        return size - 1 - xyzRow
    }

    /** Converts a stored TMS row back to an XYZ row. */
    fun xyzRow(tmsRow: Int, zoom: Int): Int? {
        val size = gridSize(zoom) ?: return null
        if (tmsRow !in 0 until size) return null
        return size - 1 - tmsRow
    }

    fun tileLongitude(column: Int, zoom: Int): Double {
        val size = gridSize(zoom) ?: return Double.NaN
        return column.toDouble() / size * 360.0 - 180.0
    }

    /** Latitude of the northern edge of this XYZ row (Web Mercator). */
    fun tileLatitude(xyzRow: Int, zoom: Int): Double {
        val size = gridSize(zoom) ?: return Double.NaN
        val n = size.toDouble()
        val latRad = atan(sinh(PI * (1.0 - 2.0 * xyzRow / n)))
        return Math.toDegrees(latRad)
    }

    /**
     * Stored row for a real coordinate under the given orientation. Null when the coordinate or
     * zoom is not valid, so a bad row can never be queried by accident.
     */
    fun storedRow(
        latitude: Double,
        longitude: Double,
        zoom: Int,
        orientation: TileOrientation = TileOrientation.TMS
    ): Int? {
        if (!GeoMath.isValid(latitude, longitude)) return null
        val size = gridSize(zoom) ?: return null
        val xyz = MapPackMath.tileY(latitude, zoom).coerceIn(0, size - 1)
        return if (orientation == TileOrientation.XYZ) xyz else size - 1 - xyz
    }

    /** Bounding box of one stored tile under the given orientation. */
    fun tileRect(sample: MapTileSample, orientation: TileOrientation): MapTileRect? {
        if (!isValidTile(sample)) return null
        val xyzRow = when (orientation) {
            TileOrientation.TMS -> xyzRow(sample.row, sample.zoom) ?: return null
            TileOrientation.XYZ -> sample.row
        }
        val west = tileLongitude(sample.column, sample.zoom)
        val east = tileLongitude(sample.column + 1, sample.zoom)
        val north = tileLatitude(xyzRow, sample.zoom)
        val south = tileLatitude(xyzRow + 1, sample.zoom)
        if (west.isNaN() || east.isNaN() || north.isNaN() || south.isNaN()) return null
        return MapTileRect(north = north, south = south, east = east, west = west)
    }

    fun intersects(rect: MapTileRect, bounds: MapBounds): Boolean =
        rect.north >= bounds.south && rect.south <= bounds.north &&
            rect.east >= bounds.west && rect.west <= bounds.east

    /**
     * Guesses the stored orientation of a pack from real tiles and its declared bounds. Returns
     * null when the samples do not tell the two layouts apart.
     */
    fun inferOrientation(
        samples: List<MapTileSample>,
        bounds: MapBounds
    ): TileOrientation? {
        if (!bounds.isValid) return null
        val valid = samples.filter { isValidTile(it) }
        if (valid.isEmpty()) return null
        var tmsMatches = 0
        var xyzMatches = 0
        for (sample in valid) {
            tileRect(sample, TileOrientation.TMS)?.let { if (intersects(it, bounds)) tmsMatches++ }
            tileRect(sample, TileOrientation.XYZ)?.let { if (intersects(it, bounds)) xyzMatches++ }
        }
        return when {
            tmsMatches > xyzMatches -> TileOrientation.TMS
            xyzMatches > tmsMatches -> TileOrientation.XYZ
            else -> null
        }
    }

    /** True when a tile coordinate (column, stored row) can cover the coordinate at this zoom. */
    fun tileCouldCover(
        latitude: Double,
        longitude: Double,
        zoom: Int,
        column: Int,
        row: Int,
        orientation: TileOrientation = TileOrientation.TMS
    ): Boolean {
        if (!isValidTile(zoom, column, row)) return false
        if (!GeoMath.isValid(latitude, longitude)) return false
        val expectedColumn = MapPackMath.tileX(longitude, zoom)
        val expectedRow = storedRow(latitude, longitude, zoom, orientation) ?: return false
        return column == expectedColumn && row == expectedRow
    }
}
