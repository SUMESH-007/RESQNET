package com.resqnet.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class VoiceCaptureEngineTest {

    private class FakeRecorder(
        private val initializedFlag: Boolean = true,
        var failStart: Boolean = false,
        var failRead: Boolean = false
    ) : VoiceRecorder {
        @Volatile
        var stopRequested = false
        val startCalls = AtomicInteger(0)
        val stopCalls = AtomicInteger(0)
        val releaseCalls = AtomicInteger(0)
        val released = CountDownLatch(1)

        override val initialized: Boolean get() = initializedFlag

        override fun startRecording() {
            startCalls.incrementAndGet()
            if (failStart) throw IllegalStateException("microphone busy")
        }

        override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
            if (stopRequested || failRead) return -1
            for (i in 0 until size) buffer[offset + i] = 200
            Thread.sleep(1)
            return size
        }

        override fun stop() {
            stopRequested = true
            stopCalls.incrementAndGet()
        }

        override fun release() {
            if (releaseCalls.incrementAndGet() == 1) released.countDown()
        }
    }

    private fun engine(vararg recorders: FakeRecorder): Pair<VoiceCaptureEngine, List<FakeRecorder>> {
        val queue = ArrayDeque<FakeRecorder>(recorders.toList())
        val created = mutableListOf<FakeRecorder>()
        val capture = VoiceCaptureEngine(
            minBufferSize = { 1_024 },
            createRecorder = { created.add(queue.removeFirst()); created.last() }
        )
        return capture to created
    }

    @Test
    fun `normal capture releases the recorder exactly once on stop`() {
        val recorder = FakeRecorder()
        val engine = VoiceCaptureEngine({ 1_024 }, { recorder })
        val frames = CountDownLatch(2)
        val errors = AtomicInteger(0)
        assertTrue(engine.start({ _, _ -> frames.countDown() }, { errors.incrementAndGet() }))
        assertTrue(frames.await(2, TimeUnit.SECONDS))
        assertTrue(engine.isCapturing)
        engine.stop()
        assertFalse(engine.isCapturing)
        assertTrue("recorder must be released after stop", recorder.released.await(1, TimeUnit.SECONDS))
        assertEquals(1, recorder.releaseCalls.get())
        assertTrue(recorder.stopCalls.get() >= 1)
        assertEquals(0, errors.get())
    }

    @Test
    fun `a read failure reports an error, releases the recorder and allows a new capture`() {
        val failing = FakeRecorder(failRead = true)
        val next = FakeRecorder()
        val queue = ArrayDeque(listOf(failing, next))
        val engine = VoiceCaptureEngine({ 1_024 }, { queue.removeFirst() })
        val firstError = AtomicReference<String?>()
        val errorLatch = CountDownLatch(1)
        assertTrue(
            engine.start(
                { _, _ -> },
                { reason ->
                    firstError.set(reason)
                    errorLatch.countDown()
                }
            )
        )
        assertTrue(errorLatch.await(2, TimeUnit.SECONDS))
        assertTrue(failing.released.await(1, TimeUnit.SECONDS))
        assertEquals("Microphone read failed.", firstError.get())
        assertEquals(1, failing.releaseCalls.get())
        assertFalse(engine.isCapturing)

        val frames = CountDownLatch(1)
        assertTrue("a new press must reopen the microphone after an error", engine.start({ _, _ -> frames.countDown() }, { }))
        assertTrue(frames.await(2, TimeUnit.SECONDS))
        engine.stop()
        assertTrue(next.released.await(1, TimeUnit.SECONDS))
        assertEquals(1, next.releaseCalls.get())
    }

    @Test
    fun `a recorder that fails to start is released and the error is reported`() {
        val recorder = FakeRecorder(failStart = true)
        val engine = VoiceCaptureEngine({ 1_024 }, { recorder })
        val errors = mutableListOf<String>()
        assertFalse(engine.start({ _, _ -> }, { errors.add(it) }))
        assertFalse(engine.isCapturing)
        assertTrue(errors.contains("Microphone capture could not start."))
        assertEquals(1, recorder.releaseCalls.get())
        assertEquals(0, recorder.startCalls.get() - 1)
    }

    @Test
    fun `an uninitialised recorder is released and reported`() {
        val recorder = FakeRecorder(initializedFlag = false)
        val engine = VoiceCaptureEngine({ 1_024 }, { recorder })
        val errors = mutableListOf<String>()
        assertFalse(engine.start({ _, _ -> }, { errors.add(it) }))
        assertTrue(errors.contains("The microphone is busy or unavailable."))
        assertEquals(1, recorder.releaseCalls.get())
        assertEquals(0, recorder.startCalls.get())
    }

    @Test
    fun `an unsupported buffer size reports an error without opening the microphone`() {
        val created = AtomicInteger(0)
        val engine = VoiceCaptureEngine({ 0 }, { created.incrementAndGet(); FakeRecorder() })
        val errors = mutableListOf<String>()
        assertFalse(engine.start({ _, _ -> }, { errors.add(it) }))
        assertEquals(0, created.get())
        assertTrue(errors.contains("This device cannot record 16 kHz mono audio."))
    }

    @Test
    fun `quiet microphone input is boosted with a bounded gain`() {
        val recorder = FakeRecorder()
        val engine = VoiceCaptureEngine({ 1_024 }, { recorder })
        val first = AtomicReference<ShortArray?>()
        val latch = CountDownLatch(1)
        assertTrue(
            engine.start(
                { pcm, _ ->
                    if (first.get() == null) {
                        first.set(pcm)
                        latch.countDown()
                    }
                },
                { }
            )
        )
        assertTrue(latch.await(2, TimeUnit.SECONDS))
        engine.stop()
        val peak = first.get()!!.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("quiet input must be boosted", peak > 200)
        assertTrue("boost must stay inside 16-bit range", peak <= Short.MAX_VALUE)
        assertTrue(recorder.released.await(1, TimeUnit.SECONDS))
    }

    @Test
    fun `stopping from the capture callback does not deadlock and still releases once`() {
        val recorder = FakeRecorder()
        val ref = AtomicReference<VoiceCaptureEngine?>()
        val engine = VoiceCaptureEngine({ 1_024 }, { recorder })
        ref.set(engine)
        val called = CountDownLatch(1)
        assertTrue(
            engine.start(
                { _, _ ->
                    ref.get()!!.stop()
                    called.countDown()
                },
                { }
            )
        )
        assertTrue("stop inside onFrame must not deadlock", called.await(2, TimeUnit.SECONDS))
        assertTrue("the capture thread must release the recorder in its finally block",
            recorder.released.await(2, TimeUnit.SECONDS))
        assertEquals(1, recorder.releaseCalls.get())
        assertFalse(engine.isCapturing)
    }
}
