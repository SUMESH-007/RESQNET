package com.resqnet.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.resqnet.core.IdFactory
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.mesh.VoiceFrame
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Live state of the walkie-talkie, as the screen must show it.
 *
 * A value is only `true` when the real thing is happening: `transmitting` means the microphone is
 * open and frames are leaving this phone, `receiving` means audio arrived from the peer within the
 * last few hundred milliseconds. No state is optimistic.
 */
data class VoiceUiState(
    val channel: String = "CH 1",
    val selectedPeerId: String? = null,
    val selectedPeerName: String? = null,
    val peerConnected: Boolean = false,
    val transmitting: Boolean = false,
    val receiving: Boolean = false,
    val level: Float = 0f,
    /** Real peak level of the last decoded remote block, not a simulated value. */
    val remoteLevel: Float = 0f,
    /** True = loudspeaker (media stream), false = earpiece (voice-communication stream). */
    val speakerOn: Boolean = true,
    val permissionGranted: Boolean = false,
    val error: String? = null,
    val packetsSent: Int = 0,
    val packetsReceived: Int = 0,
    val droppedFrames: Int = 0,
    val transportName: String? = null
)

/**
 * One-to-one push-to-talk over the existing encrypted peer link.
 *
 * Voice does not go through the mesh router. It is sent on the link that already exists between two
 * trusted, handshaken devices, using the session keys, and it is never stored. That is the honest
 * limit of this implementation: one direct hop, no relay, no store-and-forward.
 */
@Singleton
class VoiceSessionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mesh: MeshNetworkManager,
    private val scope: CoroutineScope
) {
    /** One push-to-talk press. The session id changes per press, so every press starts at 0. */
    private class Transmission(
        val generation: Long,
        val sessionId: Int,
        val peerId: String
    ) {
        val sequence = AtomicInteger(0)
    }

    private data class QueuedVoice(
        val transmission: Transmission,
        val peerId: String,
        val bytes: ByteArray
    )

    private val _state = MutableStateFlow(VoiceUiState(permissionGranted = hasPermission()))
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val capture = VoiceCaptureEngine()
    private val playback = VoicePlaybackEngine()
    @Volatile
    private var focusHeld = false
    // Kept as Any so the class can load on API 24/25 where AudioFocusRequest does not exist.
    private var audioFocusRequest: Any? = null
    private var legacyFocusListener: AudioManager.OnAudioFocusChangeListener? = null
    private val floor = VoiceFloorController()
    private val decoder = VoiceCodec.Decoder()
    private val encoder = VoiceCodec.Encoder()
    private val receiver = VoiceStreamReceiver()

    private val active = AtomicReference<Transmission?>(null)
    private val capturing = AtomicBoolean(false)
    private val generation = AtomicLong(0)
    private val sessionCounter = AtomicInteger((abs(IdFactory.envelope().hashCode()) and 0x7FFE) + 1)

    /**
     * Live frames wait in a small bounded buffer and leave on one worker thread, in capture order.
     * A slow link drops the oldest unsent audio instead of building an unbounded backlog.
     */
    private val sendQueue = VoiceSendQueue<QueuedVoice>(SEND_QUEUE_DEPTH)
    private val sendThread = Thread({ sendLoop() }, "resqnet-voice-send").apply {
        isDaemon = true
        start()
    }

    private var receiveJob: Job? = null
    private var monitorJob: Job? = null
    private var lastRemoteAudioAt = 0L

    init {
        startReceiveLoop()
        startMonitor()
    }

    fun refreshPermission() {
        _state.update { it.copy(permissionGranted = hasPermission()) }
    }

    fun selectChannel(channel: String) {
        _state.update { it.copy(channel = channel) }
    }

    /** Switches received audio between loudspeaker and earpiece. */
    fun setSpeakerEnabled(enabled: Boolean) {
        playback.setSpeakerEnabled(enabled)
        if (playback.isPlaying) playback.stop()
        _state.update { it.copy(speakerOn = enabled) }
    }

    @Suppress("DEPRECATION")
    private fun acquireAudioFocus() {
        if (focusHeld) return
        val manager = audioManager ?: return
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                audioFocusRequest = request
                manager.requestAudioFocus(request)
            } else {
                val listener = AudioManager.OnAudioFocusChangeListener { }
                legacyFocusListener = listener
                manager.requestAudioFocus(
                    listener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    @Suppress("DEPRECATION")
    private fun releaseAudioFocus() {
        if (!focusHeld) return
        val manager = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                (audioFocusRequest as? AudioFocusRequest)?.let { manager.abandonAudioFocusRequest(it) }
            } else {
                legacyFocusListener?.let { manager.abandonAudioFocus(it) }
            }
        }
        focusHeld = false
        audioFocusRequest = null
        legacyFocusListener = null
    }

    /** The peer the operator wants to talk to. It must currently hold a real link. */
    fun selectPeer(peerId: String?, peerName: String?) {
        if (peerId != _state.value.selectedPeerId) {
            if (active.get() != null) stopTransmitting("Peer changed")
            else sendQueue.clear()
            receiver.reset()
        }
        _state.update {
            it.copy(
                selectedPeerId = peerId,
                selectedPeerName = peerName,
                peerConnected = peerId != null && isLinked(peerId)
            )
        }
    }

    private fun nextSessionId(): Int = sessionCounter.getAndUpdate { current ->
        if (current >= MAX_SESSION_ID) 1 else current + 1
    }

    /**
     * Starts one transmission. The microphone opens only when every condition is true: the
     * permission is granted, the peer link exists, this device is not already talking and the peer
     * is not talking.
     */
    fun startTransmitting() {
        if (capturing.get()) return
        val current = _state.value
        if (!hasPermission()) {
            _state.update {
                it.copy(
                    permissionGranted = false,
                    error = "Microphone permission is needed for the walkie-talkie."
                )
            }
            return
        }
        val peerId = current.selectedPeerId
        if (peerId == null) {
            _state.update { it.copy(error = "Select a connected RESQNET device first.") }
            return
        }
        if (!isLinked(peerId)) {
            _state.update {
                it.copy(
                    peerConnected = false,
                    error = "No active link to ${current.selectedPeerName ?: "that device"}. " +
                        "Voice needs a live connection."
                )
            }
            return
        }
        val now = System.currentTimeMillis()
        if (!floor.onPress(now)) {
            _state.update {
                it.copy(error = "${current.selectedPeerName ?: "The peer"} is talking. Wait for the channel.")
            }
            return
        }
        if (!capturing.compareAndSet(false, true)) {
            floor.onRelease()
            return
        }
        val transmission = Transmission(generation.incrementAndGet(), nextSessionId(), peerId)
        encoder.reset()
        active.set(transmission)
        playback.start()
        val started = capture.start(
            onFrame = { pcm, level -> onCaptured(transmission, pcm, level) },
            onError = { reason -> onCaptureError(transmission, reason) }
        )
        if (!started) {
            active.compareAndSet(transmission, null)
            floor.onRelease()
            playback.stop()
            capturing.set(false)
            return
        }
        acquireAudioFocus()
        _state.update { it.copy(transmitting = true, error = null, permissionGranted = true) }
    }

    fun stopTransmitting(reason: String? = null) {
        val transmission = active.get()
        if (transmission == null) {
            if (reason != null) _state.update { it.copy(error = reason) }
            return
        }
        stopTransmission(transmission, reason)
    }

    /**
     * Stops one exact transmission. The compare-and-set makes sure a late capture error or a late
     * send failure from an old press cannot stop a newer press.
     */
    private fun stopTransmission(transmission: Transmission, reason: String?) {
        if (!active.compareAndSet(transmission, null)) return
        floor.onRelease()
        capture.stop()
        playback.stop()
        releaseAudioFocus()
        val discarded = sendQueue.clear()
        capturing.set(false)
        _state.update {
            it.copy(
                transmitting = false,
                level = 0f,
                remoteLevel = 0f,
                error = reason,
                droppedFrames = it.droppedFrames + discarded
            )
        }
    }

    /** Stops everything: leaving the screen, losing the link or closing the app. */
    fun release() {
        stopTransmitting()
        playback.stop()
        releaseAudioFocus()
        _state.update {
            it.copy(transmitting = false, receiving = false, level = 0f, remoteLevel = 0f)
        }
    }

    private fun onCaptured(transmission: Transmission, pcm: ShortArray, level: Float) {
        if (active.get() !== transmission || !capturing.get()) return
        val current = _state.value
        if (current.selectedPeerId != transmission.peerId || !isLinked(transmission.peerId)) {
            stopTransmission(transmission, "Connection lost, transmission stopped.")
            return
        }
        val encoded = encoder.encodeFrame(pcm)
        val sequence = transmission.sequence.getAndIncrement()
        val packet = VoicePacket(
            first = sequence == 0,
            last = false,
            sessionId = transmission.sessionId,
            sequence = sequence,
            capturedAt = System.currentTimeMillis(),
            payload = encoded
        )
        floor.onLocalAudio(System.currentTimeMillis())
        _state.update { it.copy(level = level) }
        val dropped = sendQueue.offer(
            QueuedVoice(transmission, transmission.peerId, packet.encode())
        )
        if (dropped > 0) {
            _state.update { it.copy(droppedFrames = it.droppedFrames + dropped) }
        }
    }

    private fun onCaptureError(transmission: Transmission, reason: String) {
        if (active.get() !== transmission) return
        stopTransmission(transmission, reason)
    }

    /** Single worker: the only caller of the blocking voice send, so frame order is preserved. */
    private fun sendLoop() {
        while (true) {
            val item = sendQueue.take() ?: continue
            if (active.get() !== item.transmission) {
                _state.update { it.copy(droppedFrames = it.droppedFrames + 1) }
                continue
            }
            val sent = runCatching {
                runBlocking { mesh.sendVoice(item.peerId, item.bytes) }
            }.getOrDefault(false)
            if (active.get() !== item.transmission) continue
            if (sent) {
                _state.update { it.copy(packetsSent = it.packetsSent + 1) }
            } else {
                _state.update { it.copy(droppedFrames = it.droppedFrames + 1) }
                stopTransmission(item.transmission, "The link dropped, so the transmission stopped.")
            }
        }
    }

    private fun startReceiveLoop() {
        receiveJob?.cancel()
        receiveJob = scope.launch {
            mesh.voiceFrames.collect { frame -> onVoiceFrame(frame) }
        }
    }

    private fun onVoiceFrame(frame: VoiceFrame) {
        val current = _state.value
        val peerId = current.selectedPeerId ?: return
        if (frame.peerId != peerId) return
        val packet = VoicePacket.decodeOrNull(frame.bytes)
        if (packet == null) {
            _state.update { it.copy(droppedFrames = it.droppedFrames + 1) }
            return
        }
        val receipt = receiver.onPacket(packet.sessionId, packet.sequence, packet.first)
        if (receipt.droppedFrames > 0) {
            _state.update { it.copy(droppedFrames = it.droppedFrames + receipt.droppedFrames) }
        }
        if (!receipt.play) return
        if (receipt.startsSession) decoder.reset()
        // A frame is counted as received only after playback is ready for it. Otherwise a broken
        // earpiece would still make the UI show "receiving".
        if (!playback.isPlaying) {
            acquireAudioFocus()
            if (!playback.start()) {
                releaseAudioFocus()
                _state.update { it.copy(error = "Audio playback is unavailable on this device.") }
                return
            }
        }
        val decoded = decoder.decodeFrame(packet.payload)
        val remoteLevel = VoiceCodec.level(decoded)
        playback.write(decoded)
        val now = System.currentTimeMillis()
        lastRemoteAudioAt = now
        floor.onRemoteAudio(now)
        _state.update {
            it.copy(
                receiving = true,
                remoteLevel = remoteLevel,
                packetsReceived = it.packetsReceived + 1,
                transportName = frame.transport.label
            )
        }
    }

    private fun startMonitor() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            while (isActive) {
                delay(250)
                val now = System.currentTimeMillis()
                floor.tick(now)
                val current = _state.value
                val linked = current.selectedPeerId?.let { isLinked(it) } ?: false
                val receiving = now - lastRemoteAudioAt < RECEIVE_TIMEOUT_MS
                val transmission = active.get()
                if (transmission != null && !isLinked(transmission.peerId)) {
                    stopTransmission(transmission, "Connection lost, transmission stopped.")
                }
                if (current.receiving != receiving || current.peerConnected != linked) {
                    _state.update {
                        it.copy(
                            receiving = receiving,
                            remoteLevel = if (receiving) it.remoteLevel else 0f,
                            peerConnected = linked
                        )
                    }
                }
                if (!receiving && playback.isPlaying && now - lastRemoteAudioAt > PLAYBACK_IDLE_MS) {
                    playback.stop()
                    releaseAudioFocus()
                }
            }
        }
    }

    private fun isLinked(peerId: String): Boolean =
        mesh.state.value.peers.any { it.peerId == peerId }

    private fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val RECEIVE_TIMEOUT_MS = 700L
        const val PLAYBACK_IDLE_MS = 2_000L
        const val SEND_QUEUE_DEPTH = 8
        const val MAX_SESSION_ID = 0x7FFF
    }
}
