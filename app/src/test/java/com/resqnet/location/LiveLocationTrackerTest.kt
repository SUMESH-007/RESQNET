package com.resqnet.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks the store that feeds the map markers. One sender must always have exactly one marker, and
 * a late or broken update must never move it.
 */
class LiveLocationTrackerTest {

    private val tracker = LiveLocationTracker()

    private fun accept(
        deviceId: String = "device-b",
        latitude: Double = 12.9716,
        longitude: Double = 77.5946,
        sequence: Long = 1L,
        sentAt: Long = 1_000L,
        now: Long = 1_000L,
        deviceName: String = "Grace"
    ): Boolean = tracker.accept(
        deviceId = deviceId,
        deviceName = deviceName,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = 9f,
        fixTime = sentAt,
        sentAt = sentAt,
        sequence = sequence,
        now = now
    )

    @Test
    fun firstFixCreatesOneMarkerForTheSender() {
        assertTrue(accept())
        assertEquals(1, tracker.fixes.value.size)
        val fix = tracker.fixes.value.getValue("device-b")
        assertEquals("device-b", fix.deviceId)
        assertEquals("Grace", fix.deviceName)
    }

    @Test
    fun updateFromSameDeviceMovesTheMarkerInsteadOfAddingAnother() {
        accept(latitude = 12.9716, longitude = 77.5946, sequence = 1L, sentAt = 1_000L)
        assertTrue(
            accept(latitude = 12.9800, longitude = 77.6000, sequence = 2L, sentAt = 61_000L, now = 61_000L)
        )
        assertEquals(1, tracker.fixes.value.size)
        val fix = tracker.fixes.value.getValue("device-b")
        assertEquals(12.9800, fix.latitude, 0.0)
        assertEquals(77.6000, fix.longitude, 0.0)
    }

    @Test
    fun anOlderSequenceDoesNotMoveTheMarker() {
        accept(latitude = 12.9716, longitude = 77.5946, sequence = 5L, sentAt = 5_000L, now = 5_000L)
        assertFalse(
            accept(latitude = 13.0000, longitude = 78.0000, sequence = 4L, sentAt = 9_000L, now = 9_000L)
        )
        assertEquals(12.9716, tracker.fixes.value.getValue("device-b").latitude, 0.0)
    }

    @Test
    fun invalidCoordinatesAreRejected() {
        assertFalse(accept(latitude = Double.NaN, longitude = 77.5946))
        assertFalse(accept(latitude = 12.9716, longitude = 200.0))
        assertTrue(tracker.fixes.value.isEmpty())
    }

    @Test
    fun twoDevicesKeepSeparateMarkers() {
        accept(deviceId = "device-a", latitude = 12.9716, deviceName = "Ada")
        accept(deviceId = "device-b", latitude = 13.0800, deviceName = "Grace")
        assertEquals(2, tracker.fixes.value.size)
        assertEquals("Ada", tracker.fixes.value.getValue("device-a").deviceName)
        assertEquals("Grace", tracker.fixes.value.getValue("device-b").deviceName)
    }

    @Test
    fun expiredMarkerIsRemovedAndFreshOneKept() {
        accept(deviceId = "device-a", sentAt = 0L, now = 0L)
        val later = LiveLocationRules.DROP_AFTER_MS + 1
        accept(deviceId = "device-b", sentAt = later, now = later)

        val fixes = tracker.fixes.value
        assertEquals(1, fixes.size)
        assertNull(fixes["device-a"])
        assertTrue(fixes.containsKey("device-b"))
    }

    @Test
    fun aMarkerOlderThanTwoMinutesIsStale() {
        accept(sentAt = 0L, now = 0L)
        val fix = tracker.fixes.value.getValue("device-b")
        assertFalse(fix.isStale(LiveLocationRules.STALE_AFTER_MS))
        assertTrue(fix.isStale(LiveLocationRules.STALE_AFTER_MS + 1))
    }

    @Test
    fun removeDropsOnlyThatDevice() {
        accept(deviceId = "device-a")
        accept(deviceId = "device-b")
        tracker.remove("device-a")
        assertEquals(1, tracker.fixes.value.size)
        assertTrue(tracker.fixes.value.containsKey("device-b"))
    }

    @Test
    fun clearDropsEveryMarker() {
        accept(deviceId = "device-a")
        accept(deviceId = "device-b")
        tracker.clear()
        assertTrue(tracker.fixes.value.isEmpty())
    }

    @Test
    fun aRejectedUpdateDoesNotReportAChange() {
        accept(sequence = 3L)
        assertFalse(accept(sequence = 3L))
    }
}
