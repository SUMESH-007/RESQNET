package com.resqnet.security

import com.resqnet.core.B64
import com.resqnet.data.model.UserRole
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SecureSessionTest {

    private val executor: ExecutorService = Executors.newFixedThreadPool(2)

    private class TestIdentity(override val deviceId: String) : SessionIdentity {
        private val signer: IdentitySigner = SoftwareSigner()
        override val publicKeyB64: String = B64.encode(signer.publicKeyEncoded())

        override fun sign(data: ByteArray): ByteArray = signer.sign(data)

        override fun signB64(data: ByteArray): String = B64.encode(signer.sign(data))

        override fun verify(publicKeyB64: String, data: ByteArray, signatureB64: String): Boolean {
            val key = B64.decode(publicKeyB64)?.let(CryptoEngine::decodeEcPublicKey) ?: return false
            val signature = B64.decode(signatureB64) ?: return false
            return CryptoEngine.verify(key, data, signature)
        }
    }

    private class Link {
        val aToB = PipedOutputStream()
        val bToA = PipedOutputStream()
        val aIn = PipedInputStream(bToA, BUFFER)
        val bIn = PipedInputStream(aToB, BUFFER)
        val a = FrameCodec(aIn, aToB)
        val b = FrameCodec(bIn, bToA)

        private companion object {
            const val BUFFER = 1 shl 16
        }
    }

    @After
    fun tearDown() {
        executor.shutdownNow()
    }

    @Test
    fun `both sides complete the handshake and agree on the peer identity`() {
        val link = Link()
        val aliceIdentity = TestIdentity("device-alice")
        val bobIdentity = TestIdentity("device-bob")
        val alice = SecureSession(
            codec = link.a,
            identity = aliceIdentity,
            localProfile = { LocalProfile("Alice", UserRole.CITIZEN) }
        )
        val bob = SecureSession(
            codec = link.b,
            identity = bobIdentity,
            localProfile = { LocalProfile("Bob", UserRole.VOLUNTEER) }
        )

        val initiating = executor.submit<SecureSessionInfo?> { alice.handshake(asInitiator = true) }
        val responding = executor.submit<SecureSessionInfo?> { bob.handshake(asInitiator = false) }

        val aliceInfo = initiating.get(15, TimeUnit.SECONDS)
        val bobInfo = responding.get(15, TimeUnit.SECONDS)

        assertTrue(aliceInfo != null)
        assertTrue(bobInfo != null)
        assertEquals("device-bob", aliceInfo!!.peerDeviceId)
        assertEquals("Alice", bobInfo!!.peerDisplayName)
        assertEquals(UserRole.VOLUNTEER, aliceInfo.peerRole)
        assertEquals(UserRole.CITIZEN, bobInfo.peerRole)
        assertEquals(bobIdentity.publicKeyB64, aliceInfo.peerPublicKey)
        assertEquals(aliceIdentity.publicKeyB64, bobInfo.peerPublicKey)
    }

    @Test
    fun `data frames decrypt on the peer and reject replay and tampering`() {
        val link = Link()
        val alice = SecureSession(
            codec = link.a,
            identity = TestIdentity("device-alice"),
            localProfile = { LocalProfile("Alice", UserRole.CITIZEN) }
        )
        val bob = SecureSession(
            codec = link.b,
            identity = TestIdentity("device-bob"),
            localProfile = { LocalProfile("Bob", UserRole.VOLUNTEER) }
        )
        val initiating = executor.submit<SecureSessionInfo?> { alice.handshake(true) }
        val responding = executor.submit<SecureSessionInfo?> { bob.handshake(false) }
        initiating.get(15, TimeUnit.SECONDS)
        responding.get(15, TimeUnit.SECONDS)

        val first = alice.seal("SOS near the bridge".toByteArray())
        val second = alice.seal("Second frame".toByteArray())

        assertArrayEquals("SOS near the bridge".toByteArray(), bob.open(first))
        assertNull("replayed frame must be rejected", bob.open(first))
        assertArrayEquals("Second frame".toByteArray(), bob.open(second))
        assertNull("older counter must be rejected", bob.open(first))

        val tampered = alice.seal("Untouched".toByteArray())
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0x01).toByte()
        assertNull(bob.open(tampered))

        val reverse = bob.seal("Reply".toByteArray())
        assertArrayEquals("Reply".toByteArray(), alice.open(reverse))
    }

    @Test
    fun `a pinned key mismatch aborts the handshake`() {
        val link = Link()
        val alice = SecureSession(
            codec = link.a,
            identity = TestIdentity("device-alice"),
            localProfile = { LocalProfile("Alice", UserRole.CITIZEN) }
        )
        val rejectingBob = SecureSession(
            codec = link.b,
            identity = TestIdentity("device-bob"),
            localProfile = { LocalProfile("Bob", UserRole.VOLUNTEER) },
            pinVerifier = { _, _ -> false }
        )

        val initiating = executor.submit<SecureSessionInfo?> { alice.handshake(true) }
        val responding = executor.submit<SecureSessionInfo?> { rejectingBob.handshake(false) }

        assertNull(responding.get(15, TimeUnit.SECONDS))
        // Close the pipe so the waiting initiator unblocks instead of hanging the test.
        runCatching { link.bToA.close() }
        assertNull(initiating.get(15, TimeUnit.SECONDS))
    }
}
