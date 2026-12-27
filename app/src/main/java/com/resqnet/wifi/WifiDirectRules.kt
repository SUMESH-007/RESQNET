package com.resqnet.wifi

/**
 * Pure rules for Wi-Fi Direct failures, so the reason shown to the user can be unit-tested without
 * an Android framework and never degrades into a generic "error".
 *
 * [WifiDirectTransport] passes the raw `WifiP2pManager` reason code here; the numbers match the
 * framework constants (`ERROR` = 0, `BUSY` = 1, `P2P_UNSUPPORTED` = 2).
 */
object WifiDirectRules {

    /** `WifiP2pManager.ERROR` */
    const val REASON_ERROR = 0

    /** `WifiP2pManager.BUSY` */
    const val REASON_BUSY = 1

    /** `WifiP2pManager.P2P_UNSUPPORTED` */
    const val REASON_UNSUPPORTED = 2

    /** `WifiP2pManager.NO_SERVICE_REQUESTS` */
    const val REASON_NO_SERVICE_REQUESTS = 3

    /** The Wi-Fi radio itself is off: Wi-Fi Direct cannot work without it. */
    const val WIFI_OFF_DETAIL =
        "Wi-Fi required for Wi-Fi Direct · turn Wi-Fi on, then press Search again"

    const val UNSUPPORTED_DETAIL = "This device does not support Wi-Fi Direct"

    const val BUSY_DETAIL =
        "Wi-Fi Direct is busy · wait a moment and press Search again"

    /** Wi-Fi Direct cannot start while the Wi-Fi radio is off. */
    fun canStart(wifiEnabled: Boolean): Boolean = wifiEnabled

    /**
     * Plain-language reason for a failed framework request. A switched-off radio wins over the
     * framework code, because the framework reports the same generic failure for both cases.
     */
    fun failureDetail(wifiEnabled: Boolean, reason: Int): String = when {
        !wifiEnabled -> WIFI_OFF_DETAIL
        reason == REASON_UNSUPPORTED || reason == REASON_NO_SERVICE_REQUESTS -> UNSUPPORTED_DETAIL
        reason == REASON_BUSY -> BUSY_DETAIL
        else -> "Wi-Fi Direct could not start · turn Wi-Fi off and on, then press Search again"
    }

    /** True when a failed request is worth one immediate retry. */
    fun shouldRetry(reason: Int): Boolean =
        reason == REASON_BUSY || reason == REASON_ERROR

    /** A search that ended must not look like a search that is still running. */
    fun finishedDetail(peerCount: Int): String =
        if (peerCount == 0) {
            "Wi-Fi Direct search finished · no peer found"
        } else {
            "Wi-Fi Direct search finished · $peerCount peer(s) found"
        }
}
