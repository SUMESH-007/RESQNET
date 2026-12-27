package com.resqnet.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The filter decides which devices the Bluetooth screen may offer a Connect action for. These tests
 * pin the decision so a headset or an iPhone can never be presented as a connectable RESQNET peer.
 */
class BluetoothPeerFilterTest {

    @Test
    fun `phone and computer classes are peer candidates`() {
        assertEquals(
            BluetoothPeerFilter.Verdict.PEER_CANDIDATE,
            BluetoothPeerFilter.verdict("Pixel 7", BluetoothPeerFilter.MAJOR_PHONE)
        )
        assertEquals(
            BluetoothPeerFilter.Verdict.PEER_CANDIDATE,
            BluetoothPeerFilter.verdict("Laptop", BluetoothPeerFilter.MAJOR_COMPUTER)
        )
        assertEquals(
            BluetoothPeerFilter.Verdict.PEER_CANDIDATE,
            BluetoothPeerFilter.verdict("Unknown device", 0)
        )
    }

    @Test
    fun `audio video and input devices are never peers`() {
        listOf(
            BluetoothPeerFilter.MAJOR_AUDIO_VIDEO,
            BluetoothPeerFilter.MAJOR_PERIPHERAL,
            BluetoothPeerFilter.MAJOR_IMAGING,
            BluetoothPeerFilter.MAJOR_WEARABLE,
            BluetoothPeerFilter.MAJOR_TOY,
            BluetoothPeerFilter.MAJOR_HEALTH
        ).forEach { major ->
            assertEquals(
                "major class $major must be rejected",
                BluetoothPeerFilter.Verdict.NOT_A_PEER_DEVICE,
                BluetoothPeerFilter.verdict("Some device", major)
            )
        }
    }

    @Test
    fun `full bluetooth class value keeps its major class`() {
        // A real device class carries service bits below the major-class mask.
        val headsetClass = BluetoothPeerFilter.MAJOR_AUDIO_VIDEO or 0x0018
        assertEquals(BluetoothPeerFilter.MAJOR_AUDIO_VIDEO, BluetoothPeerFilter.majorClass(headsetClass))
        assertEquals(
            BluetoothPeerFilter.Verdict.NOT_A_PEER_DEVICE,
            BluetoothPeerFilter.verdict("WH-1000XM4", headsetClass)
        )
    }

    @Test
    fun `ios devices are reported as unsupported rather than connectable`() {
        val verdict = BluetoothPeerFilter.verdict("John's iPhone", BluetoothPeerFilter.MAJOR_PHONE)
        assertEquals(BluetoothPeerFilter.Verdict.UNSUPPORTED_PLATFORM, verdict)
        assertFalse(BluetoothPeerFilter.canConnect(verdict))
        assertTrue(BluetoothPeerFilter.describe(verdict, paired = true).contains("Android"))
    }

    @Test
    fun `ios detection is case insensitive and ignores unrelated names`() {
        assertTrue(BluetoothPeerFilter.looksLikeIos("IPAD PRO"))
        assertTrue(BluetoothPeerFilter.looksLikeIos("Apple Watch"))
        assertFalse(BluetoothPeerFilter.looksLikeIos("Redmi Note"))
        assertFalse(BluetoothPeerFilter.looksLikeIos(null))
    }

    @Test
    fun `bonded accessories with an unknown class are rejected by name`() {
        // Many earbuds report major class MISC (0) when Android reads the bonded list, so the class
        // test alone let them appear as connectable RESQNET phones.
        listOf(
            "Galaxy Buds2 Pro",
            "WH-1000XM4",
            "Jabra Elite 75t",
            "Bose QuietComfort",
            "JBL Flip 5",
            "AirPods Pro",
            "Mi Smart Band 6"
        ).forEach { name ->
            assertEquals(
                "$name must not be a peer candidate",
                BluetoothPeerFilter.Verdict.NOT_A_PEER_DEVICE,
                BluetoothPeerFilter.verdict(name, 0)
            )
        }
    }

    @Test
    fun `a phone that reports its class is not rejected by its name`() {
        val verdict = BluetoothPeerFilter.verdict("Pixel Speaker", BluetoothPeerFilter.MAJOR_PHONE)
        assertEquals(BluetoothPeerFilter.Verdict.PEER_CANDIDATE, verdict)
    }

    @Test
    fun `only candidates are connectable`() {
        assertTrue(BluetoothPeerFilter.canConnect(BluetoothPeerFilter.Verdict.PEER_CANDIDATE))
        assertFalse(BluetoothPeerFilter.canConnect(BluetoothPeerFilter.Verdict.UNSUPPORTED_PLATFORM))
        assertFalse(BluetoothPeerFilter.canConnect(BluetoothPeerFilter.Verdict.NOT_A_PEER_DEVICE))
    }
}
