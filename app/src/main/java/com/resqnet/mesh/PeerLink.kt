package com.resqnet.mesh

import com.resqnet.core.MeshConstants
import com.resqnet.data.model.TransportType
import com.resqnet.security.DeviceIdentity
import com.resqnet.security.FrameCodec
import com.resqnet.security.FrameType
import com.resqnet.security.LocalProfile
import com.resqnet.security.SecureSession
import com.resqnet.security.SecureSessionInfo
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** The encrypted session operations [PeerLink] needs; kept small so the link can be unit tested. */
internal interface PeerLinkSession {
    val info: SecureSessionInfo?
    fun handshake(asInitiator: Boolean): SecureSessionInfo?
    fun seal(plaintext: ByteArray): ByteArray
    fun open(frame: ByteArray): ByteArray?
}

private class SecurePeerLinkSession(private val session: SecureSession) : PeerLinkSession {
    override val info: SecureSessionInfo? get() = session.info
    override fun handshake(asInitiator: Boolean): SecureSessionInfo? = session.handshake(asInitiator)
    override fun seal(plaintext: ByteArray): ByteArray = session.seal(plaintext)
    override fun open(frame: ByteArray): ByteArray? = session.open(frame)
}

/**
 * One authenticated peer link. Framing, handshake and per-frame encryption live in
 * [SecureSession]; this class adds lifecycle handling and the blocking read loop.
 */
class PeerLink private constructor(
    val transport: TransportType,
    val linkLabel: String,
    private val inputStream: InputStream,
    private val outputStream: OutputStream,
    private val codec: FrameCodec,
    private val session: PeerLinkSession,
    private val writeTimeoutMs: Long,
    private val abortTransport: (() -> Unit)?,
    private val onPayload: (PeerLink, ByteArray) -> Unit,
    private val onClosed: (PeerLink, String) -> Unit,
    private val onVoice: (PeerLink, ByteArray) -> Unit
) : Closeable {

    private data class Wiring(val codec: FrameCodec, val session: PeerLinkSession)

    private constructor(
        transport: TransportType,
        linkLabel: String,
        inputStream: InputStream,
        outputStream: OutputStream,
        wiring: Wiring,
        writeTimeoutMs: Long,
        abortTransport: (() -> Unit)?,
        onPayload: (PeerLink, ByteArray) -> Unit,
        onClosed: (PeerLink, String) -> Unit,
        onVoice: (PeerLink, ByteArray) -> Unit
    ) : this(
        transport, linkLabel, inputStream, outputStream, wiring.codec, wiring.session,
        writeTimeoutMs, abortTransport, onPayload, onClosed, onVoice
    )

    constructor(
        transport: TransportType,
        linkLabel: String,
        inputStream: InputStream,
        outputStream: OutputStream,
        identity: DeviceIdentity,
        localProfile: () -> LocalProfile,
        pinVerifier: (deviceId: String, publicKeyB64: String) -> Boolean,
        onPayload: (PeerLink, ByteArray) -> Unit,
        onClosed: (PeerLink, String) -> Unit,
        onVoice: (PeerLink, ByteArray) -> Unit = { _, _ -> },
        abortTransport: (() -> Unit)? = null
    ) : this(
        transport,
        linkLabel,
        inputStream,
        outputStream,
        createWiring(inputStream, outputStream, identity, localProfile, pinVerifier),
        MeshConstants.SOCKET_WRITE_TIMEOUT_MS,
        abortTransport,
        onPayload,
        onClosed,
        onVoice
    )

    internal constructor(
        transport: TransportType,
        linkLabel: String,
        inputStream: InputStream,
        outputStream: OutputStream,
        session: PeerLinkSession,
        writeTimeoutMs: Long,
        abortTransport: (() -> Unit)? = null,
        onPayload: (PeerLink, ByteArray) -> Unit = { _, _ -> },
        onClosed: (PeerLink, String) -> Unit = { _, _ -> },
        onVoice: (PeerLink, ByteArray) -> Unit = { _, _ -> }
    ) : this(
        transport,
        linkLabel,
        inputStream,
        outputStream,
        Wiring(FrameCodec(inputStream, outputStream), session),
        writeTimeoutMs,
        abortTransport,
        onPayload,
        onClosed,
        onVoice
    )

    private val closed = AtomicBoolean(false)

    /**
     * One frame at a time: sealing takes the next session counter, so the write must happen in the
     * same order as the seal. Without this lock two threads (for example a voice frame and a data
     * frame) could seal counter n+1 first and write it before counter n; the peer rejects the
     * out-of-order frame and closes the whole link.
     */
    private val sendLock = Any()

    @Volatile
    var lastActivityAt: Long = System.currentTimeMillis()
        private set

    val info: SecureSessionInfo? get() = session.info
    val peerId: String? get() = session.info?.peerDeviceId

    fun handshake(asInitiator: Boolean): SecureSessionInfo? {
        val result = session.handshake(asInitiator)
        if (result != null) lastActivityAt = System.currentTimeMillis()
        return result
    }

    fun send(payload: ByteArray): Boolean = sendEncrypted(FrameType.DATA, payload)

    /**
     * Sends one live voice frame. It is sealed with the session keys but it is not queued, retried
     * or stored, so a lost frame stays lost instead of being replayed later.
     */
    fun sendVoice(payload: ByteArray): Boolean = sendEncrypted(FrameType.VOICE, payload)

    private fun sendEncrypted(type: FrameType, payload: ByteArray): Boolean {
        if (closed.get()) return false
        return try {
            synchronized(sendLock) {
                if (closed.get()) return false
                val sealed = synchronized(session) { session.seal(payload) }
                writeFrame(type, sealed)
            }
        } catch (e: Exception) {
            abortLink()
            false
        }
    }

    fun ping(): Boolean {
        if (closed.get()) return false
        return writeFrame(FrameType.PING, ByteArray(0))
    }

    /**
     * Writes one frame with a hard deadline. A blocked socket write cannot be interrupted by a
     * coroutine cancellation or by closing a stream after waiting, so a watchdog aborts the link
     * when the deadline expires. [abortLink] closes the socket/streams, which unblocks the writer.
     */
    private fun writeFrame(type: FrameType, payload: ByteArray): Boolean {
        val done = AtomicBoolean(false)
        val watchdog = WRITE_WATCHDOG.schedule(
            { if (!done.get()) abortLink() },
            writeTimeoutMs,
            TimeUnit.MILLISECONDS
        )
        return try {
            codec.write(type, payload)
            done.set(true)
            !closed.get()
        } catch (e: Exception) {
            done.set(true)
            abortLink()
            false
        } finally {
            done.set(true)
            watchdog.cancel(false)
        }
    }

    /** Blocking read loop; run on an IO dispatcher. Returns when the link ends. */
    fun readLoop() {
        var reason = "Peer closed the connection"
        try {
            while (!closed.get()) {
                val frame = codec.read() ?: break
                lastActivityAt = System.currentTimeMillis()
                when (frame.type) {
                    FrameType.DATA -> {
                        val plaintext = synchronized(session) { session.open(frame.payload) }
                        if (plaintext == null) {
                            reason = "Rejected replayed or unauthenticated frame"
                            break
                        }
                        onPayload(this, plaintext)
                    }

                    FrameType.VOICE -> {
                        val plaintext = synchronized(session) { session.open(frame.payload) }
                        // A rejected voice frame is dropped: there is nothing to repair or replay.
                        if (plaintext != null) onVoice(this, plaintext)
                    }

                    FrameType.PING -> Unit
                    FrameType.BYE -> break
                    FrameType.HELLO, FrameType.HELLO_ACK -> break
                }
            }
        } catch (e: Exception) {
            reason = "Link dropped (${e.javaClass.simpleName})"
        } finally {
            abortLink()
            onClosed(this, reason)
        }
    }

    /**
     * Closes the link without writing to the socket first. A closing socket can block forever on a
     * full send buffer, so the transport callback closes the socket and the streams are closed to
     * unblock any reader or writer. The peer sees end-of-stream, which ends its read loop too.
     */
    override fun close() {
        abortLink()
    }

    private fun abortLink() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { abortTransport?.invoke() }
        runCatching { inputStream.close() }
        runCatching { outputStream.close() }
    }

    private companion object {
        private val WRITE_WATCHDOG = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "resqnet-link-watchdog").apply { isDaemon = true }
        }

        private fun createWiring(
            inputStream: InputStream,
            outputStream: OutputStream,
            identity: DeviceIdentity,
            localProfile: () -> LocalProfile,
            pinVerifier: (deviceId: String, publicKeyB64: String) -> Boolean
        ): Wiring {
            val codec = FrameCodec(inputStream, outputStream)
            val secure = SecureSession(codec, identity, localProfile, pinVerifier)
            return Wiring(codec, SecurePeerLinkSession(secure))
        }
    }
}
