package com.resqnet.security

import com.resqnet.core.B64
import com.resqnet.data.database.entity.RescueTrustEntity
import com.resqnet.data.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rescue trust model is a local prototype: a role claim alone is never authority. These tests pin
 * the decision table used before any remote rescue instruction is applied.
 */
class RescueTrustTest {

    private fun keyPair(): Pair<String, String> {
        val first = B64.encode(SoftwareSigner().publicKeyEncoded())
        val second = B64.encode(SoftwareSigner().publicKeyEncoded())
        return first to second
    }

    private fun record(
        publicKey: String,
        role: UserRole = UserRole.COORDINATOR,
        revokedAt: Long? = null
    ) = RescueTrustEntity(
        deviceId = "dev-coordinator",
        displayName = "Coordinator Ada",
        publicKey = publicKey,
        role = role,
        issuedByDeviceId = "dev-me",
        issuedByName = "Me",
        issuedAt = 1_000L,
        revokedAt = revokedAt
    )

    @Test
    fun `fingerprint is stable and key specific`() {
        val (keyA, keyB) = keyPair()
        assertEquals(TrustFingerprint.of(keyA), TrustFingerprint.of(keyA))
        assertNotEquals(TrustFingerprint.of(keyA), TrustFingerprint.of(keyB))
        assertEquals("unknown", TrustFingerprint.of(null))
        assertEquals("unknown", TrustFingerprint.of("not base64 !!"))
    }

    @Test
    fun `self declared rescue role without a trust record is not authority`() {
        val (key, _) = keyPair()
        assertFalse(RescueAuthorization.mayChangeRescue(UserRole.COORDINATOR, key, null))
        assertFalse(RescueAuthorization.mayChangeRescue(UserRole.VOLUNTEER, key, null))
    }

    @Test
    fun `citizen role is rejected even with a trust record`() {
        val (key, _) = keyPair()
        assertFalse(
            RescueAuthorization.mayChangeRescue(
                UserRole.CITIZEN,
                key,
                record(key, role = UserRole.CITIZEN)
            )
        )
    }

    @Test
    fun `trusted key with a rescue role is accepted`() {
        val (key, _) = keyPair()
        assertTrue(RescueAuthorization.mayChangeRescue(UserRole.VOLUNTEER, key, record(key)))
        assertTrue(RescueAuthorization.mayChangeRescue(UserRole.COORDINATOR, key, record(key)))
    }

    @Test
    fun `a different key never inherits the record`() {
        val (trusted, impostor) = keyPair()
        assertFalse(
            RescueAuthorization.mayChangeRescue(
                UserRole.COORDINATOR,
                impostor,
                record(trusted)
            )
        )
    }

    @Test
    fun `revoked trust blocks further rescue changes`() {
        val (key, _) = keyPair()
        assertFalse(
            RescueAuthorization.mayChangeRescue(
                UserRole.COORDINATOR,
                key,
                record(key, revokedAt = 2_000L)
            )
        )
    }

    @Test
    fun `local actions are gated by the local role only`() {
        assertTrue(RescueAuthorization.mayChangeRescueLocally(UserRole.VOLUNTEER))
        assertTrue(RescueAuthorization.mayChangeRescueLocally(UserRole.COORDINATOR))
        assertFalse(RescueAuthorization.mayChangeRescueLocally(UserRole.CITIZEN))
    }
}
