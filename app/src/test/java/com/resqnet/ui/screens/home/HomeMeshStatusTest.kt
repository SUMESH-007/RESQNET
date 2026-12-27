package com.resqnet.ui.screens.home

import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import com.resqnet.data.model.UserRole
import com.resqnet.mesh.MeshState
import com.resqnet.mesh.TransportPeer
import com.resqnet.mesh.TransportState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home must never claim a working mesh without evidence. These tests pin the wording: a ready radio
 * with no peer says "NO PEERS CONNECTED" and names each radio and its real state.
 */
class HomeMeshStatusTest {

    private fun mesh(
        bluetooth: TransportStatus = TransportStatus.IDLE,
        wifi: TransportStatus = TransportStatus.IDLE,
        pending: Int = 0,
        peers: Int = 0
    ) = MeshState(
        running = true,
        transports = listOf(
            TransportState(TransportType.BLUETOOTH, bluetooth),
            TransportState(TransportType.WIFI_DIRECT, wifi)
        ),
        peers = List(peers) { index ->
            TransportPeer(
                peerId = "peer-$index",
                displayName = "Phone $index",
                role = UserRole.CITIZEN,
                transport = TransportType.BLUETOOTH,
                linkLabel = "AA:BB:CC:DD:EE:0$index",
                publicKey = "key",
                connectedAt = 0L,
                lastSeenAt = 0L
            )
        },
        pendingEnvelopes = pending
    )

    @Test
    fun `ready radios with no peer never say the mesh is ready`() {
        val banner = HomeMeshStatus.banner(mesh())

        assertTrue(banner.text.contains("NO PEERS CONNECTED"))
        assertTrue(banner.text.contains("Bluetooth: ready"))
        assertTrue(banner.text.contains("Wi-Fi Direct: ready"))
        assertFalse(banner.text.contains("MESH READY"))
    }

    @Test
    fun `a failed radio is named in the banner`() {
        val banner = HomeMeshStatus.banner(mesh(wifi = TransportStatus.ERROR))

        assertTrue(banner.text.contains("Wi-Fi Direct: error"))
        assertTrue(banner.text.contains("Bluetooth: ready"))
        assertTrue(banner.warning)
    }

    @Test
    fun `a switched-off Wi-Fi radio is not called ready`() {
        val banner = HomeMeshStatus.banner(mesh(wifi = TransportStatus.DISABLED))
        assertTrue(banner.text.contains("Wi-Fi Direct: off"))
    }

    @Test
    fun `no usable radio is reported as no radio`() {
        val banner = HomeMeshStatus.banner(
            mesh(bluetooth = TransportStatus.DISABLED, wifi = TransportStatus.ERROR)
        )

        assertTrue(banner.text.contains("NO RADIO AVAILABLE"))
        assertTrue(banner.warning)
    }

    @Test
    fun `a connected peer is reported as linked`() {
        val banner = HomeMeshStatus.banner(mesh(peers = 1, bluetooth = TransportStatus.CONNECTED))

        assertTrue(banner.text.contains("MESH LINKED · 1 device"))
        assertFalse(banner.warning)
    }

    @Test
    fun `a queued message is reported before a radio complaint`() {
        val banner = HomeMeshStatus.banner(
            mesh(pending = 3, bluetooth = TransportStatus.DISABLED, wifi = TransportStatus.DISABLED)
        )

        assertTrue(banner.text.contains("QUEUED · 3 message"))
        assertTrue(banner.warning)
    }
}
