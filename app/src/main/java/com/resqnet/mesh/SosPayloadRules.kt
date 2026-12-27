package com.resqnet.mesh

import com.resqnet.location.EmergencyLocationRules
import com.resqnet.location.IncomingLocationRules

/**
 * Validation for the structured emergency location packet.
 *
 * A packet that arrives off the wire is sanitized field by field before anything is stored: out of
 * range coordinates, impossible accuracy, an unsupported packet version, a bad battery percentage
 * or a future timestamp are dropped. Nothing is invented and no exception escapes.
 */
object SosPayloadRules {

    fun sanitize(
        payload: SosPayload,
        now: Long = System.currentTimeMillis()
    ): SosPayload {
        val location = IncomingLocationRules.sanitize(
            latitude = payload.latitude,
            longitude = payload.longitude,
            accuracyMeters = payload.accuracyMeters,
            fixTime = payload.locationTimestamp,
            markedStale = payload.locationIsStale,
            now = now
        )
        return payload.copy(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = location.accuracyMeters,
            locationTimestamp = location.fixTime,
            packetVersion = if (EmergencyLocationRules.isSupportedVersion(payload.packetVersion)) {
                payload.packetVersion
            } else {
                EmergencyLocationRules.PACKET_VERSION
            },
            emergencyId = payload.emergencyId?.trim()?.takeIf { it.isNotEmpty() && it.length <= 80 },
            senderId = payload.senderId?.trim()?.takeIf { it.isNotEmpty() && it.length <= 80 },
            sequence = payload.sequence.coerceAtLeast(0L),
            altitudeMeters = EmergencyLocationRules.sanitizeAltitude(payload.altitudeMeters),
            verticalAccuracyMeters = EmergencyLocationRules.sanitizeVerticalAccuracy(
                payload.verticalAccuracyMeters
            ),
            speedMps = EmergencyLocationRules.sanitizeSpeed(payload.speedMps),
            bearingDegrees = EmergencyLocationRules.sanitizeBearing(payload.bearingDegrees),
            batteryPercent = EmergencyLocationRules.sanitizeBatteryPercent(payload.batteryPercent),
            gpsAvailable = payload.gpsAvailable,
            locationAgeMs = payload.locationAgeMs?.takeIf { it >= 0L }
        )
    }

    /**
     * True when a packet has the minimum needed to be accepted: a supported version, a category
     * name, and either no coordinates or a valid pair with a usable timestamp.
     */
    fun isValid(payload: SosPayload, now: Long = System.currentTimeMillis()): Boolean {
        if (!EmergencyLocationRules.isSupportedVersion(payload.packetVersion)) return false
        if (payload.category.isBlank()) return false
        val hasAnyCoordinate = payload.latitude != null || payload.longitude != null
        if (!hasAnyCoordinate) return true
        val clean = sanitize(payload, now)
        return clean.latitude != null && clean.longitude != null && clean.locationTimestamp != null
    }
}
