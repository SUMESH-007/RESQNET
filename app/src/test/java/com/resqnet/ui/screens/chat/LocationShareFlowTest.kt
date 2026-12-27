package com.resqnet.ui.screens.chat

import com.resqnet.location.LocationSnapshot
import com.resqnet.location.LocationSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The share-location contract: opening or acquiring a position never sends anything, Cancel sends
 * nothing, and confirming once creates exactly one send request even when the user taps twice.
 */
class LocationShareFlowTest {

    private fun fix(
        latitude: Double = 11.037508,
        longitude: Double = 76.924873,
        accuracy: Float? = 12f,
        timestamp: Long = 1_700_000_000_000L,
        provider: String = "gps",
        stale: Boolean = false
    ) = LocationSnapshot(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracy,
        timestamp = timestamp,
        provider = provider,
        isStale = stale
    )

    @Test
    fun `opening the share sheet acquires but does not send`() {
        val ui = LocationShareRules.open("Under the bridge", now = 10_000L)
        assertEquals(LocationSharePhase.ACQUIRING, ui.phase)
        assertEquals("Under the bridge", ui.note)
        assertEquals(10_000L, ui.startedAt)
        assertNull(ui.snapshot)
        assertFalse(LocationShareRules.canConfirm(ui))
        val (after, request) = LocationShareRules.confirm(ui)
        assertNull("Opening must not create a send request", request)
        assertEquals(LocationSharePhase.ACQUIRING, after.phase)
    }

    @Test
    fun `acquiring a location shows a preview and still does not send`() {
        val acquiring = LocationShareRules.open("", now = 10_000L)
        val preview = LocationShareRules.withLocation(acquiring, fix())
        assertEquals(LocationSharePhase.PREVIEW, preview.phase)
        assertNotNull(preview.snapshot)
        assertEquals(11.037508, preview.snapshot!!.latitude, 0.0)
        assertEquals(76.924873, preview.snapshot!!.longitude, 0.0)
        assertFalse("Preview alone must not send", LocationShareRules.isSending(preview))
        assertTrue(LocationShareRules.canConfirm(preview))
    }

    @Test
    fun `cancel from the preview returns to closed and produces no request`() {
        val preview = LocationShareRules.withLocation(
            LocationShareRules.open("note", 1_000L),
            fix()
        )
        val cancelled = LocationShareRules.cancel(preview)
        assertEquals(LocationSharePhase.CLOSED, cancelled.phase)
        assertNull(cancelled.snapshot)
        assertFalse(LocationShareRules.isVisible(cancelled))
        assertNull(LocationShareRules.confirm(cancelled).second)
    }

    @Test
    fun `a late location after cancel cannot reopen the preview`() {
        val cancelled = LocationShareRules.cancel(
            LocationShareRules.open("", 1_000L)
        )
        val late = LocationShareRules.withLocation(cancelled, fix())
        assertEquals(LocationSharePhase.CLOSED, late.phase)
        assertNull(late.snapshot)
        assertNull(LocationShareRules.confirm(late).second)
    }

    @Test
    fun `confirm produces exactly one request and a second tap is ignored`() {
        val preview = LocationShareRules.withLocation(
            LocationShareRules.open("I am here", 1_000L),
            fix()
        )
        val (sending, firstRequest) = LocationShareRules.confirm(preview)
        assertNotNull(firstRequest)
        assertEquals(LocationSharePhase.SENDING, sending.phase)
        assertEquals("I am here", firstRequest!!.note)
        assertEquals(11.037508, firstRequest.snapshot.latitude, 0.0)
        assertEquals(12f, firstRequest.snapshot.accuracyMeters)

        val (stillSending, secondRequest) = LocationShareRules.confirm(sending)
        assertNull("A repeated tap must not create a second message", secondRequest)
        assertEquals(LocationSharePhase.SENDING, stillSending.phase)
    }

    @Test
    fun `a failure allows retry and never sends by itself`() {
        val failed = LocationShareRules.fail(
            LocationShareRules.open("", 1_000L),
            "No GPS fix yet. Nothing was sent."
        )
        assertEquals(LocationSharePhase.FAILED, failed.phase)
        assertTrue(LocationShareRules.canRetry(failed))
        assertEquals("No GPS fix yet. Nothing was sent.", failed.error)
        assertNull(LocationShareRules.confirm(failed).second)
    }

    @Test
    fun `invalid coordinates are never accepted as a preview`() {
        val acquiring = LocationShareRules.open("", 1_000L)
        val after = LocationShareRules.withLocation(acquiring, fix(latitude = Double.NaN))
        assertEquals(LocationSharePhase.ACQUIRING, after.phase)
        assertNull(after.snapshot)
        assertFalse(LocationShareRules.canConfirm(after))
    }

    @Test
    fun `stale fix stays visible as stale in the preview target and never improved`() {
        val stale = fix(stale = true, accuracy = 255f, timestamp = 1_600_000_000_000L)
        val preview = LocationShareRules.withLocation(LocationShareRules.open("", 1_000L), stale)
        val target = LocationShareRules.previewTarget(preview)
        assertNotNull(target)
        assertEquals(11.037508, target!!.latitude, 0.0)
        assertEquals(255f, target.accuracyMeters)
        assertTrue(target.markedStale)
        assertEquals("You", target.ownerName)
        assertEquals(LocationSource.CHAT, target.source)
        assertEquals(1_600_000_000_000L, target.fixTime)
    }

    @Test
    fun `message text uses the note and falls back to the default label`() {
        assertEquals("Shared location", LocationShareRules.messageText(""))
        assertEquals("Shared location", LocationShareRules.messageText("   "))
        assertEquals("Near the school", LocationShareRules.messageText(" Near the school "))
    }

    @Test
    fun `a busy sheet blocks a second start`() {
        assertFalse(LocationShareRules.isBusy(LocationShareUi()))
        assertTrue(LocationShareRules.isBusy(LocationShareRules.open("", 1L)))
        val preview = LocationShareRules.withLocation(LocationShareRules.open("", 1L), fix())
        assertTrue(LocationShareRules.isBusy(preview))
        val (sending, _) = LocationShareRules.confirm(preview)
        assertTrue(LocationShareRules.isBusy(sending))
        assertFalse(
            ChatSendRules.canStartLocationShare(
                sending = false,
                busyShareSheet = LocationShareRules.isBusy(sending)
            )
        )
        val failed = LocationShareRules.fail(LocationShareRules.open("", 1L), "no fix")
        assertFalse(LocationShareRules.isBusy(failed))
        assertTrue(ChatSendRules.canStartLocationShare(false, LocationShareRules.isBusy(failed)))
    }
}
