package com.resqnet.notifications

import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.location.GeoMath

/** Phone ringer mode mapped into a pure rule value so the policy is unit-testable. */
enum class SosRingerState { NORMAL, VIBRATE, SILENT }

/** Sender-visible states of a submitted SOS. ACKNOWLEDGED requires a real acknowledgement. */
enum class SosSendStage {
    QUEUED,
    TRANSMITTED,
    ACKNOWLEDGED
}

/**
 * Everything the SOS notification and the in-app red alert display.
 * It is built from the accepted alert row only; missing data is shown as unavailable, never filled in.
 */
data class SosAlertContent(
    val alertId: String,
    val senderName: String,
    val receivedAt: Long,
    val categoryLabel: String,
    val description: String,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?
) {
    val title: String get() = TITLE
    val sender: String get() = senderName.trim().ifBlank { "Unknown device" }
    val hasCoordinates: Boolean get() = GeoMath.isValid(latitude, longitude)

    fun locationLine(): String = if (hasCoordinates) {
        buildString {
            append("Location: ")
            append(Formatters.coordinates(latitude, longitude))
            val acc = accuracyMeters
            if (acc != null && acc > 0f && !acc.isNaN()) {
                append(" (").append(Formatters.accuracy(acc)).append(")")
            }
        }
    } else {
        "Location: unavailable"
    }

    fun shortText(): String = "From: $sender · ${TimeUtil.clock(receivedAt)}"

    fun lines(): List<String> = buildList {
        add("Emergency assistance requested.")
        add("From: $sender")
        add("Received: ${TimeUtil.dateTime(receivedAt)}")
        add("Category: $categoryLabel")
        if (description.isNotBlank()) add(description)
        add(locationLine())
    }

    fun bigText(): String = lines().joinToString("\n")

    companion object {
        const val TITLE = "RESQNET — SOS EMERGENCY"
    }
}

/** Red confirmation shown to the sender after an SOS is stored. */
data class SosSentConfirmation(
    val alertId: String,
    val stage: SosSendStage,
    val headline: String,
    val detail: String,
    val categoryLabel: String,
    val locationLine: String
)

/**
 * Bounded, ordered set used to alert once for each accepted SOS id.
 * It is a pure class so the duplicate protection can be tested without Android.
 */
class SosAlertDedupe(private val maxEntries: Int = DEFAULT_MAX) {
    private val entries = LinkedHashSet<String>()

    /** True only the first time an id is claimed. */
    fun claim(id: String): Boolean {
        if (id.isBlank()) return false
        if (!entries.add(id)) return false
        trim()
        return true
    }

    fun remember(id: String) {
        if (id.isBlank()) return
        entries.remove(id)
        entries.add(id)
        trim()
    }

    fun contains(id: String): Boolean = entries.contains(id)

    fun snapshot(): List<String> = entries.toList()

    fun clear() = entries.clear()

    private fun trim() {
        while (entries.size > maxEntries.coerceAtLeast(1)) {
            val oldest = entries.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    companion object {
        const val DEFAULT_MAX = 400
    }
}

/**
 * Pure rules for the SOS emergency alert: vibration pattern, sound/ringer policy, dedupe id,
 * notification text and sender-side confirmation states.
 */
object SosAlertRules {

    /** Short pulse, pause, longer pulse, pause, short pulse. No repeat. */
    val EMERGENCY_VIBRATION_TIMINGS: LongArray = longArrayOf(0L, 250L, 150L, 650L, 150L, 250L)

    /** Shorter confirmation vibration for the sender. */
    val CONFIRM_VIBRATION_TIMINGS: LongArray = longArrayOf(0L, 120L, 100L, 180L)

    /** Passing -1 as repeat means the pattern plays once and stops. */
    const val VIBRATION_REPEAT = -1

    const val ALERT_SOUND_VOLUME = 0.85f
    const val CONFIRM_SOUND_VOLUME = 0.45f

    /**
     * The alert id stored by the receiver. A retransmitted SOS carries a fresh envelope id but the
     * same refId (the sender's alert id), so both copies resolve to the same alert and the second
     * one is rejected by the existing "store if absent" check. No second alert or alarm is made.
     */
    fun acceptedAlertId(envelopeId: String, refId: String): String =
        refId.trim().ifBlank { envelopeId }

    /** Respect silent mode, Do Not Disturb and missing vibration hardware. */
    fun shouldVibrate(ringer: SosRingerState, hasVibrator: Boolean, dndActive: Boolean): Boolean =
        hasVibrator && !dndActive && ringer != SosRingerState.SILENT

    /** Respect silent, vibrate-only and Do Not Disturb; never bypass system sound settings. */
    fun shouldPlaySound(ringer: SosRingerState, dndActive: Boolean): Boolean =
        !dndActive && ringer == SosRingerState.NORMAL

    /** True when a newly stored alert must trigger the emergency feedback and notification. */
    fun shouldAlertNewIncoming(alertId: String, ledgerClaims: (String) -> Boolean): Boolean =
        alertId.isNotBlank() && ledgerClaims(alertId)

    fun content(alert: SosAlertEntity): SosAlertContent = SosAlertContent(
        alertId = alert.id,
        senderName = alert.senderName,
        receivedAt = alert.createdAt,
        categoryLabel = alert.category.label,
        description = alert.description,
        latitude = alert.latitude,
        longitude = alert.longitude,
        accuracyMeters = alert.locationAccuracyMeters
    )

    /**
     * Sender-side red confirmation. "Acknowledged/Delivered" is only produced for DELIVERED, which
     * the mesh sets after a signed acknowledgement. A publish failure returns null so the screen
     * keeps its error banner instead of claiming success.
     */
    fun senderConfirmation(
        alert: SosAlertEntity,
        deliveryStatus: DeliveryStatus,
        publishFailed: Boolean = false
    ): SosSentConfirmation? {
        if (publishFailed) return null
        val stage = when (deliveryStatus) {
            DeliveryStatus.DELIVERED -> SosSendStage.ACKNOWLEDGED
            DeliveryStatus.SENT,
            DeliveryStatus.FORWARDED,
            DeliveryStatus.RECEIVED -> SosSendStage.TRANSMITTED
            else -> SosSendStage.QUEUED
        }
        val headline = when (stage) {
            SosSendStage.QUEUED -> "SOS SAVED — WAITING FOR CONNECTION"
            SosSendStage.TRANSMITTED -> "SOS TRANSMITTED — AWAITING ACKNOWLEDGEMENT"
            SosSendStage.ACKNOWLEDGED -> "SOS DELIVERED — ACKNOWLEDGED"
        }
        val detail = when (stage) {
            SosSendStage.QUEUED ->
                "The alert is in your encrypted outbox. It will be forwarded automatically when " +
                    "a valid peer connects. Delivery is not confirmed yet."
            SosSendStage.TRANSMITTED ->
                "Handed to nearby RESQNET device(s). Delivery is confirmed only when a device " +
                    "returns an acknowledgement."
            SosSendStage.ACKNOWLEDGED ->
                "Another device acknowledged your alert."
        }
        val locationLine = if (GeoMath.isValid(alert.latitude, alert.longitude)) {
            buildString {
                append("GPS location attached: ")
                append(Formatters.coordinates(alert.latitude, alert.longitude))
                val acc = alert.locationAccuracyMeters
                if (acc != null && acc > 0f && !acc.isNaN()) {
                    append(" (").append(Formatters.accuracy(acc)).append(")")
                }
            }
        } else {
            "Location unavailable — SOS sent without coordinates"
        }
        return SosSentConfirmation(
            alertId = alert.id,
            stage = stage,
            headline = headline,
            detail = detail,
            categoryLabel = alert.category.label,
            locationLine = locationLine
        )
    }
}
