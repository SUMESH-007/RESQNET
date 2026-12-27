package com.resqnet.voice

/**
 * Narrow-band speech codec for the walkie-talkie.
 *
 * The project has no native Opus library, and adding one would add a bundled binary that cannot be
 * built or tested in this environment. IMA ADPCM is implemented here in pure Kotlin instead: it
 * needs no extra dependency, compresses 16-bit PCM to 4 bits per sample (4:1), and every 20 ms block
 * starts from a fixed predictor and step index, so one lost frame does not corrupt the next one.
 *
 * Format: 16 kHz mono, 20 ms blocks (320 samples) → 160 encoded bytes per block.
 */
object VoiceCodec {
    const val SAMPLE_RATE = 16_000
    const val CHANNELS = 1
    const val BITS_PER_SAMPLE = 16
    const val FRAME_DURATION_MS = 20
    const val SAMPLES_PER_FRAME = SAMPLE_RATE / 1000 * FRAME_DURATION_MS // 320
    const val ENCODED_FRAME_BYTES = SAMPLES_PER_FRAME / 2 // 160

    /** Bytes per second at 16 kHz mono, used for the UI and for transport checks. */
    const val BYTES_PER_SECOND = ENCODED_FRAME_BYTES * (1000 / FRAME_DURATION_MS)

    private val STEP_TABLE = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
        50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
        337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552,
        1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484,
        7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385,
        24623, 27086, 29794, 32767
    )

    private val INDEX_TABLE = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

    /** Encoder state for one stream. Not thread safe: one instance per capture session. */
    class Encoder {
        private var predictor = 0
        private var index = 0

        fun reset() {
            predictor = 0
            index = 0
        }

        /**
         * @param pcm 16-bit little-endian mono samples, exactly [SAMPLES_PER_FRAME] of them.
         * Each frame is independent: the predictor and step index restart for every block.
         */
        fun encodeFrame(pcm: ShortArray): ByteArray {
            reset()
            return encode(pcm, 0, pcm.size)
        }

        fun encode(pcm: ShortArray, offset: Int, count: Int): ByteArray {
            val out = ByteArray((count + 1) / 2)
            var sampleIndex = 0
            var byteIndex = 0
            while (sampleIndex < count) {
                val high = encodeSample(pcm[offset + sampleIndex].toInt())
                sampleIndex++
                var low = 0
                if (sampleIndex < count) {
                    low = encodeSample(pcm[offset + sampleIndex].toInt())
                    sampleIndex++
                }
                out[byteIndex] = ((high shl 4) or low).toByte()
                byteIndex++
            }
            return out
        }

        private fun encodeSample(sample: Int): Int {
            val step = STEP_TABLE[index]
            var diff = sample - predictor
            val sign = if (diff < 0) 8 else 0
            if (diff < 0) diff = -diff

            var delta = 0
            var vpdiff = step shr 3
            if (diff >= step) {
                delta = 4
                diff -= step
                vpdiff += step
            }
            if (diff >= (step shr 1)) {
                delta = delta or 2
                diff -= step shr 1
                vpdiff += step shr 1
            }
            if (diff >= (step shr 2)) {
                delta = delta or 1
                vpdiff += step shr 2
            }

            predictor += if (sign != 0) -vpdiff else vpdiff
            predictor = predictor.coerceIn(MIN_SAMPLE, MAX_SAMPLE)
            index = (index + INDEX_TABLE[delta]).coerceIn(0, STEP_TABLE.size - 1)
            return sign or delta
        }
    }

    /** Decoder state for one stream. Every block starts from zero, so one lost block does not spread. */
    class Decoder {
        private var predictor = 0
        private var index = 0

        fun reset() {
            predictor = 0
            index = 0
        }

        fun decodeFrame(encoded: ByteArray): ShortArray {
            reset()
            val out = ShortArray(encoded.size * 2)
            var outIndex = 0
            for (byte in encoded) {
                val value = byte.toInt() and 0xFF
                out[outIndex++] = decodeSample(value shr 4).toShort()
                out[outIndex++] = decodeSample(value and 0x0F).toShort()
            }
            return out
        }

        private fun decodeSample(nibble: Int): Int {
            val step = STEP_TABLE[index]
            var vpdiff = step shr 3
            if (nibble and 4 != 0) vpdiff += step
            if (nibble and 2 != 0) vpdiff += step shr 1
            if (nibble and 1 != 0) vpdiff += step shr 2
            predictor += if (nibble and 8 != 0) -vpdiff else vpdiff
            predictor = predictor.coerceIn(MIN_SAMPLE, MAX_SAMPLE)
            index = (index + INDEX_TABLE[nibble and 0x07]).coerceIn(0, STEP_TABLE.size - 1)
            return predictor
        }
    }

    /** Peak amplitude of a PCM block, 0..1, used for the audio activity indicator. */
    fun level(pcm: ShortArray): Float {
        if (pcm.isEmpty()) return 0f
        var peak = 0
        for (sample in pcm) {
            val value = kotlin.math.abs(sample.toInt())
            if (value > peak) peak = value
        }
        return (peak.toFloat() / MAX_SAMPLE).coerceIn(0f, 1f)
    }

    private const val MIN_SAMPLE = -32_768
    private const val MAX_SAMPLE = 32_767
}
