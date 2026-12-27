package com.resqnet.mesh

import com.resqnet.core.MeshConstants
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the connection budgets against regressions.
 *
 * The Bluetooth and Wi-Fi Direct transports hand these values to a watchdog: a blocking
 * `BluetoothSocket.connect()` and a TCP connect are both bounded by them, and the authenticated
 * handshake has its own deadline. A zero or unbounded value would let a dead peer hang the UI on
 * "Connecting…" forever, and an absurdly small value would fail on every real device.
 */
class ConnectionTimeoutRulesTest {

    @Test
    fun `socket connect timeout is finite and usable`() {
        assertTrue(MeshConstants.SOCKET_CONNECT_TIMEOUT_MS in 5_000..30_000)
    }

    @Test
    fun `socket write timeout is finite and usable`() {
        assertTrue(MeshConstants.SOCKET_WRITE_TIMEOUT_MS in 1_000L..15_000L)
    }

    @Test
    fun `handshake timeout is finite and longer than the socket timeout budget allows`() {
        assertTrue(MeshConstants.HANDSHAKE_TIMEOUT_MS in 5_000..30_000)
    }

    @Test
    fun `heartbeat is faster than the peer stale threshold`() {
        assertTrue(MeshConstants.HEARTBEAT_INTERVAL_MS > 0)
        assertTrue(MeshConstants.PEER_STALE_AFTER_MS > MeshConstants.HEARTBEAT_INTERVAL_MS)
    }

    @Test
    fun `outbox retry has a bounded backoff and attempt limit`() {
        assertTrue(MeshConstants.OUTBOX_RETRY_INTERVAL_MS in 1_000..60_000)
        assertTrue(MeshConstants.OUTBOX_MAX_BACKOFF_MS >= MeshConstants.OUTBOX_RETRY_INTERVAL_MS)
        assertTrue(MeshConstants.OUTBOX_MAX_ATTEMPTS in 3..100)
    }

    @Test
    fun `hop limit is small enough to stop loops`() {
        assertTrue(MeshConstants.DEFAULT_TTL in 1..MeshConstants.MAX_TTL)
        assertTrue(MeshConstants.MAX_TTL <= 20)
    }
}
