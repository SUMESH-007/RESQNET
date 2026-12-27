package com.resqnet.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceFloorControllerTest {

    @Test
    fun `an idle channel can be taken`() {
        val floor = VoiceFloorController()
        assertTrue(floor.onPress(1_000L))
        assertEquals(VoiceFloor.MINE, floor.floor)
    }

    @Test
    fun `release returns the channel`() {
        val floor = VoiceFloorController()
        floor.onPress(1_000L)
        floor.onRelease()
        assertEquals(VoiceFloor.IDLE, floor.floor)
    }

    @Test
    fun `a press is refused while the peer talks`() {
        val floor = VoiceFloorController()
        floor.onRemoteAudio(10_000L)
        assertFalse(floor.canPress(10_100L))
        assertFalse(floor.onPress(10_100L))
        assertEquals(VoiceFloor.THEIRS, floor.floor)
    }

    @Test
    fun `the channel frees up after the tail time`() {
        val floor = VoiceFloorController(tailMs = 1_000L)
        floor.onRemoteAudio(10_000L)
        floor.tick(10_500L)
        assertEquals(VoiceFloor.THEIRS, floor.floor)
        floor.tick(11_500L)
        assertEquals(VoiceFloor.IDLE, floor.floor)
        assertTrue(floor.onPress(11_500L))
    }

    @Test
    fun `remote audio stops a local transmission`() {
        val floor = VoiceFloorController()
        floor.onPress(1_000L)
        floor.onRemoteAudio(1_050L)
        assertEquals(VoiceFloor.THEIRS, floor.floor)
        assertFalse(floor.canPress(1_100L))
    }

    @Test
    fun `local audio keeps the channel until release`() {
        val floor = VoiceFloorController()
        floor.onPress(1_000L)
        floor.onLocalAudio(1_020L)
        assertEquals(VoiceFloor.MINE, floor.floor)
        floor.tick(2_000L)
        assertEquals(VoiceFloor.MINE, floor.floor)
    }

    @Test
    fun `reset clears the channel`() {
        val floor = VoiceFloorController()
        floor.onRemoteAudio(5_000L)
        floor.reset()
        assertEquals(VoiceFloor.IDLE, floor.floor)
        assertTrue(floor.canPress(5_000L))
    }
}
