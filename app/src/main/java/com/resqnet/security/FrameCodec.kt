package com.resqnet.security

import com.resqnet.core.MeshConstants
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Length-prefixed framing shared by the Bluetooth RFCOMM and Wi-Fi Direct transports.
 *
 * Frame layout: `magic(2) version(1) type(1) length(4, big endian) payload(length)`.
 * The length is validated before allocation to prevent memory-exhaustion attacks from a
 * malicious peer.
 */
class FrameCodec(
    input: InputStream,
    output: OutputStream
) {
    private val input = DataInputStream(BufferedInputStream(input))
    private val output = DataOutputStream(BufferedOutputStream(output))
    private val writeLock = Any()

    fun write(type: FrameType, payload: ByteArray) {
        require(payload.size <= MeshConstants.MAX_FRAME_BYTES) { "Frame too large" }
        synchronized(writeLock) {
            output.writeByte(MAGIC_HI)
            output.writeByte(MAGIC_LO)
            output.writeByte(MeshConstants.PROTOCOL_VERSION)
            output.writeByte(type.code)
            output.writeInt(payload.size)
            output.write(payload)
            output.flush()
        }
    }

    /** @return the next frame, or null on a clean end of stream. */
    fun read(): Frame? {
        val hi = input.read()
        if (hi < 0) return null
        val lo = input.read()
        if (lo < 0) return null
        if (hi != MAGIC_HI || lo != MAGIC_LO) {
            throw ProtocolException("Invalid frame magic")
        }
        val version = input.read()
        if (version < 0) return null
        if (version != MeshConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Unsupported protocol version $version")
        }
        val typeCode = input.read()
        if (typeCode < 0) return null
        val length = input.readInt()
        if (length < 0 || length > MeshConstants.MAX_FRAME_BYTES) {
            throw ProtocolException("Invalid frame length $length")
        }
        val payload = ByteArray(length)
        input.readFully(payload)
        return Frame(FrameType.fromCode(typeCode), payload)
    }

    fun close() = runCatching { output.flush() }

    data class Frame(val type: FrameType, val payload: ByteArray) {
        override fun equals(other: Any?): Boolean =
            other is Frame && other.type == type && other.payload.contentEquals(payload)

        override fun hashCode(): Int = 31 * type.hashCode() + payload.contentHashCode()
    }

    class ProtocolException(message: String) : Exception(message)

    private companion object {
        const val MAGIC_HI = 0x52 // 'R'
        const val MAGIC_LO = 0x4E // 'N'
    }
}

enum class FrameType(val code: Int) {
    HELLO(1),
    HELLO_ACK(2),
    DATA(3),
    PING(4),
    BYE(5),

    /**
     * Live push-to-talk audio. It is sealed with the same session keys as DATA but it is never
     * acknowledged, stored or forwarded: voice that arrives late is useless.
     */
    VOICE(6);

    companion object {
        fun fromCode(code: Int): FrameType =
            entries.firstOrNull { it.code == code } ?: throw FrameCodec.ProtocolException("Unknown frame type $code")
    }
}
