package com.resqnet.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules that prevent the two physical-phone defects: a GPS request without the precise permission
 * (SecurityException, app crash) and a fix request that never ends.
 */
class LocationRequestRulesTest {

    @Test
    fun `gps is used when both providers are on and the precise permission exists`() {
        assertEquals(
            LocationProviderKind.GPS,
            LocationRequestRules.providerFor(gpsEnabled = true, networkEnabled = true, fineGranted = true)
        )
    }

    @Test
    fun `approximate permission never asks the gps provider`() {
        // The exact case that used to crash: GPS enabled, only approximate location allowed.
        assertEquals(
            LocationProviderKind.NETWORK,
            LocationRequestRules.providerFor(gpsEnabled = true, networkEnabled = true, fineGranted = false)
        )
    }

    @Test
    fun `approximate permission with network off asks nobody`() {
        assertNull(
            LocationRequestRules.providerFor(gpsEnabled = true, networkEnabled = false, fineGranted = false)
        )
    }

    @Test
    fun `precise permission with gps off falls back to the network provider`() {
        assertEquals(
            LocationProviderKind.NETWORK,
            LocationRequestRules.providerFor(gpsEnabled = false, networkEnabled = true, fineGranted = true)
        )
    }

    @Test
    fun `no provider enabled asks nobody`() {
        assertNull(
            LocationRequestRules.providerFor(gpsEnabled = false, networkEnabled = false, fineGranted = true)
        )
    }

    @Test
    fun `timeouts are clamped into a usable range`() {
        assertEquals(LocationRequestRules.MIN_TIMEOUT_MS, LocationRequestRules.clampTimeout(0))
        assertEquals(LocationRequestRules.MIN_TIMEOUT_MS, LocationRequestRules.clampTimeout(-500))
        assertEquals(8_000L, LocationRequestRules.clampTimeout(8_000))
        assertEquals(LocationRequestRules.MAX_TIMEOUT_MS, LocationRequestRules.clampTimeout(600_000))
    }

    @Test
    fun `a fix request tries gps and then falls back to network`() {
        assertEquals(
            listOf(LocationProviderKind.GPS, LocationProviderKind.NETWORK),
            LocationRequestRules.providerSequence(
                gpsEnabled = true,
                networkEnabled = true,
                fineGranted = true
            )
        )
        assertEquals(
            listOf(LocationProviderKind.GPS),
            LocationRequestRules.providerSequence(
                gpsEnabled = true,
                networkEnabled = false,
                fineGranted = true
            )
        )
    }

    @Test
    fun `approximate permission never includes gps in the fallback list`() {
        assertEquals(
            listOf(LocationProviderKind.NETWORK),
            LocationRequestRules.providerSequence(
                gpsEnabled = true,
                networkEnabled = true,
                fineGranted = false
            )
        )
        assertTrue(
            LocationRequestRules.providerSequence(
                gpsEnabled = true,
                networkEnabled = false,
                fineGranted = false
            ).isEmpty()
        )
    }

    @Test
    fun `fused is tried first and gps stays as the fallback`() {
        assertEquals(
            listOf(LocationProviderKind.FUSED, LocationProviderKind.GPS, LocationProviderKind.NETWORK),
            LocationRequestRules.providerSequence(
                gpsEnabled = true,
                networkEnabled = true,
                fineGranted = true,
                fusedAvailable = true
            )
        )
    }

    @Test
    fun `fused is never used with approximate permission only`() {
        assertEquals(
            listOf(LocationProviderKind.NETWORK),
            LocationRequestRules.providerSequence(
                gpsEnabled = true,
                networkEnabled = true,
                fineGranted = false,
                fusedAvailable = true
            )
        )
    }

    @Test
    fun `the fused provider uses at most half the budget when a fallback follows`() {
        assertEquals(6_000L, LocationRequestRules.providerBudgetMs(12_000L, providersLeft = 2, isFused = true))
        assertEquals(12_000L, LocationRequestRules.providerBudgetMs(12_000L, providersLeft = 1, isFused = true))
        assertEquals(12_000L, LocationRequestRules.providerBudgetMs(12_000L, providersLeft = 3, isFused = false))
        assertEquals(0L, LocationRequestRules.providerBudgetMs(0L, providersLeft = 2, isFused = true))
    }

    @Test
    fun `cached fix providers follow the permission`() {
        assertEquals(listOf("gps", "network"), LocationRequestRules.providerCandidates(fineGranted = true))
        assertEquals(listOf("network"), LocationRequestRules.providerCandidates(fineGranted = false))
    }

    @Test
    fun `the reason matches the actual cause`() {
        assertTrue(
            LocationRequestRules.unavailableReason(
                permissionGranted = false,
                fineGranted = false,
                locationServiceEnabled = true
            ).contains("permission")
        )
        assertTrue(
            LocationRequestRules.unavailableReason(
                permissionGranted = true,
                fineGranted = true,
                locationServiceEnabled = false
            ).contains("off")
        )
        assertTrue(
            LocationRequestRules.unavailableReason(
                permissionGranted = true,
                fineGranted = false,
                locationServiceEnabled = true
            ).contains("approximate")
        )
    }
}
