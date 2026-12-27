package com.resqnet.ui.screens.chat

import com.resqnet.location.GeoMath
import com.resqnet.location.LocationSnapshot
import com.resqnet.location.LocationSource
import com.resqnet.location.LocationTarget

/** Phases of the chat location-share workflow. Nothing is sent before [PREVIEW] + user confirm. */
enum class LocationSharePhase {
    CLOSED,
    ACQUIRING,
    PREVIEW,
    SENDING,
    FAILED
}

/** State of the share-location bottom sheet. There is no message row while it is not SENDING. */
data class LocationShareUi(
    val phase: LocationSharePhase = LocationSharePhase.CLOSED,
    /** Optional note typed in the chat box that travels with the location. */
    val note: String = "",
    val startedAt: Long = 0L,
    /** The acquired fix. Never invented; null until a real provider returns one. */
    val snapshot: LocationSnapshot? = null,
    val error: String? = null
)

/** The one request that may create a location message, produced only by an explicit user confirm. */
data class LocationSendRequest(
    val note: String,
    val snapshot: LocationSnapshot
)

/**
 * Pure state machine for the share-location flow.
 *
 * The rules enforce the user contract:
 *  - opening the sheet only starts acquiring; it never produces a send request,
 *  - acquiring and previewing a position never produce a send request,
 *  - Cancel always returns to CLOSED with no request,
 *  - a confirm produces exactly one request, then moves to SENDING so a repeated tap is ignored,
 *  - a late GPS callback after Cancel/CLOSED is ignored.
 */
object LocationShareRules {

    const val DEFAULT_LOCATION_TEXT = "Shared location"

    fun isVisible(ui: LocationShareUi): Boolean = ui.phase != LocationSharePhase.CLOSED

    /** True while a share sheet is already open or a send is in progress. */
    fun isBusy(ui: LocationShareUi): Boolean = when (ui.phase) {
        LocationSharePhase.ACQUIRING,
        LocationSharePhase.PREVIEW,
        LocationSharePhase.SENDING -> true
        LocationSharePhase.CLOSED,
        LocationSharePhase.FAILED -> false
    }

    /** Opens the flow. Acquires a location but does not create or send a message. */
    fun open(note: String, now: Long): LocationShareUi = LocationShareUi(
        phase = LocationSharePhase.ACQUIRING,
        note = note.trim().take(2000),
        startedAt = now
    )

    /** Accepts a real fix only while the sheet is still waiting for one. */
    fun withLocation(ui: LocationShareUi, snapshot: LocationSnapshot): LocationShareUi {
        if (ui.phase != LocationSharePhase.ACQUIRING) return ui
        if (!GeoMath.isValid(snapshot.latitude, snapshot.longitude)) return ui
        return ui.copy(phase = LocationSharePhase.PREVIEW, snapshot = snapshot, error = null)
    }

    /** Records a real failure with its reason. Nothing is sent. */
    fun fail(ui: LocationShareUi, reason: String): LocationShareUi {
        if (ui.phase != LocationSharePhase.ACQUIRING && ui.phase != LocationSharePhase.SENDING) {
            return ui
        }
        return ui.copy(phase = LocationSharePhase.FAILED, error = reason)
    }

    /** Cancel closes the sheet and discards the fix. No request, no outbox row, no transmission. */
    @Suppress("UNUSED_PARAMETER")
    fun cancel(ui: LocationShareUi): LocationShareUi = LocationShareUi()

    fun canConfirm(ui: LocationShareUi): Boolean {
        if (ui.phase != LocationSharePhase.PREVIEW) return false
        val fix = ui.snapshot ?: return false
        return GeoMath.isValid(fix.latitude, fix.longitude)
    }

    /**
     * User tapped Send Location. Returns the next state and at most one request. The state moves to
     * SENDING, so a second tap returns no request and cannot create a duplicate message.
     */
    fun confirm(ui: LocationShareUi): Pair<LocationShareUi, LocationSendRequest?> {
        if (!canConfirm(ui)) return ui to null
        val fix = ui.snapshot ?: return ui to null
        return ui.copy(phase = LocationSharePhase.SENDING, error = null) to
            LocationSendRequest(note = ui.note.trim(), snapshot = fix)
    }

    fun canRetry(ui: LocationShareUi): Boolean =
        ui.phase == LocationSharePhase.FAILED || ui.phase == LocationSharePhase.PREVIEW

    /** True while the sheet is waiting for a fix; Cancel still works during this phase. */
    fun isAcquiring(ui: LocationShareUi): Boolean = ui.phase == LocationSharePhase.ACQUIRING

    fun isSending(ui: LocationShareUi): Boolean = ui.phase == LocationSharePhase.SENDING

    /** Initial message body used by the existing encrypted chat payload. */
    fun messageText(note: String): String = note.trim().ifEmpty { DEFAULT_LOCATION_TEXT }

    /** Target used to open the location detail screen from a preview. Owner is this device. */
    fun previewTarget(ui: LocationShareUi): LocationTarget? {
        val fix = ui.snapshot ?: return null
        if (!GeoMath.isValid(fix.latitude, fix.longitude)) return null
        return LocationTarget(
            latitude = fix.latitude,
            longitude = fix.longitude,
            accuracyMeters = fix.accuracyMeters,
            fixTime = fix.timestamp,
            ownerName = "You",
            source = LocationSource.CHAT,
            markedStale = fix.isStale
        )
    }
}
