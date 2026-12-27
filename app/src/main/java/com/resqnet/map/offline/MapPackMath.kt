package com.resqnet.map.offline

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.tan

/**
 * A rectangle on the map, in degrees. It never crosses the 180° meridian: a selection that would
 * cross it is rejected, so no tile range can wrap around and count the whole planet.
 */
data class MapBounds(
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double
) {
    val isValid: Boolean
        get() = north.isFinite() && south.isFinite() && east.isFinite() && west.isFinite() &&
            north in -90.0..90.0 && south in -90.0..90.0 &&
            east in -180.0..180.0 && west in -180.0..180.0 &&
            north > south && east > west

    fun contains(latitude: Double, longitude: Double): Boolean =
        latitude in south..north && longitude in west..east

    /** Readable pair of corners, for the UI. */
    fun describe(): String =
        "N ${format(north)}  S ${format(south)}\nE ${format(east)}  W ${format(west)}"

    private fun format(value: Double): String =
        String.format(java.util.Locale.US, "%.4f°", value)
}

/** One tile in XYZ (slippy map) numbering. `y` grows southwards, as in the XYZ scheme. */
data class MapTileKey(val zoom: Int, val x: Int, val y: Int)

/** Why an area or zoom range cannot be downloaded. */
enum class MapPackLimitReason(val message: String) {
    BAD_BOUNDS("The selected area is not valid. Select an area inside one map region."),
    BAD_ZOOM("Choose a zoom range between ${MapPackMath.MIN_ZOOM} and ${MapPackMath.MAX_ZOOM}."),
    TOO_MANY_TILES("This area is too large for one map pack. Reduce the area or the zoom range."),
    TOO_LARGE("The estimated download is too large. Reduce the area or the zoom range.")
}

/** Pure tile arithmetic for map packs: no Android types, so it is covered by JVM tests. */
object MapPackMath {

    const val MIN_ZOOM = 5
    const val MAX_ZOOM = 16
    const val DEFAULT_MIN_ZOOM = 10
    const val DEFAULT_MAX_ZOOM = 15

    /** Hard limit for one pack. Protects the phone, the storage and the tile server. */
    const val MAX_TILES = 25_000L

    /** Hard limit for one pack, using the size estimate below. */
    const val MAX_BYTES = 500L * 1024L * 1024L

    /** Average bytes per stored tile at the usual urban mix (measured range is about 8–25 KB). */
    const val AVERAGE_TILE_BYTES = 14_000L

    /** Tiles for one zoom level, folded into one value per axis. */
    fun tileCount(bounds: MapBounds, minZoom: Int, maxZoom: Int): Long {
        if (!bounds.isValid || minZoom > maxZoom) return 0L
        if (minZoom < MIN_ZOOM || maxZoom > MAX_ZOOM) return 0L
        val low = minZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val high = maxZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        var total = 0L
        for (zoom in low..high) {
            val xRange = tileRangeX(bounds.west, bounds.east, zoom) ?: continue
            val yRange = tileRangeY(bounds.north, bounds.south, zoom) ?: continue
            total += (xRange.last - xRange.first + 1).toLong() *
                (yRange.last - yRange.first + 1).toLong()
        }
        return total
    }

    /** Every tile of the pack, in zoom/x/y order. */
    fun tiles(bounds: MapBounds, minZoom: Int, maxZoom: Int): Sequence<MapTileKey> = sequence {
        if (!bounds.isValid || minZoom > maxZoom) return@sequence
        for (zoom in minZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)..maxZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)) {
            val xs = tileRangeX(bounds.west, bounds.east, zoom) ?: continue
            val ys = tileRangeY(bounds.north, bounds.south, zoom) ?: continue
            for (x in xs) {
                for (y in ys) {
                    yield(MapTileKey(zoom, x, y))
                }
            }
        }
    }

    fun estimatedBytes(tileCount: Long): Long = tileCount * AVERAGE_TILE_BYTES

    fun estimateText(tileCount: Long): String {
        val bytes = estimatedBytes(tileCount)
        val megabytes = bytes / (1024.0 * 1024.0)
        return when {
            megabytes < 1.0 -> "less than 1 MB"
            megabytes < 1024.0 -> String.format(java.util.Locale.US, "about %.1f MB", megabytes)
            else -> String.format(java.util.Locale.US, "about %.1f GB", megabytes / 1024.0)
        }
    }

    /** Null when the request is allowed, otherwise the reason it is not. */
    fun checkLimits(bounds: MapBounds, minZoom: Int, maxZoom: Int): MapPackLimitReason? {
        if (!bounds.isValid) return MapPackLimitReason.BAD_BOUNDS
        if (minZoom < MIN_ZOOM || maxZoom > MAX_ZOOM || minZoom > maxZoom) {
            return MapPackLimitReason.BAD_ZOOM
        }
        val count = tileCount(bounds, minZoom, maxZoom)
        if (count <= 0L) return MapPackLimitReason.BAD_BOUNDS
        if (count > MAX_TILES) return MapPackLimitReason.TOO_MANY_TILES
        if (estimatedBytes(count) > MAX_BYTES) return MapPackLimitReason.TOO_LARGE
        return null
    }

    /** Bounds around a centre point with a half-width in kilometres. */
    fun boundsAround(
        latitude: Double,
        longitude: Double,
        halfWidthKm: Double
    ): MapBounds {
        val latDelta = halfWidthKm / 111.32
        // cos(lat) shrinks a degree of longitude; clamp so the poles stay finite.
        val cosLat = cos(Math.toRadians(latitude)).coerceAtLeast(0.05)
        val lonDelta = halfWidthKm / (111.32 * cosLat)
        return MapBounds(
            north = (latitude + latDelta).coerceAtMost(90.0),
            south = (latitude - latDelta).coerceAtLeast(-90.0),
            east = (longitude + lonDelta).coerceAtMost(180.0),
            west = (longitude - lonDelta).coerceAtLeast(-180.0)
        )
    }

    fun tileX(longitude: Double, zoom: Int): Int {
        val n = 1 shl zoom
        val x = floor((longitude + 180.0) / 360.0 * n).toInt()
        return x.coerceIn(0, n - 1)
    }

    /** XYZ tile row. The MBTiles file will store the flipped (TMS) row. */
    fun tileY(latitude: Double, zoom: Int): Int {
        val n = 1 shl zoom
        val latRad = Math.toRadians(latitude.coerceIn(-85.05112878, 85.05112878))
        val y = floor((1.0 - asinh(tan(latRad)) / PI) / 2.0 * n).toInt()
        return y.coerceIn(0, n - 1)
    }

    /** MBTiles stores rows from the south, so the XYZ row is flipped. */
    fun tmsRowFromXyz(y: Int, zoom: Int): Int = (1 shl zoom) - 1 - y

    fun xyzRowFromTms(row: Int, zoom: Int): Int = (1 shl zoom) - 1 - row

    /** Tile count for one selection, rounded for display. */
    fun tileCountText(tiles: Long): String =
        String.format(java.util.Locale.US, "%,d tiles", tiles)

    private fun tileRangeX(west: Double, east: Double, zoom: Int): IntRange? {
        val first = tileX(west, zoom)
        val last = tileX(east, zoom)
        if (last < first) return null
        return first..last
    }

    private fun tileRangeY(north: Double, south: Double, zoom: Int): IntRange? {
        val first = tileY(north, zoom)
        val last = tileY(south, zoom)
        if (last < first) return null
        return first..last
    }
}
