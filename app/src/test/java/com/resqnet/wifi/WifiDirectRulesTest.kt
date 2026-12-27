package com.resqnet.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wi-Fi Direct failures must name the real reason. Before these rules, a switched-off Wi-Fi radio and
 * a busy framework produced the same generic "busy or unavailable" error.
 */
class WifiDirectRulesTest {

    @Test
    fun `a switched-off radio is reported as a Wi-Fi requirement`() {
        assertFalse(WifiDirectRules.canStart(wifiEnabled = false))
        val detail = WifiDirectRules.failureDetail(wifiEnabled = false, reason = WifiDirectRules.REASON_ERROR)
        assertTrue(detail.contains("Wi-Fi required for Wi-Fi Direct"))
        // The framework code must not hide the real reason.
        assertFalse(detail.contains("busy"))
    }

    @Test
    fun `an unsupported device is named as unsupported`() {
        assertEquals(
            WifiDirectRules.UNSUPPORTED_DETAIL,
            WifiDirectRules.failureDetail(wifiEnabled = true, reason = WifiDirectRules.REASON_UNSUPPORTED)
        )
        assertEquals(
            WifiDirectRules.UNSUPPORTED_DETAIL,
            WifiDirectRules.failureDetail(
                wifiEnabled = true,
                reason = WifiDirectRules.REASON_NO_SERVICE_REQUESTS
            )
        )
    }

    @Test
    fun `busy is reported as busy and is retried once`() {
        assertTrue(WifiDirectRules.failureDetail(true, WifiDirectRules.REASON_BUSY).contains("busy"))
        assertTrue(WifiDirectRules.shouldRetry(WifiDirectRules.REASON_BUSY))
        assertTrue(WifiDirectRules.shouldRetry(WifiDirectRules.REASON_ERROR))
        assertFalse(WifiDirectRules.shouldRetry(WifiDirectRules.REASON_UNSUPPORTED))
    }

    @Test
    fun `a finished search never reads as a running search`() {
        assertTrue(WifiDirectRules.finishedDetail(0).contains("finished"))
        assertTrue(WifiDirectRules.finishedDetail(0).contains("no peer"))
        assertTrue(WifiDirectRules.finishedDetail(2).contains("2 peer"))
    }

    @Test
    fun `a switched-on radio may start`() {
        assertTrue(WifiDirectRules.canStart(wifiEnabled = true))
    }
}
