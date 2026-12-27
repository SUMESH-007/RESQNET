package com.resqnet.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.resqnet.voice.VoiceCodec.SAMPLES_PER_FRAME
import java.util.concurrent.atomic.AtomicBoolean

/** Thin wrapper around the platform recorder, so cleanup paths can be unit tested on the JVM. */
internal interface VoiceRecorder {
    val initialized: Boolean
    fun startRecording()
    fun read(buffer: ShortArray, offset: Int, size: Int): Int
    fun stop()
    fun release()
}

private class AndroidVoiceRecorder(private val record: AudioRecord) : VoiceRecorder {
    override val initialized: Boolean
        get() = record.state == AudioRecord.STATE_INITIALIZED

    override fun startRecording() = record.startRecording()
    override fun read(buffer: ShortArray, offset: Int, size: Int): Int =
        record.read(buffer, offset, size)

    override fun stop() = record.stop()
    override fun release() = record.release()
}

/**
 * Microphone capture for push-to-talk.
 *
 * The microphone is open only between a press and a release of the button, and capture runs on its
 * own thread so the UI is never blocked. Nothing is written to disk: each block is passed to the
 * caller, encoded there, and sent over the encrypted peer link.
 */
class VoiceCaptureEngine internal constructor(
    private val minBufferSize: () -> Int,
    private val createRecorder: (Int) -> VoiceRecorder
) {
    @SuppressLint("MissingPermission")
    constructor() : this(
        minBufferSize = {
            AudioRecord.getMinBufferSize(
                VoiceCodec.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        },
        createRecorder = { bufferSize ->
            AndroidVoiceRecorder(
                AudioRecord(
                    // Raw microphone: VOICE_COMMUNICATION applies call processing that can lower
                    // the recorded level. Half-duplex PTT needs no echo canceller.
                    MediaRecorder.AudioSource.MIC,
                    VoiceCodec.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            )
        }
    )

    private class CaptureSession(val recorder: VoiceRecorder) {
        val active = AtomicBoolean(true)
        @Volatile
        var thread: Thread? = null
        private val released = AtomicBoolean(false)

        fun releaseResources() {
            if (!released.compareAndSet(false, true)) return
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    private val lock = Any()
    private var session: CaptureSession? = null

    val isCapturing: Boolean
        get() = synchronized(lock) { session?.active?.get() == true }

    /**
     * @param onFrame one 20 ms block of PCM samples plus its peak level (0..1).
     * @param onError human readable reason when the microphone cannot be opened or fails.
     */
    @SuppressLint("MissingPermission")
    fun start(
        onFrame: (ShortArray, Float) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        synchronized(lock) {
            if (session?.active?.get() == true) return true
        }
        val minBuffer = minBufferSize()
        if (minBuffer <= 0) {
            onError("This device cannot record 16 kHz mono audio.")
            return false
        }
        // Room for several 20 ms blocks, so a short scheduling delay does not overrun the buffer.
        val bufferSize = maxOf(minBuffer, SAMPLES_PER_FRAME * 2 * 8)
        val recorder = runCatching { createRecorder(bufferSize) }.getOrElse {
            onError("The microphone could not be opened.")
            return false
        }
        if (!runCatching { recorder.initialized }.getOrDefault(false)) {
            runCatching { recorder.release() }
            onError("The microphone is busy or unavailable.")
            return false
        }
        val startedRecording = runCatching {
            recorder.startRecording()
            true
        }.getOrDefault(false)
        if (!startedRecording) {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            onError("Microphone capture could not start.")
            return false
        }
        val created = CaptureSession(recorder)
        val worker = Thread({ captureLoop(created, onFrame, onError) }, "resqnet-voice-capture").apply {
            priority = Thread.NORM_PRIORITY + 2
        }
        created.thread = worker
        synchronized(lock) {
            if (session?.active?.get() == true) {
                created.active.set(false)
                created.releaseResources()
                return true
            }
            session = created
        }
        return try {
            worker.start()
            true
        } catch (e: Exception) {
            created.active.set(false)
            synchronized(lock) { if (session === created) session = null }
            created.releaseResources()
            onError("Microphone capture could not start.")
            false
        }
    }

    private fun captureLoop(
        current: CaptureSession,
        onFrame: (ShortArray, Float) -> Unit,
        onError: (String) -> Unit
    ) {
        val frame = ShortArray(SAMPLES_PER_FRAME)
        try {
            while (current.active.get()) {
                var filled = 0
                while (filled < frame.size && current.active.get()) {
                    val read = current.recorder.read(frame, filled, frame.size - filled)
                    if (read <= 0) {
                        if (read < 0) {
                            if (current.active.get()) onError("Microphone read failed.")
                            return
                        }
                        break
                    }
                    filled += read
                }
                if (!current.active.get()) return
                if (filled < frame.size) continue
                val boosted = VoiceGain.apply(frame)
                onFrame(boosted.copyOf(), VoiceCodec.level(boosted))
            }
        } catch (e: Exception) {
            if (current.active.get()) onError("Microphone stopped (${e.javaClass.simpleName}).")
        } finally {
            // The capture thread can end on an error, an explicit stop or a callback that stops
            // itself. In every case the recorder is released here, and only this session's state is
            // cleared, so an old thread can never stop a newer capture session.
            current.active.set(false)
            synchronized(lock) { if (session === current) session = null }
            current.releaseResources()
        }
    }

    fun stop() {
        val current = synchronized(lock) {
            val active = session
            if (active == null || !active.active.compareAndSet(true, false)) return
            session = null
            active
        }
        // Recording stop unblocks AudioRecord.read(). If stop() is called from the capture thread
        // itself (a link failure inside onFrame), do not join or release under that thread; its
        // finally block releases the recorder.
        runCatching { current.recorder.stop() }
        val worker = current.thread
        val callingFromCaptureThread = worker === Thread.currentThread()
        if (worker != null && !callingFromCaptureThread) {
            runCatching { worker.join(500) }
        }
        if (!callingFromCaptureThread) {
            // Idempotent: when the thread ended normally its finally block already released the
            // recorder. If it is still alive after the timeout, release here as a last resort.
            current.releaseResources()
        }
    }
}
