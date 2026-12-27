package com.resqnet.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class VoicePlaybackEngineTest {

    private class FakeTrack(
        private val initializedFlag: Boolean = true,
        private val failPlay: Boolean = false,
        private val failWrite: Boolean = false,
        private val blockOnWrite: Boolean = false
    ) : VoiceTrack {
        @Volatile
        private var stopRequested = false
        private val signal = Object()
        val writeEntered = CountDownLatch(1)
        val releaseCalls = AtomicInteger(0)
        val released = CountDownLatch(1)
        val stopCalls = AtomicInteger(0)

        override val initialized: Boolean get() = initializedFlag

        override fun play() {
            if (failPlay) throw IllegalStateException("no audio output")
        }

        override fun write(buffer: ShortArray, offset: Int, size: Int): Int {
            writeEntered.countDown()
            if (failWrite) throw IllegalStateException("track failed")
            if (blockOnWrite) {
                synchronized(signal) {
                    while (!stopRequested) {
                        try {
                            signal.wait(2_000L)
                        } catch (e: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw IllegalStateException("interrupted")
                        }
                    }
                }
            }
            return size
        }

        override fun pause() = Unit
        override fun flush() = Unit

        override fun stop() {
            stopCalls.incrementAndGet()
            stopRequested = true
            synchronized(signal) { signal.notifyAll() }
        }

        override fun release() {
            if (releaseCalls.incrementAndGet() == 1) released.countDown()
        }
    }

    @Test
    fun `stop while a write is blocked releases the track exactly once`() {
        val track = FakeTrack(blockOnWrite = true)
        val engine = VoicePlaybackEngine({ 1_024 }, { track })
        assertTrue(engine.start())
        assertTrue(engine.isPlaying)
        engine.write(ShortArray(320))
        assertTrue("the playback thread must enter write", track.writeEntered.await(2, TimeUnit.SECONDS))
        engine.stop()
        assertFalse(engine.isPlaying)
        assertTrue(track.released.await(1, TimeUnit.SECONDS))
        assertEquals(1, track.releaseCalls.get())
        assertTrue(track.stopCalls.get() >= 1)
    }

    @Test
    fun `a write failure releases the track and lets a later session open a new one`() {
        val failing = FakeTrack(failWrite = true)
        val next = FakeTrack()
        val queue = ArrayDeque(listOf(failing, next))
        val engine = VoicePlaybackEngine({ 1_024 }, { queue.removeFirst() })
        assertTrue(engine.start())
        engine.write(ShortArray(320))
        assertTrue(failing.released.await(2, TimeUnit.SECONDS))
        assertFalse("a dead track must not still count as playing", engine.isPlaying)
        assertEquals(1, failing.releaseCalls.get())

        assertTrue("a new frame must be able to reopen playback", engine.start())
        assertTrue(engine.isPlaying)
        engine.write(ShortArray(320))
        assertTrue(next.writeEntered.await(2, TimeUnit.SECONDS))
        engine.stop()
        assertTrue(next.released.await(1, TimeUnit.SECONDS))
        assertEquals(1, next.releaseCalls.get())
    }

    @Test
    fun `a track that fails to play is released`() {
        val track = FakeTrack(failPlay = true)
        val engine = VoicePlaybackEngine({ 1_024 }, { track })
        assertFalse(engine.start())
        assertFalse(engine.isPlaying)
        assertEquals(1, track.releaseCalls.get())
    }

    @Test
    fun `an uninitialised track is released`() {
        val track = FakeTrack(initializedFlag = false)
        val engine = VoicePlaybackEngine({ 1_024 }, { track })
        assertFalse(engine.start())
        assertFalse(engine.isPlaying)
        assertEquals(1, track.releaseCalls.get())
    }

    @Test
    fun `speaker setting selects loudspeaker or earpiece route on the next session`() {
        val routes = mutableListOf<Boolean>()
        val queue = ArrayDeque(listOf(FakeTrack(), FakeTrack()))
        val engine = VoicePlaybackEngine({ 1_024 }, { _, speaker ->
            routes.add(speaker)
            queue.removeFirst()
        })
        engine.setSpeakerEnabled(false)
        assertTrue(engine.start())
        engine.stop()
        engine.setSpeakerEnabled(true)
        assertTrue(engine.start())
        engine.stop()
        assertEquals(listOf(false, true), routes)
    }

    @Test
    fun `stopping an idle playback engine releases the track once`() {
        val track = FakeTrack()
        val engine = VoicePlaybackEngine({ 1_024 }, { track })
        assertTrue(engine.start())
        engine.write(ShortArray(320))
        assertTrue(track.writeEntered.await(2, TimeUnit.SECONDS))
        engine.stop()
        engine.stop()
        assertFalse(engine.isPlaying)
        assertTrue(track.released.await(1, TimeUnit.SECONDS))
        assertEquals(1, track.releaseCalls.get())
    }
}
