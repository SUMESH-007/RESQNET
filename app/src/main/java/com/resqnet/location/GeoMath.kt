package com.resqnet.location

import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reported GPS accuracy category. These are display categories, not guarantees: a phone that reports
 * ±7 m can still be further than 7 m from the true point.
 */
enum class AccuracyBand(val label: String) {
    /** Up to 10 m. */
    GOOD("Good accuracy"),

    /** Above 10 m and up to 30 m. */
    MODERATE("Moderate accuracy"),

    /** Above 30 m. */
    POOR("Poor accuracy"),

    /** The fix carried no accuracy value. */
    UNKNOWN("Accuracy unknown")
}

/** How old a reported position is. The recorded timestamp is never changed. */
enum class LocationFreshness(val label: String) {
    /** Received within 30 seconds. */
    FRESH("Fresh"),

    /** 31 seconds to 2 minutes. */
    RECENT("Recent"),

    /** 2 to 10 minutes. */
    OLD("Old"),

    /** More than 10 minutes. */
    VERY_OLD("Very old"),

    /** The fix time is missing or cannot be trusted. */
    UNKNOWN("Fix time unknown");

    /** True when the position must not be shown as the sender's current place. */
    val isStale: Boolean get() = this == OLD || this == VERY_OLD
}

/**
 * A measured distance plus what the reported accuracies say about it.
 *
 * [combinedAccuracyMeters] is the sum of the two reported horizontal accuracies. It is a simple
 * worst-case indicator, not a statistical confidence interval, and [text] says "approximately".
 */
data class DistanceReport(
    val meters: Double,
    val combinedAccuracyMeters: Double?,
    val uncertaintyHigh: Boolean,
    val bearingReliable: Boolean,
    val text: String
)

/**
 * Geodesic helpers for RESQNET.
 *
 * All distances are straight-line (great-circle) distances on a spherical Earth model. They are
 * never walking distances and never road distances: RESQNET has no road data, so the UI must say
 * "straight-line". Nothing here invents a position: an invalid coordinate makes every calculation
 * return null, and the caller must show that the value is not available.
 *
 * Coordinates are never rounded before a calculation. Rounding happens only when text is built.
 */
object GeoMath {

    /** Mean Earth radius in metres (IUGG). */
    const val EARTH_RADIUS_METERS = 6_371_008.8

    /** Within this age a fix is shown as fresh. */
    const val FRESH_WITHIN_MS = 30_000L

    /** Up to this age a fix is shown as recent. */
    const val RECENT_WITHIN_MS = 2 * 60 * 1000L

    /** Up to this age a fix is shown as old; beyond it the fix is very old. */
    const val OLD_WITHIN_MS = 10 * 60 * 1000L

    /** Kept for callers that only need "too old to be current". */
    const val STALE_AFTER_MS = OLD_WITHIN_MS

    const val GOOD_ACCURACY_METERS = 10f
    const val MODERATE_ACCURACY_METERS = 30f

    /** Below this separation a compass direction has no useful meaning. */
    const val MIN_MEANINGFUL_DISTANCE_METERS = 5.0

    fun isValidLatitude(latitude: Double?): Boolean =
        latitude != null && !latitude.isNaN() && !latitude.isInfinite() && latitude in -90.0..90.0

    fun isValidLongitude(longitude: Double?): Boolean =
        longitude != null && !longitude.isNaN() && !longitude.isInfinite() && longitude in -180.0..180.0

    fun isValid(latitude: Double?, longitude: Double?): Boolean =
        isValidLatitude(latitude) && isValidLongitude(longitude)

    /**
     * Haversine distance in metres, or null when either position is not a valid coordinate.
     * Full precision is used: the inputs are never rounded.
     */
    fun distanceMeters(
        fromLatitude: Double?,
        fromLongitude: Double?,
        toLatitude: Double?,
        toLongitude: Double?
    ): Double? {
        if (!isValid(fromLatitude, fromLongitude)) return null
        if (!isValid(toLatitude, toLongitude)) return null

        val phi1 = Math.toRadians(fromLatitude!!)
        val phi2 = Math.toRadians(toLatitude!!)
        val deltaPhi = Math.toRadians(toLatitude - fromLatitude)
        val deltaLambda = Math.toRadians(toLongitude!! - fromLongitude!!)

        val a = sin(deltaPhi / 2).let { it * it } +
            cos(phi1) * cos(phi2) * sin(deltaLambda / 2).let { it * it }
        // min(1, …) keeps asin() defined when the two points are (nearly) antipodal.
        val c = 2 * asin(min(1.0, sqrt(a)))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Initial bearing in degrees (0 = north, 90 = east), or null when either position is invalid.
     * The bearing is the direction along the straight line to the other position, not a route.
     */
    fun bearingDegrees(
        fromLatitude: Double?,
        fromLongitude: Double?,
        toLatitude: Double?,
        toLongitude: Double?
    ): Double? {
        if (!isValid(fromLatitude, fromLongitude)) return null
        if (!isValid(toLatitude, toLongitude)) return null

        val phi1 = Math.toRadians(fromLatitude!!)
        val phi2 = Math.toRadians(toLatitude!!)
        val deltaLambda = Math.toRadians(toLongitude!! - fromLongitude!!)

        val y = sin(deltaLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(deltaLambda)
        val degrees = Math.toDegrees(atan2(y, x))
        return (degrees + 360.0) % 360.0
    }

    /** Eight-point compass name for a bearing: "north", "north-east", "east" and so on. */
    fun compassLabel(bearing: Double?): String {
        if (bearing == null || bearing.isNaN() || bearing.isInfinite()) return "unknown"
        val normalized = ((bearing % 360.0) + 360.0) % 360.0
        val index = (normalized / 45.0).roundToInt() % 8
        return COMPASS[index]
    }

    /**
     * Short, readable distance. Metres below one kilometre, kilometres above.
     * A small value is rounded for reading, never hidden behind "under 10 m".
     * Returns "not available" for a missing or invalid value, never a guessed number.
     */
    fun formatDistance(meters: Double?): String {
        if (meters == null || meters.isNaN() || meters.isInfinite() || meters < 0) return "not available"
        return when {
            meters < 1.0 -> "less than 1 m"
            meters < 1_000 -> "${meters.roundToLong()} m"
            meters < 10_000 -> String.format(Locale.US, "%.1f km", meters / 1_000)
            else -> String.format(Locale.US, "%.0f km", meters / 1_000)
        }
    }

    /** Which accuracy band a reported value belongs to. */
    fun accuracyBand(meters: Float?): AccuracyBand = when {
        meters == null || meters.isNaN() || meters <= 0f -> AccuracyBand.UNKNOWN
        meters <= GOOD_ACCURACY_METERS -> AccuracyBand.GOOD
        meters <= MODERATE_ACCURACY_METERS -> AccuracyBand.MODERATE
        else -> AccuracyBand.POOR
    }

    /**
     * How old a position is, based on the time of the fix (not the time the message arrived).
     * A sender may also mark its own fix as stale, which always wins.
     */
    fun freshness(
        fixTime: Long?,
        markedStale: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): LocationFreshness {
        if (fixTime == null || fixTime <= 0L) return LocationFreshness.UNKNOWN
        val age = now - fixTime
        // A fix from the future means the two clocks disagree; it is not proof of a new position.
        if (age < 0L) return LocationFreshness.UNKNOWN
        if (markedStale) return LocationFreshness.VERY_OLD
        return when {
            age <= FRESH_WITHIN_MS -> LocationFreshness.FRESH
            age <= RECENT_WITHIN_MS -> LocationFreshness.RECENT
            age <= OLD_WITHIN_MS -> LocationFreshness.OLD
            else -> LocationFreshness.VERY_OLD
        }
    }

    /**
     * Sum of two reported horizontal accuracies, or null when either value is missing.
     * It is a simple worst-case indicator for the reader, not a confidence interval.
     */
    fun combinedAccuracyMeters(first: Float?, second: Float?): Double? {
        if (first == null || second == null) return null
        if (first.isNaN() || second.isNaN() || first <= 0f || second <= 0f) return null
        return first.toDouble() + second.toDouble()
    }

    /**
     * Builds the distance sentence and says whether the uncertainty is larger than the distance.
     *
     * Example: 9 m apart with ±7 m and ±117 m gives "Approximately 9 m apart by reported
     * coordinates." and [uncertaintyHigh] = true, because the accuracies add up to 124 m.
     */
    fun distanceReport(
        meters: Double?,
        firstAccuracyMeters: Float?,
        secondAccuracyMeters: Float? = null
    ): DistanceReport? {
        if (meters == null || meters.isNaN() || meters.isInfinite() || meters < 0) return null
        val combined = combinedAccuracyMeters(firstAccuracyMeters, secondAccuracyMeters)
        val uncertaintyHigh = combined != null && combined > meters
        return DistanceReport(
            meters = meters,
            combinedAccuracyMeters = combined,
            uncertaintyHigh = uncertaintyHigh,
            bearingReliable = meters >= MIN_MEANINGFUL_DISTANCE_METERS &&
                (combined == null || combined <= meters),
            text = "Approximately ${formatDistance(meters)} apart by reported coordinates."
        )
    }

    /** Warning shown when the reported accuracies are larger than the measured distance. */
    fun uncertaintyNotice(report: DistanceReport?): String? {
        if (report == null || !report.uncertaintyHigh) return null
        val combined = report.combinedAccuracyMeters ?: return null
        return "GPS uncertainty is high (±${combined.roundToInt()} m together). " +
            "The actual separation may be significantly different."
    }

    /** Sentence used above the distance value so it is never read as a route length. */
    fun distanceSummary(meters: Double?): String = if (meters == null) {
        "Straight-line distance: not available"
    } else {
        "Straight-line distance: ${formatDistance(meters)}"
    }

    /** Direction sentence: "Direction: north-east (42°)" or an explicit "unknown". */
    fun bearingSummary(bearing: Double?): String {
        if (bearing == null) return "Direction: unknown"
        return "Direction: ${compassLabel(bearing)} (${bearing.roundToInt()}°)"
    }

    private val COMPASS = arrayOf(
        "north", "north-east", "east", "south-east",
        "south", "south-west", "west", "north-west"
    )
}
