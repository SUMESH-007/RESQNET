package com.resqnet.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceStreamReceiverTest {

    @Test
    fun `a new session starts on its first block`() {
        val receiver = VoiceStreamReceiver()
        val receipt = receiver.onPacket(sessionId = 7, sequence = 0, first = true)
        assertTrue(receipt.play)
        assertTrue(receipt.startsSession)
        assertEquals(0, receipt.droppedFrames)
    }

    @Test
    fun `repeated and older frames are dropped`() {
        val receiver = VoiceStreamReceiver()
        receiver.onPacket(7, 0, true)
        assertTrue(receiver.onPacket(7, 1, false).play)
        val repeated = receiver.onPacket(7, 1, false)
        assertFalse(repeated.play)
        assertEquals(1, repeated.droppedFrames)
        val older = receiver.onPacket(7, 0, false)
        assertFalse(older.play)
        assertEquals(1, older.droppedFrames)
    }

    @Test
    fun `a gap is reported but playback continues`() {
        val receiver = VoiceStreamReceiver()
        receiver.onPacket(7, 0, true)
        receiver.onPacket(7, 1, false)
        val receipt = receiver.onPacket(7, 5, false)
        assertTrue(receipt.play)
        assertEquals(3, receipt.droppedFrames)
    }

    @Test
    fun `a second push to talk gets a new session and starts at sequence zero`() {
        val receiver = VoiceStreamReceiver()
        assertTrue(receiver.onPacket(7, 0, true).startsSession)
        assertTrue(receiver.onPacket(7, 1, false).play)
        val second = receiver.onPacket(8, 0, true)
        assertTrue(second.play)
        assertTrue(second.startsSession)
        assertEquals(0, second.droppedFrames)
    }

    @Test
    fun `a frame from another session without its first block is dropped`() {
        val receiver = VoiceStreamReceiver()
        receiver.onPacket(7, 0, true)
        val foreign = receiver.onPacket(8, 3, false)
        assertFalse(foreign.play)
        assertEquals(1, foreign.droppedFrames)
        assertTrue("the old session must keep working", receiver.onPacket(7, 1, false).play)
    }

    @Test
    fun `a restarted session id is accepted when it starts again at zero`() {
        val receiver = VoiceStreamReceiver()
        receiver.onPacket(7, 0, true)
        receiver.onPacket(7, 4, false)
        val restart = receiver.onPacket(7, 0, true)
        assertTrue(restart.play)
        assertTrue(restart.startsSession)
    }

    @Test
    fun `reset clears the previous session`() {
        val receiver = VoiceStreamReceiver()
        receiver.onPacket(7, 0, true)
        receiver.reset()
        assertTrue(receiver.onPacket(8, 0, true).startsSession)
    }
}
