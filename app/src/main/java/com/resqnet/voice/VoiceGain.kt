package com.resqnet.voice

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bounded input gain for quiet speech.
 *
 * The microphone is recorded raw. Quiet speech is lifted toward a target peak, but the boost is
 * capped at [MAX_GAIN] and every sample is clamped to the 16-bit range, so loud speech is left
 * alone and no sample can wrap around or clip. This is not an unbounded digital gain.
 */
object VoiceGain {

    /** Maximum boost applied to a quiet block. */
    const val MAX_GAIN = 2.0f

    /** Peak target as a fraction of full scale. Louder blocks are not boosted. */
    const val TARGET_PEAK = 0.55f

    fun apply(pcm: ShortArray): ShortArray {
        if (pcm.isEmpty()) return pcm
        var peak = 0
        for (sample in pcm) {
            val value = abs(sample.toInt())
            if (value > peak) peak = value
        }
        if (peak == 0) return pcm
        val desired = (TARGET_PEAK * Short.MAX_VALUE) / peak
        val gain = desired.coerceIn(1.0f, MAX_GAIN)
        if (gain <= 1.001f) return pcm
        return ShortArray(pcm.size) { index ->
            val scaled = (pcm[index] * gain).roundToInt()
            scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
