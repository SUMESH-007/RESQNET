package com.resqnet.mesh

import com.resqnet.data.model.MeshMode
import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The mesh pill must follow the real radio state. A finished scan used to leave the UI on
 * "Searching" for the whole session.
 */
class MeshModeRulesTest {

    private fun state(status: TransportStatus, type: TransportType = TransportType.BLUETOOTH) =
        TransportState(type = type, status = status)

    @Test
    fun `a finished scan is ready, not searching`() {
        val transports = listOf(
            state(TransportStatus.IDLE, TransportType.BLUETOOTH),
            state(TransportStatus.ERROR, TransportType.WIFI_DIRECT)
        )

        assertEquals(MeshMode.READY, MeshModeRules.compute(true, transports, peerCount = 0))
        assertFalse(MeshModeRules.isScanning(transports))
    }

    @Test
    fun `a running scan is searching`() {
        val transports = listOf(state(TransportStatus.SCANNING))

        assertEquals(MeshMode.SEARCHING, MeshModeRules.compute(true, transports, peerCount = 0))
        assertTrue(MeshModeRules.isScanning(transports))
    }

    @Test
    fun `a link attempt is searching`() {
        assertEquals(
            MeshMode.SEARCHING,
            MeshModeRules.compute(true, listOf(state(TransportStatus.CONNECTING)), peerCount = 0)
        )
    }

    @Test
    fun `a connected peer is operational`() {
        assertEquals(
            MeshMode.OPERATIONAL,
            MeshModeRules.compute(true, listOf(state(TransportStatus.CONNECTED)), peerCount = 1)
        )
    }

    @Test
    fun `switched-off radios are degraded and a stopped engine is stopped`() {
        assertEquals(
            MeshMode.DEGRADED,
            MeshModeRules.compute(
                true,
                listOf(
                    state(TransportStatus.DISABLED, TransportType.BLUETOOTH),
                    state(TransportStatus.UNSUPPORTED, TransportType.WIFI_DIRECT)
                ),
                peerCount = 0
            )
        )
        assertEquals(MeshMode.STOPPED, MeshModeRules.compute(false, emptyList(), peerCount = 0))
    }

    @Test
    fun `missing permissions are reported before a search`() {
        assertEquals(
            MeshMode.PERMISSION_REQUIRED,
            MeshModeRules.compute(
                true,
                listOf(
                    state(TransportStatus.PERMISSION_REQUIRED, TransportType.BLUETOOTH),
                    state(TransportStatus.PERMISSION_REQUIRED, TransportType.WIFI_DIRECT)
                ),
                peerCount = 0
            )
        )
    }
}
