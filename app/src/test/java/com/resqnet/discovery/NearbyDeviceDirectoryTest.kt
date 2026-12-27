package com.resqnet.discovery

import com.resqnet.data.model.TransportType
import com.resqnet.mesh.DiscoveredDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules for "is this device here right now?".
 *
 * Every test drives a manual clock, so the expiry behaviour is checked without waiting.
 */
class NearbyDeviceDirectoryTest {

    private var now = 1_000_000L
    private val directory = NearbyDeviceDirectory(clock = { now })

    private fun scan(
        name: String,
        address: String?,
        transport: TransportType = TransportType.BLUETOOTH,
        connectable: Boolean = true
    ) = DiscoveredDevice(
        id = address ?: name,
        name = name,
        address = address,
        transport = transport,
        connectable = connectable
    )

    private fun only(): NearbyDevice = directory.snapshot(now).single()

    @Test
    fun `fresh scan result is discovered nearby`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Pixel 7", "AA:BB:CC:DD:EE:01"), now)

        val device = only()
        assertEquals(NearbyState.DISCOVERED, device.state)
        assertNull("no handshake yet", device.verifiedAt)
        assertNull("no identity before handshake", device.deviceId)
    }

    @Test
    fun `scan result expires after the discovery timeout`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Pixel 7", "AA:BB:CC:DD:EE:01"), now)

        now += NearbyRules.DISCOVERY_TTL_MS - 1
        assertEquals(NearbyState.DISCOVERED, only().state)

        now += 2
        assertEquals(NearbyState.UNAVAILABLE, only().state)
    }

    @Test
    fun `a new scan session drops earlier unverified results`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Pixel 7", "AA:BB:CC:DD:EE:01"), now)

        val dropped = directory.beginSession(now + 1_000)

        assertEquals(1, dropped)
        assertTrue(directory.snapshot(now + 1_000).isEmpty())
    }

    @Test
    fun `a new scan session keeps a verified device as history, not as nearby`() {
        directory.beginSession(now)
        directory.onVerifiedPeer(
            deviceId = "dev-1",
            displayName = "Pixel 7",
            transport = TransportType.BLUETOOTH,
            address = "AA:BB:CC:DD:EE:01",
            connectedAt = now
        )
        directory.onPeerDisconnected("dev-1", now)

        directory.beginSession(now + 1_000)

        val device = only()
        assertEquals(NearbyState.VERIFIED, device.state)
        assertNull("not discovered in the new session", device.discoveredAt)
    }

    @Test
    fun `only a handshake makes a device verified`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Pixel 7", "AA:BB:CC:DD:EE:01"), now)
        assertEquals(NearbyState.DISCOVERED, only().state)

        directory.onVerifiedPeer(
            deviceId = "dev-1",
            displayName = "Pixel 7",
            transport = TransportType.BLUETOOTH,
            address = "AA:BB:CC:DD:EE:01",
            connectedAt = now
        )

        val device = only()
        assertEquals(NearbyState.CONNECTED, device.state)
        assertEquals("dev-1", device.deviceId)
        assertNotNull(device.verifiedAt)
    }

    @Test
    fun `a closed link becomes verified history with a last seen time`() {
        directory.beginSession(now)
        directory.onVerifiedPeer("dev-1", "Pixel 7", TransportType.BLUETOOTH, "AA:BB", now)

        now += 5_000
        directory.onPeerDisconnected("dev-1", now)

        val device = only()
        assertEquals(NearbyState.VERIFIED, device.state)
        assertEquals(now, device.lastSeenAt)
        assertNull(device.connectedAt)
    }

    @Test
    fun `the same phone seen on both radios is one device`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Pixel 7", "AA:BB:CC:DD:EE:01", TransportType.BLUETOOTH), now)
        directory.onDiscovered(scan("Pixel 7", "02:11:22:33:44:55", TransportType.WIFI_DIRECT), now)

        val device = only()
        assertEquals(setOf(TransportType.BLUETOOTH, TransportType.WIFI_DIRECT), device.transports)
        assertEquals(2, device.addresses.size)
    }

    @Test
    fun `generic names are never merged`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Bluetooth device", "AA:BB:CC:DD:EE:01"), now)
        directory.onDiscovered(scan("Bluetooth device", "AA:BB:CC:DD:EE:02"), now)

        assertEquals(2, directory.snapshot(now).size)
    }

    @Test
    fun `a renamed device keeps one record and takes the new name`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Old name", "AA:BB:CC:DD:EE:01"), now)
        directory.onDiscovered(scan("New name", "AA:BB:CC:DD:EE:01"), now)

        val device = only()
        assertEquals("New name", device.displayName)
    }

    @Test
    fun `a verified device with a changed address is still one device`() {
        directory.beginSession(now)
        directory.onVerifiedPeer("dev-1", "Pixel 7", TransportType.WIFI_DIRECT, "02:11:22:33:44:55", now)
        directory.onPeerDisconnected("dev-1", now)

        directory.onDiscovered(scan("Pixel 7", "02:AA:BB:CC:DD:66", TransportType.WIFI_DIRECT), now)
        directory.onVerifiedPeer("dev-1", "Pixel 7", TransportType.WIFI_DIRECT, "02:AA:BB:CC:DD:66", now)

        val device = only()
        assertEquals("dev-1", device.deviceId)
        assertEquals(2, device.addresses.size)
    }

    @Test
    fun `historical directory records are known, never discovered`() {
        directory.addKnown("dev-9", "Old phone", TransportType.BLUETOOTH, "AA:00", now - 86_400_000)

        val device = only()
        assertEquals(NearbyState.KNOWN, device.state)
        assertEquals(now - 86_400_000, device.lastSeenAt)
        assertNull(device.discoveredAt)
    }

    @Test
    fun `prune removes stale unverified records and keeps verified ones`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Gone", "AA:BB:CC:DD:EE:01"), now)
        directory.onVerifiedPeer("dev-1", "Known", TransportType.BLUETOOTH, "AA:BB:CC:DD:EE:02", now)
        directory.onPeerDisconnected("dev-1", now)

        now += NearbyRules.UNVERIFIED_RETENTION_MS + 1
        val removed = directory.prune(now)

        assertEquals(1, removed)
        val remaining = directory.snapshot(now).single()
        assertEquals("dev-1", remaining.deviceId)
    }

    @Test
    fun `an unsupported device is never offered a connection`() {
        directory.beginSession(now)
        directory.onDiscovered(
            scan("Galaxy Buds", "AA:BB:CC:DD:EE:01", connectable = false),
            now
        )

        val device = only()
        assertFalse(device.connectable)
        assertNull(device.connectTarget())
    }

    @Test
    fun `a connected device has no connect target`() {
        directory.beginSession(now)
        directory.onVerifiedPeer("dev-1", "Pixel 7", TransportType.BLUETOOTH, "AA:BB", now)

        assertNull(only().connectTarget())
    }

    @Test
    fun `connect target carries the scanned address and transport`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Pixel 7", "AA:BB:CC:DD:EE:01"), now)

        val target = only().connectTarget()
        assertNotNull(target)
        assertEquals("AA:BB:CC:DD:EE:01", target!!.address)
        assertEquals(TransportType.BLUETOOTH, target.transport)
    }

    @Test
    fun `a device without an address cannot be dialled`() {
        directory.beginSession(now)
        directory.onDiscovered(scan("Hidden", null), now)

        assertNull(only().connectTarget())
    }

    @Test
    fun `discovery timeout is a reasonable bound`() {
        assertTrue(NearbyRules.DISCOVERY_TTL_MS in 30_000..300_000)
        assertTrue(NearbyRules.UNVERIFIED_RETENTION_MS > NearbyRules.DISCOVERY_TTL_MS)
    }
}
