package com.resqnet.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class VoiceSendQueueTest {

    @Test
    fun `a full queue drops the oldest items and keeps capture order`() {
        val queue = VoiceSendQueue<Int>(capacity = 3)
        assertEquals(0, queue.offer(1))
        assertEquals(0, queue.offer(2))
        assertEquals(0, queue.offer(3))
        assertEquals(1, queue.offer(4))
        assertEquals(1, queue.offer(5))
        assertEquals(3, queue.size)
        assertEquals(3, queue.poll(10))
        assertEquals(4, queue.poll(10))
        assertEquals(5, queue.poll(10))
        assertNull(queue.poll(10))
    }

    @Test
    fun `clear returns the removed count and empties the queue`() {
        val queue = VoiceSendQueue<Int>(4)
        queue.offer(1)
        queue.offer(2)
        queue.offer(3)
        assertEquals(3, queue.clear())
        assertEquals(0, queue.size)
        assertNull(queue.poll(10))
    }

    @Test
    fun `concurrent producer and consumer preserve strict order with bounded drops`() {
        val queue = VoiceSendQueue<Int>(capacity = 16)
        val dropped = AtomicInteger(0)
        val received = mutableListOf<Int>()
        val done = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val consumer = Thread {
            try {
                var last = -1
                while (true) {
                    val item = queue.take() ?: continue
                    assertTrue("frames must be consumed in capture order", item > last)
                    last = item
                    received.add(item)
                    if (item == 999) break
                }
            } catch (t: Throwable) {
                failure.set(t)
            } finally {
                done.countDown()
            }
        }
        consumer.start()
        for (value in 0 until 1000) {
            dropped.addAndGet(queue.offer(value))
        }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        failure.get()?.let { throw it }
        assertEquals(999, received.last())
        assertEquals(1000, received.size + dropped.get())
        assertTrue("the queue must stay bounded", queue.size <= 16)
    }
}
