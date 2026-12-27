package com.resqnet.map

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/** One readable scale bar: the ground distance and the pixel width it occupies at the current zoom. */
data class MapScaleBar(
    val distanceMeters: Double,
    val widthPx: Double,
    val label: String
)

/**
 * Pure scale arithmetic for the map overlay. It uses the Web Mercator ground resolution, the same
 * model the offline tiles use, so the bar always matches the real tile scale at the current zoom.
 */
object MapScaleRules {

    /** Tile size in pixels used by the offline MBTiles tiles. */
    const val TILE_SIZE = 256.0

    private const val EARTH_RADIUS_METERS = 6_378_137.0
    private const val MAX_MERCATOR_LATITUDE = 85.05112878

    private val NICE_METERS = doubleArrayOf(
        1.0, 2.0, 5.0,
        10.0, 20.0, 50.0,
        100.0, 200.0, 500.0,
        1_000.0, 2_000.0, 5_000.0,
        10_000.0, 20_000.0, 50_000.0,
        100_000.0, 200_000.0, 500_000.0,
        1_000_000.0, 2_000_000.0, 5_000_000.0
    )

    /** Ground metres covered by one screen pixel at this latitude and zoom. */
    fun metersPerPixel(latitude: Double, zoom: Double, tileSize: Double = TILE_SIZE): Double {
        if (latitude.isNaN() || zoom.isNaN() || !zoom.isFinite() || tileSize <= 0.0) return Double.NaN
        val lat = latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        return cos(Math.toRadians(lat)) * 2.0 * PI * EARTH_RADIUS_METERS / (tileSize * 2.0.pow(zoom))
    }

    /**
     * Chooses the largest round distance whose bar fits inside [maxWidthPx]. Null when the scale
     * cannot be calculated, so the caller hides the bar instead of showing a false scale.
     */
    fun scaleBar(latitude: Double, zoom: Double, maxWidthPx: Double): MapScaleBar? {
        if (maxWidthPx <= 0.0) return null
        val mpp = metersPerPixel(latitude, zoom)
        if (mpp.isNaN() || mpp <= 0.0) return null
        var chosen = NICE_METERS.first()
        for (distance in NICE_METERS) {
            if (distance / mpp <= maxWidthPx) chosen = distance else break
        }
        return MapScaleBar(
            distanceMeters = chosen,
            widthPx = chosen / mpp,
            label = format(chosen)
        )
    }

    fun format(meters: Double): String = when {
        meters >= 1_000.0 -> {
            val km = meters / 1_000.0
            if (km == km.toLong().toDouble()) "${km.toLong()} km"
            else String.format(java.util.Locale.US, "%.1f km", km)
        }
        else -> "${meters.toLong()} m"
    }
}
