package com.resqnet.security

import com.resqnet.core.MeshConstants
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class FrameCodecTest {

    @Test
    fun `frames round trip with their type and payload`() {
        val sink = ByteArrayOutputStream()
        val writer = FrameCodec(ByteArrayInputStream(ByteArray(0)), sink)
        writer.write(FrameType.HELLO, "hello".toByteArray())
        writer.write(FrameType.DATA, ByteArray(0))
        writer.write(FrameType.BYE, ByteArray(300) { 1 })

        val reader = FrameCodec(ByteArrayInputStream(sink.toByteArray()), ByteArrayOutputStream())
        val first = reader.read()
        assertEquals(FrameType.HELLO, first?.type)
        assertArrayEquals("hello".toByteArray(), first?.payload)

        val second = reader.read()
        assertEquals(FrameType.DATA, second?.type)
        assertEquals(0, second?.payload?.size)

        val third = reader.read()
        assertEquals(FrameType.BYE, third?.type)
        assertEquals(300, third?.payload?.size)

        assertNull(reader.read())
    }

    @Test
    fun `bad magic is rejected`() {
        val bytes = ByteArray(4) { 0x00 }
        val reader = FrameCodec(ByteArrayInputStream(bytes), ByteArrayOutputStream())
        val failure = runCatching { reader.read() }.exceptionOrNull()
        assertTrue(failure is FrameCodec.ProtocolException)
    }

    @Test
    fun `unsupported protocol version is rejected`() {
        val stream = ByteArrayOutputStream().apply {
            write(0x52)
            write(0x4E)
            write(99)
            write(FrameType.DATA.code)
            write(byteArrayOf(0, 0, 0, 0))
        }
        val reader = FrameCodec(ByteArrayInputStream(stream.toByteArray()), ByteArrayOutputStream())
        val failure = runCatching { reader.read() }.exceptionOrNull()
        assertTrue(failure is FrameCodec.ProtocolException)
    }

    @Test
    fun `oversized length is rejected before allocation`() {
        val stream = ByteArrayOutputStream().apply {
            write(0x52)
            write(0x4E)
            write(MeshConstants.PROTOCOL_VERSION)
            write(FrameType.DATA.code)
            write(byteArrayOf(0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        }
        val reader = FrameCodec(ByteArrayInputStream(stream.toByteArray()), ByteArrayOutputStream())
        val failure = runCatching { reader.read() }.exceptionOrNull()
        assertTrue(failure is FrameCodec.ProtocolException)
    }

    @Test
    fun `writing more than the frame limit fails`() {
        val writer = FrameCodec(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream())
        val failure = runCatching {
            writer.write(FrameType.DATA, ByteArray(MeshConstants.MAX_FRAME_BYTES + 1))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }
}
