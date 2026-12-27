package com.resqnet.location

import com.resqnet.data.preferences.AppPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks when live sharing may start and when an update is due. */
class LiveShareRulesTest {

    private val main = AppPreferences(
        shareLocation = true,
        locationConsentGranted = true
    )

    @Test
    fun sharingNeedsTheSettingsSwitch() {
        assertTrue(LiveShareRules.canShare(main))
        assertFalse(LiveShareRules.canShare(main.copy(shareLocation = false)))
        // The legacy consent flag is not set by any screen, so it must not block the explicit switch.
        assertTrue(LiveShareRules.canShare(main.copy(locationConsentGranted = false)))
    }

    @Test
    fun firstFixIsAlwaysSent() {
        assertTrue(
            LiveShareRules.shouldSend(
                latitude = 12.9716,
                longitude = 77.5946,
                lastLatitude = null,
                lastLongitude = null,
                lastSentAt = 0L,
                now = 0L
            )
        )
    }

    @Test
    fun aSmallMoveInsideTheIntervalIsNotSent() {
        assertFalse(
            LiveShareRules.shouldSend(
                latitude = 12.9716,
                longitude = 77.5947,
                lastLatitude = 12.9716,
                lastLongitude = 77.5946,
                lastSentAt = 10_000L,
                now = 10_000L + LiveShareRules.INTERVAL_MS / 2
            )
        )
    }

    @Test
    fun aBigMoveIsSentWithoutWaiting() {
        assertTrue(
            LiveShareRules.shouldSend(
                latitude = 12.9816,
                longitude = 77.5946,
                lastLatitude = 12.9716,
                lastLongitude = 77.5946,
                lastSentAt = 10_000L,
                now = 11_000L
            )
        )
    }

    @Test
    fun theUpdateIsSentAgainAfterOneMinute() {
        assertTrue(
            LiveShareRules.shouldSend(
                latitude = 12.9716,
                longitude = 77.5946,
                lastLatitude = 12.9716,
                lastLongitude = 77.5946,
                lastSentAt = 10_000L,
                now = 10_000L + LiveShareRules.INTERVAL_MS
            )
        )
    }
}
