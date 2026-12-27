package com.resqnet.voice

import java.nio.ByteBuffer

/**
 * One live push-to-talk voice frame.
 *
 * Voice is real-time data: it is sent directly over an established, already encrypted peer link and
 * it is never written to the outbox, the database or a file. A frame that arrives late is useless,
 * so a lost frame is dropped instead of being retried.
 *
 * Binary layout (big endian), 20-byte header + payload:
 * ```
 *  0      version (1)
 *  1      flags   (bit 0 = first frame, bit 1 = last frame)
 *  2..3   session id
 *  4..7   sequence number (starts at 0, +1 per frame)
 *  8..15  capture time in milliseconds
 *  16     codec id
 *  17..18 sample rate in Hz
 *  19..20 payload length
 *  21..   encoded audio
 * ```
 */
data class VoicePacket(
    val version: Int = VERSION,
    val first: Boolean = false,
    val last: Boolean = false,
    val sessionId: Int = 0,
    val sequence: Int = 0,
    val capturedAt: Long = 0L,
    val codec: Int = CODEC_ADPCM,
    val sampleRate: Int = VoiceCodec.SAMPLE_RATE,
    val payload: ByteArray = ByteArray(0)
) {
    fun encode(): ByteArray {
        val body = ByteArray(HEADER_SIZE + payload.size)
        val buffer = ByteBuffer.wrap(body)
        buffer.put(version.toByte())
        buffer.put(flags())
        buffer.putShort(sessionId.toShort())
        buffer.putInt(sequence)
        buffer.putLong(capturedAt)
        buffer.put(codec.toByte())
        buffer.putShort(sampleRate.toShort())
        buffer.putShort(payload.size.toShort())
        buffer.put(payload)
        return body
    }

    fun flags(): Byte = ((if (first) FLAG_FIRST else 0) or (if (last) FLAG_LAST else 0)).toByte()

    companion object {
        const val VERSION = 1
        const val CODEC_ADPCM = 1

        const val FLAG_FIRST = 0x01
        const val FLAG_LAST = 0x02

        const val HEADER_SIZE = 21

        /** A frame carries at most one 20 ms block plus slack, so a peer can never flood memory. */
        const val MAX_PAYLOAD_BYTES = 1_024
        const val MAX_PACKET_BYTES = HEADER_SIZE + MAX_PAYLOAD_BYTES

        /** A sequence number that jumps backwards by more than this means the stream restarted. */
        const val MAX_SEQUENCE_REWIND = 32

        fun decodeOrNull(bytes: ByteArray): VoicePacket? {
            if (bytes.size <= HEADER_SIZE || bytes.size > MAX_PACKET_BYTES) return null
            val buffer = ByteBuffer.wrap(bytes)
            val version = buffer.get().toInt() and 0xFF
            if (version != VERSION) return null
            val flags = buffer.get().toInt()
            if (flags and 0xFF.inv() and (FLAG_FIRST or FLAG_LAST).inv() != 0) return null
            val sessionId = buffer.getShort().toInt()
            val sequence = buffer.getInt()
            val capturedAt = buffer.getLong()
            val codec = buffer.get().toInt() and 0xFF
            val sampleRate = buffer.getShort().toInt() and 0xFFFF
            val length = buffer.getShort().toInt() and 0xFFFF
            if (codec != CODEC_ADPCM) return null
            if (sampleRate != VoiceCodec.SAMPLE_RATE) return null
            if (length <= 0 || length > MAX_PAYLOAD_BYTES) return null
            if (bytes.size != HEADER_SIZE + length) return null
            if (sequence < 0 || capturedAt <= 0L) return null
            val payload = ByteArray(length)
            buffer.get(payload)
            return VoicePacket(
                version = version,
                first = flags and FLAG_FIRST != 0,
                last = flags and FLAG_LAST != 0,
                sessionId = sessionId,
                sequence = sequence,
                capturedAt = capturedAt,
                codec = codec,
                sampleRate = sampleRate,
                payload = payload
            )
        }
    }
}
