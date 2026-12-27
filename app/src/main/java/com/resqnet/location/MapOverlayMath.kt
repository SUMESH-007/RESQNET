package com.resqnet.location

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Visual treatment for a reported accuracy value. */
enum class AccuracyTreatment { GOOD, MODERATE, POOR, UNKNOWN }

/**
 * Geometry helpers for map overlays. Everything is derived from the real reported coordinate and
 * accuracy. The circle radius is exactly the reported accuracy, so a poor fix is never drawn as an
 * exact point.
 */
object MapOverlayMath {

    const val ACCURACY_CIRCLE_SEGMENTS = 48
    const val HEADING_CONE_SPREAD_DEGREES = 35.0
    const val HEADING_CONE_SEGMENTS = 12
    const val HEADING_CONE_MIN_RADIUS_METERS = 20.0
    const val HEADING_MAX_ACCURACY_METERS = 30.0

    /**
     * Point at [distanceMeters] from the origin along [bearingDegrees] (0 = north, clockwise).
     * Returns null when the input is not a valid coordinate/distance.
     */
    fun destinationPoint(
        latitude: Double,
        longitude: Double,
        distanceMeters: Double,
        bearingDegrees: Double
    ): Pair<Double, Double>? {
        if (!GeoMath.isValid(latitude, longitude)) return null
        if (distanceMeters.isNaN() || distanceMeters < 0.0 || !distanceMeters.isFinite()) return null
        if (bearingDegrees.isNaN() || bearingDegrees.isInfinite()) return null
        val delta = distanceMeters / GeoMath.EARTH_RADIUS_METERS
        val theta = Math.toRadians(bearingDegrees)
        val phi1 = Math.toRadians(latitude)
        val lambda1 = Math.toRadians(longitude)
        val sinPhi2 = sin(phi1) * cos(delta) + cos(phi1) * sin(delta) * cos(theta)
        val phi2 = asin(min(1.0, max(-1.0, sinPhi2)))
        val lambda2 = lambda1 + kotlin.math.atan2(
            sin(theta) * sin(delta) * cos(phi1),
            cos(delta) - sin(phi1) * sin(phi2)
        )
        val lat2 = Math.toDegrees(phi2)
        var lon2 = Math.toDegrees(lambda2)
        if (lon2 > 180.0) lon2 -= 360.0
        if (lon2 < -180.0) lon2 += 360.0
        return lat2 to lon2
    }

    /**
     * Polygon points for the accuracy circle, at the exact radius reported by the provider. Empty
     * when the accuracy is missing or impossible, so no circle is invented.
     */
    fun accuracyCirclePoints(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        segments: Int = ACCURACY_CIRCLE_SEGMENTS
    ): List<Pair<Double, Double>> {
        if (!GeoMath.isValid(latitude, longitude)) return emptyList()
        if (accuracyMeters == null || accuracyMeters.isNaN() || !accuracyMeters.isFinite()) return emptyList()
        if (accuracyMeters <= 0f) return emptyList()
        val count = segments.coerceIn(8, 128)
        return (0 until count).mapNotNull { index ->
            destinationPoint(
                latitude = latitude,
                longitude = longitude,
                distanceMeters = accuracyMeters.toDouble(),
                bearingDegrees = 360.0 * index / count
            )
        }
    }

    /**
     * A direction cone is drawn only when the fix has a heading AND the reported accuracy is good
     * enough for a direction to mean something. An inaccurate fix gets no cone.
     */
    fun isHeadingReliable(headingDegrees: Float?, accuracyMeters: Float?): Boolean {
        if (headingDegrees == null || headingDegrees.isNaN() || !headingDegrees.isFinite()) return false
        if (accuracyMeters == null || accuracyMeters.isNaN() || !accuracyMeters.isFinite()) return false
        if (accuracyMeters <= 0f || accuracyMeters > HEADING_MAX_ACCURACY_METERS) return false
        return true
    }

    /**
     * Polygon points for the direction cone: the origin followed by an arc around the heading.
     * Empty when the heading is missing or not reliable.
     */
    fun headingConePoints(
        latitude: Double,
        longitude: Double,
        headingDegrees: Float?,
        accuracyMeters: Float?,
        spreadDegrees: Double = HEADING_CONE_SPREAD_DEGREES,
        segments: Int = HEADING_CONE_SEGMENTS
    ): List<Pair<Double, Double>> {
        if (!GeoMath.isValid(latitude, longitude)) return emptyList()
        if (!isHeadingReliable(headingDegrees, accuracyMeters)) return emptyList()
        val heading = ((headingDegrees!! % 360f) + 360f) % 360f
        val radius = max(accuracyMeters!!.toDouble(), HEADING_CONE_MIN_RADIUS_METERS)
        val count = segments.coerceIn(4, 32)
        val points = ArrayList<Pair<Double, Double>>(count + 1)
        points.add(latitude to longitude)
        for (index in 0..count) {
            val bearing = heading - spreadDegrees + (2.0 * spreadDegrees * index / count)
            val point = destinationPoint(latitude, longitude, radius, bearing) ?: continue
            points.add(point)
        }
        return if (points.size >= 3) points else emptyList()
    }

    fun accuracyTreatment(accuracyMeters: Float?): AccuracyTreatment =
        when (GeoMath.accuracyBand(accuracyMeters)) {
            AccuracyBand.GOOD -> AccuracyTreatment.GOOD
            AccuracyBand.MODERATE -> AccuracyTreatment.MODERATE
            AccuracyBand.POOR -> AccuracyTreatment.POOR
            AccuracyBand.UNKNOWN -> AccuracyTreatment.UNKNOWN
        }

    /** Clear source name for the provider that produced a fix. */
    fun sourceLabel(provider: String?): String = when (provider?.trim()?.lowercase()) {
        "gps" -> "GPS"
        "network" -> "Network"
        "fused" -> "Fused location"
        "passive" -> "Cached"
        null, "" -> "Unknown source"
        else -> provider.trim().replaceFirstChar { it.uppercase() }
    }
}
