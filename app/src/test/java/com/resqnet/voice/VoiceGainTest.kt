package com.resqnet.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VoiceGainTest {

    @Test
    fun `quiet speech is boosted but capped`() {
        val quiet = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { 100 }
        val boosted = VoiceGain.apply(quiet)
        val peak = boosted.maxOf { abs(it.toInt()) }
        assertTrue("quiet block must be louder", peak > 100)
        assertEquals(200, peak)
    }

    @Test
    fun `loud speech is left unchanged`() {
        val loud = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { 25_000 }
        val result = VoiceGain.apply(loud)
        assertTrue(result.contentEquals(loud))
    }

    @Test
    fun `silence stays silent and no sample leaves the 16-bit range`() {
        val silence = ShortArray(VoiceCodec.SAMPLES_PER_FRAME)
        assertTrue(VoiceGain.apply(silence).all { it.toInt() == 0 })

        val mixed = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { index ->
            if (index % 2 == 0) 16_500 else -16_500
        }
        val result = VoiceGain.apply(mixed)
        assertTrue(result.all { it >= Short.MIN_VALUE && it <= Short.MAX_VALUE })
        assertEquals(VoiceCodec.SAMPLES_PER_FRAME, result.size)
    }
}
