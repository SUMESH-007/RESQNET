package com.resqnet.mesh

import com.resqnet.data.model.TransportType
import com.resqnet.security.FrameCodec
import com.resqnet.security.FrameType
import com.resqnet.security.SecureSessionInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class PeerLinkConcurrencyTest {

    private class FakeSession : PeerLinkSession {
        override val info: SecureSessionInfo? = null
        private val next = AtomicLong(0)
        val counters: MutableList<Long> = Collections.synchronizedList(mutableListOf())
        private val activeSeals = AtomicInteger(0)
        val maxConcurrentSeals = AtomicInteger(0)

        override fun handshake(asInitiator: Boolean): SecureSessionInfo? = null

        override fun seal(plaintext: ByteArray): ByteArray {
            val active = activeSeals.incrementAndGet()
            maxConcurrentSeals.updateAndGet { maxOf(it, active) }
            try {
                val counter = next.incrementAndGet()
                counters.add(counter)
                return ByteBuffer.allocate(8).putLong(counter).array() + plaintext
            } finally {
                activeSeals.decrementAndGet()
            }
        }

        override fun open(frame: ByteArray): ByteArray = frame
    }

    private class GatedOutputStream : OutputStream() {
        val writeEntered = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        private val first = AtomicBoolean(true)
        private val closed = AtomicBoolean(false)
        private val sink = ByteArrayOutputStream()

        private fun gate() {
            if (first.compareAndSet(true, false)) {
                writeEntered.countDown()
                releaseWrite.await(5, TimeUnit.SECONDS)
            }
            if (closed.get()) throw IOException("closed")
        }

        override fun write(b: Int) {
            gate()
            sink.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            gate()
            sink.write(b, off, len)
        }

        override fun close() {
            closed.set(true)
            releaseWrite.countDown()
        }

        fun bytes(): ByteArray = sink.toByteArray()
    }

    private class BlockingOutputStream : OutputStream() {
        val entered = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        private val lock = Object()

        override fun write(b: Int) {
            block()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            block()
        }

        private fun block() {
            entered.countDown()
            synchronized(lock) {
                while (!closed.get()) {
                    try {
                        lock.wait()
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("interrupted")
                    }
                }
            }
            throw IOException("closed")
        }

        override fun close() {
            closed.set(true)
            synchronized(lock) { lock.notifyAll() }
        }
    }

    private class BlockingInputStream : InputStream() {
        val entered = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        private val lock = Object()

        override fun read(): Int {
            entered.countDown()
            synchronized(lock) {
                while (!closed.get()) {
                    try {
                        lock.wait()
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("interrupted")
                    }
                }
            }
            throw IOException("closed")
        }

        override fun close() {
            closed.set(true)
            synchronized(lock) { lock.notifyAll() }
        }
    }

    private class CloseCountingInputStream : InputStream() {
        val closes = AtomicInteger(0)
        override fun read(): Int = -1
        override fun close() {
            closes.incrementAndGet()
        }
    }

    private class CloseCountingOutputStream : OutputStream() {
        val closes = AtomicInteger(0)
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
        override fun close() {
            closes.incrementAndGet()
        }
    }

    private fun readFrames(bytes: ByteArray): List<FrameCodec.Frame> {
        val codec = FrameCodec(ByteArrayInputStream(bytes), ByteArrayOutputStream())
        val frames = mutableListOf<FrameCodec.Frame>()
        while (true) {
            val frame = codec.read() ?: break
            frames.add(frame)
        }
        return frames
    }

    private fun counterOf(frame: FrameCodec.Frame): Long =
        ByteBuffer.wrap(frame.payload, 0, 8).long

    @Test
    fun `a blocked write stops the next thread from sealing a higher counter`() {
        val session = FakeSession()
        val output = GatedOutputStream()
        val link = PeerLink(
            transport = TransportType.BLUETOOTH,
            linkLabel = "test",
            inputStream = ByteArrayInputStream(ByteArray(0)),
            outputStream = output,
            session = session,
            writeTimeoutMs = 5_000L
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit<Boolean> { link.send("first".toByteArray()) }
            assertTrue("first write must reach the stream", output.writeEntered.await(2, TimeUnit.SECONDS))
            val second = executor.submit<Boolean> { link.sendVoice("second".toByteArray()) }
            Thread.sleep(150)
            assertEquals(
                "the second sender must not seal while the first frame is still being written",
                1,
                session.counters.size
            )
            output.releaseWrite.countDown()
            assertTrue(first.get(2, TimeUnit.SECONDS))
            assertTrue(second.get(2, TimeUnit.SECONDS))

            assertEquals(listOf(1L, 2L), session.counters.toList())
            val frames = readFrames(output.bytes())
            assertEquals(2, frames.size)
            assertEquals(FrameType.DATA, frames[0].type)
            assertEquals(FrameType.VOICE, frames[1].type)
            assertEquals(1L, counterOf(frames[0]))
            assertEquals(2L, counterOf(frames[1]))
            assertArrayEquals("first".toByteArray(), frames[0].payload.copyOfRange(8, frames[0].payload.size))
            assertArrayEquals("second".toByteArray(), frames[1].payload.copyOfRange(8, frames[1].payload.size))
            assertEquals(1, session.maxConcurrentSeals.get())
        } finally {
            output.releaseWrite.countDown()
            executor.shutdownNow()
            link.close()
        }
    }

    @Test
    fun `many concurrent data and voice sends keep strictly increasing wire counters`() {
        val session = FakeSession()
        val output = ByteArrayOutputStream()
        val link = PeerLink(
            transport = TransportType.WIFI_DIRECT,
            linkLabel = "test",
            inputStream = ByteArrayInputStream(ByteArray(0)),
            outputStream = output,
            session = session,
            writeTimeoutMs = 5_000L
        )
        val executor = Executors.newFixedThreadPool(4)
        try {
            val jobs = (0 until 40).map { index ->
                executor.submit<Boolean> {
                    if (index % 2 == 0) link.send("d$index".toByteArray())
                    else link.sendVoice("v$index".toByteArray())
                }
            }
            assertTrue(jobs.all { it.get(5, TimeUnit.SECONDS) })
            val frames = readFrames(output.toByteArray())
            assertEquals(40, frames.size)
            val wireCounters = frames.map { counterOf(it) }
            assertEquals((1L..40L).toList(), wireCounters)
            assertEquals((1L..40L).toList(), session.counters.toList())
            assertTrue(frames.any { it.type == FrameType.DATA })
            assertTrue(frames.any { it.type == FrameType.VOICE })
            assertEquals(1, session.maxConcurrentSeals.get())
        } finally {
            executor.shutdownNow()
            link.close()
        }
    }

    @Test
    fun `a blocked write times out, aborts the link and returns false`() {
        val output = BlockingOutputStream()
        val aborted = AtomicBoolean(false)
        val input = ByteArrayInputStream(ByteArray(0))
        val link = PeerLink(
            transport = TransportType.BLUETOOTH,
            linkLabel = "test",
            inputStream = input,
            outputStream = output,
            session = FakeSession(),
            writeTimeoutMs = 150L,
            abortTransport = { aborted.set(true) }
        )
        val startedAt = System.nanoTime()
        val sent = link.send("slow".toByteArray())
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        assertFalse(sent)
        assertTrue("the socket-close callback must run on a write timeout", aborted.get())
        assertTrue("closing must abort the blocked stream", output.closed.get())
        assertTrue("send must return near the timeout, took $elapsedMs ms", elapsedMs < 2_000L)
        assertFalse("a closed link rejects later frames", link.send("later".toByteArray()))
    }

    @Test
    fun `close unblocks the read loop and reports closure once`() {
        val input = BlockingInputStream()
        val closedLatch = CountDownLatch(1)
        val closeCount = AtomicInteger(0)
        val reason = AtomicInteger(0)
        val link = PeerLink(
            transport = TransportType.BLUETOOTH,
            linkLabel = "test",
            inputStream = input,
            outputStream = ByteArrayOutputStream(),
            session = FakeSession(),
            writeTimeoutMs = 5_000L,
            onClosed = { _, _ ->
                closeCount.incrementAndGet()
                reason.incrementAndGet()
                closedLatch.countDown()
            }
        )
        val reader = Thread { link.readLoop() }.apply { start() }
        assertTrue(input.entered.await(2, TimeUnit.SECONDS))
        link.close()
        assertTrue("close must unblock the reader", closedLatch.await(2, TimeUnit.SECONDS))
        reader.join(2_000)
        assertFalse(reader.isAlive)
        assertEquals(1, closeCount.get())
    }

    @Test
    fun `concurrent close calls do not throw, hang or double-close the streams`() {
        val input = CloseCountingInputStream()
        val output = CloseCountingOutputStream()
        val link = PeerLink(
            transport = TransportType.WIFI_DIRECT,
            linkLabel = "test",
            inputStream = input,
            outputStream = output,
            session = FakeSession(),
            writeTimeoutMs = 5_000L
        )
        val executor = Executors.newFixedThreadPool(8)
        try {
            val start = CountDownLatch(1)
            val jobs = (0 until 8).map {
                executor.submit {
                    start.await()
                    link.close()
                }
            }
            start.countDown()
            jobs.forEach { it.get(2, TimeUnit.SECONDS) }
            assertEquals(1, input.closes.get())
            assertEquals(1, output.closes.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `a reconnected link uses fresh streams and a fresh counter`() {
        val oldOutput = CloseCountingOutputStream()
        val oldLink = PeerLink(
            transport = TransportType.BLUETOOTH,
            linkLabel = "old",
            inputStream = ByteArrayInputStream(ByteArray(0)),
            outputStream = oldOutput,
            session = FakeSession(),
            writeTimeoutMs = 5_000L
        )
        oldLink.close()

        val newSession = FakeSession()
        val newOutput = ByteArrayOutputStream()
        val newLink = PeerLink(
            transport = TransportType.BLUETOOTH,
            linkLabel = "new",
            inputStream = ByteArrayInputStream(ByteArray(0)),
            outputStream = newOutput,
            session = newSession,
            writeTimeoutMs = 5_000L
        )
        assertTrue(newLink.send("after reconnect".toByteArray()))
        val frames = readFrames(newOutput.toByteArray())
        assertEquals(1, frames.size)
        assertEquals(1L, counterOf(frames[0]))
        assertEquals(listOf(1L), newSession.counters.toList())
        assertFalse(oldLink.send("old link is closed".toByteArray()))
        newLink.close()
    }
}
