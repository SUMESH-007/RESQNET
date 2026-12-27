package com.resqnet.data

import com.resqnet.data.repository.RetentionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Retention must never be able to remove a pending emergency. These tests pin the boundary rules that
 * the Settings screen and the startup sweep rely on.
 */
class RetentionPolicyTest {

    private val now = 1_700_000_000_000L
    private val day = RetentionPolicy.DAY_MS

    @Test
    fun `keep everything means no cutoff and nothing is eligible`() {
        assertEquals(Long.MIN_VALUE, RetentionPolicy.cutoff(RetentionPolicy.FOREVER, now))
        assertFalse(RetentionPolicy.isEligible(now - 10_000 * day, RetentionPolicy.FOREVER, now))
    }

    @Test
    fun `cutoff is exactly the configured number of days back`() {
        assertEquals(now - 7 * day, RetentionPolicy.cutoff(7, now))
        assertTrue(RetentionPolicy.isEligible(now - 7 * day - 1, 7, now))
        assertFalse(RetentionPolicy.isEligible(now - 7 * day, 7, now))
        assertFalse(RetentionPolicy.isEligible(now - 6 * day, 7, now))
    }

    @Test
    fun `pending and open states are always protected`() {
        listOf("QUEUED", "SENT", "FORWARDED", "NEW", "ACKNOWLEDGED", "RESCUE_ASSIGNED", "RESCUING")
            .forEach { status ->
                assertTrue("$status should be protected", RetentionPolicy.isProtectedPending(status))
            }
        listOf("DELIVERED", "RECEIVED", "FAILED", "CANCELLED", "RESCUED", "CLOSED").forEach { status ->
            assertFalse("$status should be deletable", RetentionPolicy.isProtectedPending(status))
        }
    }

    @Test
    fun `negative or zero values never delete`() {
        assertFalse(RetentionPolicy.isEligible(0L, 0, now))
        assertFalse(RetentionPolicy.isEligible(0L, -5, now))
    }
}
