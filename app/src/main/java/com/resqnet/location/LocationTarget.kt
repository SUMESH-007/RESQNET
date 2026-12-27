package com.resqnet.location

/** Where a shared position came from, so the detail screen can say what it is. */
enum class LocationSource(val label: String) {
    SOS("SOS alert"),
    CHAT("Shared location"),
    SAFETY("Safety status"),
    SELF("My location")
}

/**
 * One position to show on the map.
 *
 * The value is built from a stored message, an SOS alert or a safety status. It carries exactly what
 * the sender reported: coordinates, accuracy, fix time and name. Nothing is filled in when the data
 * is missing.
 */
data class LocationTarget(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float? = null,
    val fixTime: Long? = null,
    val ownerName: String = "",
    val source: LocationSource = LocationSource.CHAT,
    val markedStale: Boolean = false,
    /** SOS alert id when this position belongs to an emergency alert; the details screen then
     *  follows that alert row so location updates are shown live. */
    val emergencyId: String? = null
) {
    /** False when the numbers are not a real coordinate; no map is drawn and no distance is shown. */
    val isPlaceable: Boolean get() = GeoMath.isValid(latitude, longitude)

    fun ownerLabel(): String = ownerName.trim().ifBlank { "Unknown device" }

    fun freshness(now: Long = System.currentTimeMillis()): LocationFreshness =
        GeoMath.freshness(fixTime, markedStale, now)

    /** Query value for a navigation route. Absent numbers become "-" so no value is invented. */
    fun toRouteQuery(): String = buildString {
        append(ARG_LATITUDE).append('=').append(latitude.toString())
        append('&').append(ARG_LONGITUDE).append('=').append(longitude.toString())
        append('&').append(ARG_ACCURACY).append('=')
            .append(accuracyMeters?.toString() ?: ABSENT)
        append('&').append(ARG_FIX_TIME).append('=')
            .append(fixTime?.toString() ?: ABSENT)
        append('&').append(ARG_OWNER).append('=').append(percentEncode(ownerLabel()))
        append('&').append(ARG_SOURCE).append('=').append(source.name)
        append('&').append(ARG_STALE).append('=').append(markedStale.toString())
        emergencyId?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
            append('&').append(ARG_EMERGENCY_ID).append('=').append(percentEncode(id))
        }
    }

    companion object {
        const val ARG_LATITUDE = "lat"
        const val ARG_LONGITUDE = "lon"
        const val ARG_ACCURACY = "acc"
        const val ARG_FIX_TIME = "fix"
        const val ARG_OWNER = "owner"
        const val ARG_SOURCE = "source"
        const val ARG_STALE = "stale"
        const val ARG_EMERGENCY_ID = "eid"

        /** Marker written into the route when a value does not exist. */
        const val ABSENT = "-"

        /**
         * Rebuilds the value from navigation arguments. Returns null when the coordinates are
         * missing or not numbers: the screen then says the location is unavailable instead of
         * drawing a marker at 0,0.
         */
        fun fromArgs(
            latitude: String?,
            longitude: String?,
            accuracy: String? = null,
            fixTime: String? = null,
            owner: String? = null,
            source: String? = null,
            stale: String? = null,
            emergency: String? = null
        ): LocationTarget? {
            val lat = latitude?.trim()?.toDoubleOrNull() ?: return null
            val lon = longitude?.trim()?.toDoubleOrNull() ?: return null
            if (lat.isNaN() || lon.isNaN()) return null
            return LocationTarget(
                latitude = lat,
                longitude = lon,
                accuracyMeters = accuracy?.trim()?.toFloatOrNull()?.takeIf { it > 0f },
                fixTime = fixTime?.trim()?.toLongOrNull()?.takeIf { it > 0L },
                ownerName = owner.orEmpty().trim(),
                source = LocationSource.entries.firstOrNull { it.name == source } ?: LocationSource.CHAT,
                markedStale = stale?.trim()?.toBooleanStrictOrNull() ?: false,
                emergencyId = emergency?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

        /**
         * Percent-encoding for one query value. Android's Uri.encode is not used so that this file
         * stays testable on the JVM without the Android framework.
         */
        fun percentEncode(value: String): String {
            val builder = StringBuilder(value.length + 8)
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val unsigned = byte.toInt() and 0xFF
                val char = unsigned.toChar()
                val safe = unsigned < 0x80 && (
                    char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' ||
                        char == '-' || char == '_' || char == '.' || char == '~'
                    )
                if (safe) {
                    builder.append(char)
                } else {
                    builder.append('%')
                        .append(HEX[unsigned ushr 4])
                        .append(HEX[unsigned and 0x0F])
                }
            }
            return builder.toString()
        }

        private const val HEX = "0123456789ABCDEF"
    }
}
