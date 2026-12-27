package com.resqnet.voice

import java.util.ArrayDeque

/**
 * Bounded send buffer for live voice frames.
 *
 * One worker takes frames in order. When the link is slower than the microphone, the oldest
 * unsent frame is dropped so memory stays bounded and the talker stays live. [offer] returns the
 * number of frames it dropped, so the UI can report a real drop count.
 */
class VoiceSendQueue<T>(private val capacity: Int) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val lock = Object()
    private val items = ArrayDeque<T>()

    val size: Int get() = synchronized(lock) { items.size }

    /** Adds one item, dropping the oldest items until there is room. Returns the dropped count. */
    fun offer(item: T): Int = synchronized(lock) {
        var dropped = 0
        while (items.size >= capacity) {
            items.removeFirst()
            dropped++
        }
        items.addLast(item)
        lock.notifyAll()
        dropped
    }

    /** Blocks until one item is available. Returns null only if the waiting thread is interrupted. */
    fun take(): T? {
        synchronized(lock) {
            while (items.isEmpty()) {
                try {
                    lock.wait()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
            return items.removeFirst()
        }
    }

    /** Waits up to [timeoutMs] for one item; used by tests and shutdown paths. */
    fun poll(timeoutMs: Long): T? {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        synchronized(lock) {
            while (items.isEmpty()) {
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0) return null
                try {
                    lock.wait(remainingMs)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
            return items.removeFirst()
        }
    }

    /** Removes every queued item and returns how many were removed. */
    fun clear(): Int = synchronized(lock) {
        val count = items.size
        items.clear()
        count
    }
}
