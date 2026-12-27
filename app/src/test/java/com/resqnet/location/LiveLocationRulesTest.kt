package com.resqnet.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLocationRulesTest {

    private fun fix(
        deviceId: String = "device-b",
        sequence: Long = 1L,
        sentAt: Long = 1_000L,
        fixTime: Long = 1_000L,
        accuracy: Float? = 12f
    ) = LiveFix(
        deviceId = deviceId,
        deviceName = "Grace",
        latitude = 12.9716,
        longitude = 77.5946,
        accuracyMeters = accuracy,
        fixTime = fixTime,
        sentAt = sentAt,
        sequence = sequence
    )

    @Test
    fun firstUpdateIsAccepted() {
        assertTrue(LiveLocationRules.shouldAccept(fix(), null))
    }

    @Test
    fun newerSequenceIsAccepted() {
        val current = fix(sequence = 2L, sentAt = 2_000L)
        assertTrue(LiveLocationRules.shouldAccept(fix(sequence = 3L, sentAt = 3_000L), current))
    }

    @Test
    fun olderSequenceIsRejected() {
        val current = fix(sequence = 5L, sentAt = 5_000L)
        assertFalse(LiveLocationRules.shouldAccept(fix(sequence = 4L, sentAt = 9_000L), current))
    }

    @Test
    fun duplicateIsRejected() {
        val current = fix(sequence = 5L, sentAt = 5_000L)
        assertFalse(LiveLocationRules.shouldAccept(fix(sequence = 5L, sentAt = 5_000L), current))
    }

    @Test
    fun sameSequenceWithNewerTimeIsAccepted() {
        val current = fix(sequence = 5L, sentAt = 5_000L)
        assertTrue(LiveLocationRules.shouldAccept(fix(sequence = 5L, sentAt = 6_000L), current))
    }

    @Test
    fun updateBecomesStaleAfterTwoMinutes() {
        val f = fix(sentAt = 0L)
        assertFalse(f.isStale(LiveLocationRules.STALE_AFTER_MS))
        assertTrue(f.isStale(LiveLocationRules.STALE_AFTER_MS + 1))
    }

    @Test
    fun updateIsDroppedAfterTenMinutes() {
        val f = fix(sentAt = 0L)
        assertFalse(f.isExpired(LiveLocationRules.DROP_AFTER_MS))
        assertTrue(f.isExpired(LiveLocationRules.DROP_AFTER_MS + 1))
    }

    @Test
    fun pruneKeepsOnlyRecentFixes() {
        val fresh = fix(deviceId = "a", sentAt = 1_000L)
        val old = fix(deviceId = "b", sentAt = 1_000L)
        val pruned = LiveLocationRules.prune(
            mapOf("a" to fresh, "b" to old),
            now = 1_000L + LiveLocationRules.DROP_AFTER_MS + 1
        )
        assertTrue(pruned.isEmpty())
    }

    @Test
    fun descriptionSaysWhenNoRecentUpdate() {
        val stale = fix(sentAt = 0L, fixTime = 0L)
        val text = LiveLocationRules.describe(stale, now = 300_000L)
        assertTrue(text.contains("no recent update"))
    }

    @Test
    fun descriptionKeepsAccuracyAndDistanceApart() {
        val text = LiveLocationRules.describe(fix(accuracy = 12f), now = 1_500L)
        assertTrue(text.contains("accuracy 12 m"))
        assertEquals(false, text.contains("road"))
    }
}
