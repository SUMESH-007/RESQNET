package com.resqnet.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Thin wrapper around the platform track, so cleanup paths can be unit tested on the JVM. */
internal interface VoiceTrack {
    val initialized: Boolean
    fun play()
    fun write(buffer: ShortArray, offset: Int, size: Int): Int
    fun pause()
    fun flush()
    fun stop()
    fun release()
}

private class AndroidVoiceTrack(private val track: AudioTrack) : VoiceTrack {
    init {
        // App-level track gain only. The user's physical volume buttons still set the stream level.
        runCatching { track.setVolume(1.0f) }
    }

    override val initialized: Boolean
        get() = track.state == AudioTrack.STATE_INITIALIZED

    override fun play() {
        track.play()
    }

    override fun write(buffer: ShortArray, offset: Int, size: Int): Int =
        track.write(buffer, offset, size)

    override fun pause() = track.pause()
    override fun flush() = track.flush()
    override fun stop() = track.stop()
    override fun release() = track.release()
}

/**
 * Voice playback for push-to-talk.
 *
 * Decoded blocks land in a small bounded queue and are played on a dedicated thread. When the queue
 * is full the oldest block is dropped: live voice must follow the talker, not replay a backlog.
 * The audio track is opened only while a session is active and is released on every end path.
 */
class VoicePlaybackEngine internal constructor(
    private val minBufferSize: () -> Int,
    private val createTrack: (Int, Boolean) -> VoiceTrack
) {
    /** Test-friendly constructor: the fake track does not care about the route. */
    internal constructor(
        minBufferSize: () -> Int,
        createTrack: (Int) -> VoiceTrack
    ) : this(minBufferSize, { bufferSize, _ -> createTrack(bufferSize) })

    constructor() : this(
        minBufferSize = {
            AudioTrack.getMinBufferSize(
                VoiceCodec.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        },
        createTrack = { bufferSize, speaker ->
            AndroidVoiceTrack(
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            // Loudspeaker uses the media stream, which is louder than the call
                            // stream. Earpiece uses the voice-communication route.
                            .setUsage(
                                if (speaker) AudioAttributes.USAGE_MEDIA
                                else AudioAttributes.USAGE_VOICE_COMMUNICATION
                            )
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(VoiceCodec.SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            )
        }
    )

    private class PlaybackSession(val track: VoiceTrack) {
        val active = AtomicBoolean(true)
        @Volatile
        var thread: Thread? = null
        private val released = AtomicBoolean(false)

        fun releaseResources() {
            if (!released.compareAndSet(false, true)) return
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private val lock = Any()
    private val queue = ArrayBlockingQueue<ShortArray>(QUEUE_DEPTH)
    private var session: PlaybackSession? = null

    @Volatile
    private var speakerEnabled: Boolean = true

    /** Chooses loudspeaker (media stream) or earpiece (voice-communication stream). */
    fun setSpeakerEnabled(enabled: Boolean) {
        speakerEnabled = enabled
    }

    val isPlaying: Boolean
        get() = synchronized(lock) { session?.active?.get() == true }

    fun start(): Boolean {
        synchronized(lock) {
            if (session?.active?.get() == true) return true
            val minBuffer = minBufferSize()
            if (minBuffer <= 0) return false
            val bufferSize = maxOf(minBuffer, VoiceCodec.SAMPLES_PER_FRAME * 2 * QUEUE_DEPTH)
            val track = runCatching { createTrack(bufferSize, speakerEnabled) }.getOrNull() ?: return false
            if (!runCatching { track.initialized }.getOrDefault(false)) {
                runCatching { track.release() }
                return false
            }
            val created = PlaybackSession(track)
            val playStarted = runCatching {
                track.play()
                true
            }.getOrDefault(false)
            if (!playStarted) {
                created.active.set(false)
                created.releaseResources()
                return false
            }
            val worker = Thread({ playbackLoop(created) }, "resqnet-voice-playback").apply {
                priority = Thread.NORM_PRIORITY + 3
            }
            created.thread = worker
            session = created
            queue.clear()
            return try {
                worker.start()
                true
            } catch (e: Exception) {
                created.active.set(false)
                session = null
                created.releaseResources()
                false
            }
        }
    }

    private fun playbackLoop(current: PlaybackSession) {
        try {
            while (current.active.get()) {
                val block = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (!current.active.get()) break
                current.track.write(block, 0, block.size)
            }
        } catch (_: Exception) {
            // Playback ends with the session; the manager sees isPlaying == false and can reopen it.
        } finally {
            current.active.set(false)
            synchronized(lock) { if (session === current) session = null }
            current.releaseResources()
        }
    }

    /** Queues one decoded block. A full queue drops the oldest block instead of growing. */
    fun write(block: ShortArray) {
        synchronized(lock) {
            val current = session ?: return
            if (!current.active.get()) return
            if (!queue.offer(block)) {
                queue.poll()
                queue.offer(block)
            }
        }
    }

    fun stop() {
        val current = synchronized(lock) {
            val active = session
            if (active == null || !active.active.compareAndSet(true, false)) return
            session = null
            queue.clear()
            active
        }
        val worker = current.thread
        val callingFromPlaybackThread = worker === Thread.currentThread()
        if (worker != null && !callingFromPlaybackThread) {
            // Stopping the track unblocks a blocking write on the playback thread.
            runCatching { current.track.stop() }
            runCatching { worker.join(500) }
        }
        if (!callingFromPlaybackThread) {
            // Idempotent: the playback thread's finally block normally released it already. This
            // covers a thread that did not exit within the join timeout.
            current.releaseResources()
        }
    }

    private companion object {
        /** 20 ms blocks buffered before playback starts dropping audio. */
        const val QUEUE_DEPTH = 8
    }
}
