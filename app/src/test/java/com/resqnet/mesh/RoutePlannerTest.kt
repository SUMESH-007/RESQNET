package com.resqnet.mesh

import com.resqnet.data.model.ConnectivitySnapshot
import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutePlannerTest {

    private fun transport(
        type: TransportType,
        status: TransportStatus,
        supported: Boolean = true
    ) = TransportState(type = type, status = status, supported = supported)

    @Test
    fun `one linked peer makes local delivery possible`() {
        val route = RoutePlanner.plan(
            internet = ConnectivitySnapshot(internetAvailable = false, validated = false),
            transports = listOf(
                transport(TransportType.BLUETOOTH, TransportStatus.CONNECTED),
                transport(TransportType.WIFI_DIRECT, TransportStatus.IDLE)
            ),
            activePeers = 1,
            pendingMessages = 0
        )
        assertTrue(route.meshReady)
        assertTrue(route.canDeliverNow)
        assertEquals("Local mesh · 1 linked", route.summary)
    }

    @Test
    fun `an advertised but unvalidated internet is not usable`() {
        val route = RoutePlanner.plan(
            internet = ConnectivitySnapshot(internetAvailable = true, validated = false),
            transports = emptyList(),
            activePeers = 0,
            pendingMessages = 2
        )
        assertFalse(route.internetUsable)
        assertFalse(route.meshReady)
        assertEquals("No radio available · check Bluetooth and Wi-Fi Direct", route.summary)
    }

    @Test
    fun `internet availability never changes the delivery path`() {
        val withoutInternet = RoutePlanner.plan(
            internet = ConnectivitySnapshot(internetAvailable = false, validated = false),
            transports = emptyList(),
            activePeers = 0,
            pendingMessages = 0
        )
        val withInternet = RoutePlanner.plan(
            internet = ConnectivitySnapshot(
                internetAvailable = true,
                validated = true,
                networkType = "Wi-Fi"
            ),
            transports = emptyList(),
            activePeers = 0,
            pendingMessages = 0
        )
        assertTrue(withInternet.internetUsable)
        // Option A: a working internet connection adds no delivery path and no new wording.
        assertFalse(withInternet.canDeliverNow)
        assertEquals(withoutInternet.meshReady, withInternet.meshReady)
        assertEquals(withoutInternet.summary, withInternet.summary)
    }

    @Test
    fun `a switched-off radio is named in the delivery path`() {
        val route = RoutePlanner.plan(
            internet = ConnectivitySnapshot(),
            transports = listOf(
                transport(TransportType.BLUETOOTH, TransportStatus.DISABLED),
                transport(TransportType.WIFI_DIRECT, TransportStatus.ERROR)
            ),
            activePeers = 0,
            pendingMessages = 0
        )
        assertFalse(route.canDeliverNow)
        assertEquals("No radio available · check Bluetooth and Wi-Fi Direct", route.summary)
    }

    @Test
    fun `validated internet does not become an online route without a backend`() {
        val route = RoutePlanner.plan(
            internet = ConnectivitySnapshot(
                internetAvailable = true,
                validated = true,
                networkType = "Wi-Fi"
            ),
            transports = listOf(transport(TransportType.BLUETOOTH, TransportStatus.IDLE)),
            activePeers = 0,
            pendingMessages = 0
        )
        assertTrue(route.internetUsable)
        assertFalse(route.onlineTransportConfigured)
        assertTrue(route.meshReady)
        assertEquals("Local mesh ready · no peer linked", route.summary)
    }

    @Test
    fun `permission denied, off adapter and error are not ready`() {
        val route = RoutePlanner.plan(
            internet = ConnectivitySnapshot(),
            transports = listOf(
                transport(TransportType.BLUETOOTH, TransportStatus.PERMISSION_REQUIRED),
                transport(TransportType.WIFI_DIRECT, TransportStatus.DISABLED)
            ),
            activePeers = 0,
            pendingMessages = 3
        )
        assertFalse(route.bluetoothReady)
        assertFalse(route.wifiDirectReady)
        assertFalse(route.meshReady)
        assertEquals(3, route.pendingMessages)
    }

    @Test
    fun `an unsupported radio is never ready`() {
        val route = RoutePlanner.plan(
            internet = ConnectivitySnapshot(),
            transports = listOf(
                transport(TransportType.BLUETOOTH, TransportStatus.IDLE, supported = false),
                transport(TransportType.WIFI_DIRECT, TransportStatus.ERROR)
            ),
            activePeers = 0,
            pendingMessages = 0
        )
        assertFalse(route.meshReady)
    }

    @Test
    fun `queued messages are reported while a radio is still searching`() {
        val route = RoutePlanner.plan(
            internet = ConnectivitySnapshot(),
            transports = listOf(transport(TransportType.BLUETOOTH, TransportStatus.SCANNING)),
            activePeers = 0,
            pendingMessages = 4
        )
        assertTrue(route.meshReady)
        assertEquals("Local mesh ready · 4 waiting for a peer", route.summary)
    }
}
