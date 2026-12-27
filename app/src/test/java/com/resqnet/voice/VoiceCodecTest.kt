package com.resqnet.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class VoiceCodecTest {

    @Test
    fun `frame sizes match the transport contract`() {
        assertEquals(320, VoiceCodec.SAMPLES_PER_FRAME)
        assertEquals(160, VoiceCodec.ENCODED_FRAME_BYTES)
        assertEquals(8_000, VoiceCodec.BYTES_PER_SECOND)
    }

    @Test
    fun `silence stays silent`() {
        val encoder = VoiceCodec.Encoder()
        val decoder = VoiceCodec.Decoder()
        val silence = ShortArray(VoiceCodec.SAMPLES_PER_FRAME)
        val encoded = encoder.encodeFrame(silence)
        assertEquals(VoiceCodec.ENCODED_FRAME_BYTES, encoded.size)
        val decoded = decoder.decodeFrame(encoded)
        assertEquals(VoiceCodec.SAMPLES_PER_FRAME, decoded.size)
        assertTrue("silence must decode to (near) zero", decoded.all { abs(it.toInt()) <= 8 })
    }

    @Test
    fun `a speech-like tone survives the round trip`() {
        val encoder = VoiceCodec.Encoder()
        val decoder = VoiceCodec.Decoder()
        val samples = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { index ->
            (8_000 * sin(2 * PI * 440.0 * index / VoiceCodec.SAMPLE_RATE)).toInt().toShort()
        }
        val decoded = decoder.decodeFrame(encoder.encodeFrame(samples))
        var energyIn = 0.0
        var energyOut = 0.0
        var error = 0.0
        for (i in samples.indices) {
            energyIn += samples[i].toDouble() * samples[i]
            energyOut += decoded[i].toDouble() * decoded[i]
            error += abs(samples[i] - decoded[i]).toDouble()
        }
        val meanError = error / samples.size
        // ADPCM is lossy, but the signal must be recognisable: energy kept and a bounded error.
        val ratio = energyOut / energyIn
        assertTrue("energy must be preserved, was $ratio", ratio > 0.5 && ratio < 2.0)
        assertTrue("mean sample error too high: $meanError", meanError < 1_500)
    }

    @Test
    fun `negative and positive extremes keep their sign`() {
        val encoder = VoiceCodec.Encoder()
        val decoder = VoiceCodec.Decoder()
        val samples = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { index ->
            if (index < VoiceCodec.SAMPLES_PER_FRAME / 2) 20_000 else -20_000
        }
        val decoded = decoder.decodeFrame(encoder.encodeFrame(samples))
        // ADPCM has a limited slew rate, so only the direction is asserted, not every sample.
        assertTrue("first sample of a positive block must be positive", decoded.first() > 0)
        assertTrue("the codec must follow a large negative step", decoded.last() < 0)
    }

    @Test
    fun `level reports the peak of a block`() {
        val silence = ShortArray(VoiceCodec.SAMPLES_PER_FRAME)
        assertEquals(0f, VoiceCodec.level(silence), 0.0001f)
        val loud = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { 16_384 }
        assertEquals(0.5f, VoiceCodec.level(loud), 0.01f)
    }

    @Test
    fun `a lost block does not change the next block`() {
        val firstBlock = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { index -> (4_000 * sin(index / 3.0)).toInt().toShort() }
        val secondBlock = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { index -> (5_000 * sin(index / 5.0)).toInt().toShort() }
        val encoder = VoiceCodec.Encoder()
        encoder.encodeFrame(firstBlock)
        val second = encoder.encodeFrame(secondBlock)

        val solo = VoiceCodec.Encoder().encodeFrame(secondBlock)
        assertTrue("each block must encode independently", second.contentEquals(solo))
        val afterLoss = VoiceCodec.Decoder().decodeFrame(second)
        val withoutLoss = VoiceCodec.Decoder().decodeFrame(solo)
        assertTrue("the block after a lost frame must decode the same", afterLoss.contentEquals(withoutLoss))
    }

    @Test
    fun `a decoder can resume from any block because state is per stream`() {
        val encoder = VoiceCodec.Encoder()
        val decoder = VoiceCodec.Decoder()
        val block = ShortArray(VoiceCodec.SAMPLES_PER_FRAME) { 1_000 }
        val first = encoder.encodeFrame(block)
        val second = encoder.encodeFrame(block)
        // Dropping the first block must not stop the second one from decoding.
        val decoded = decoder.decodeFrame(second)
        assertEquals(VoiceCodec.SAMPLES_PER_FRAME, decoded.size)
        assertTrue(first.isNotEmpty())
    }
}
