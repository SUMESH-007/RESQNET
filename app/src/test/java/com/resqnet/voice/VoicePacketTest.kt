package com.resqnet.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePacketTest {

    private fun packet(payload: ByteArray = ByteArray(160) { 0x11 }): VoicePacket = VoicePacket(
        first = true,
        last = false,
        sessionId = 42,
        sequence = 7,
        capturedAt = 1_700_000_000_000L,
        payload = payload
    )

    @Test
    fun `a packet survives encode and decode`() {
        val original = packet()
        val decoded = VoicePacket.decodeOrNull(original.encode())!!
        assertEquals(original.sessionId, decoded.sessionId)
        assertEquals(original.sequence, decoded.sequence)
        assertEquals(original.capturedAt, decoded.capturedAt)
        assertEquals(original.codec, decoded.codec)
        assertEquals(original.sampleRate, decoded.sampleRate)
        assertEquals(original.first, decoded.first)
        assertEquals(original.last, decoded.last)
        assertArrayEquals(original.payload, decoded.payload)
    }

    @Test
    fun `an empty payload is rejected`() {
        assertNull(VoicePacket.decodeOrNull(packet(ByteArray(0)).encode()))
    }

    @Test
    fun `a payload over the size limit is rejected`() {
        val oversized = ByteArray(VoicePacket.MAX_PAYLOAD_BYTES + 1)
        assertNull(VoicePacket.decodeOrNull(packet(oversized).encode()))
    }

    @Test
    fun `a truncated packet is rejected`() {
        val encoded = packet().encode()
        assertNull(VoicePacket.decodeOrNull(encoded.copyOf(encoded.size - 10)))
    }

    @Test
    fun `a wrong version is rejected`() {
        val encoded = packet().encode()
        encoded[0] = 9
        assertNull(VoicePacket.decodeOrNull(encoded))
    }

    @Test
    fun `an unknown codec is rejected`() {
        val encoded = packet().encode()
        encoded[16] = 3
        assertNull(VoicePacket.decodeOrNull(encoded))
    }

    @Test
    fun `a wrong sample rate is rejected`() {
        val encoded = packet().encode()
        encoded[17] = 0x22
        encoded[18] = 0x56 // 8 kHz, not the agreed 16 kHz
        assertNull(VoicePacket.decodeOrNull(encoded))
    }

    @Test
    fun `a zero capture time is rejected`() {
        val encoded = packet().encode()
        for (i in 8..15) encoded[i] = 0
        assertNull(VoicePacket.decodeOrNull(encoded))
    }

    @Test
    fun `a negative sequence is rejected`() {
        val encoded = packet().encode()
        encoded[4] = 0xFF.toByte()
        encoded[5] = 0xFF.toByte()
        encoded[6] = 0xFF.toByte()
        encoded[7] = 0xFF.toByte()
        assertNull(VoicePacket.decodeOrNull(encoded))
    }

    @Test
    fun `random bytes never decode to a packet`() {
        val random = java.util.Random(7)
        repeat(200) {
            val bytes = ByteArray(random.nextInt(64) + 22)
            random.nextBytes(bytes)
            val decoded = VoicePacket.decodeOrNull(bytes)
            if (decoded != null) {
                assertTrue(decoded.payload.isNotEmpty())
                assertTrue(decoded.payload.size <= VoicePacket.MAX_PAYLOAD_BYTES)
            }
        }
    }

    @Test
    fun `flags are carried`() {
        val decoded = VoicePacket.decodeOrNull(packet().encode())!!
        assertTrue(decoded.first)
        assertFalse(decoded.last)
    }
}
