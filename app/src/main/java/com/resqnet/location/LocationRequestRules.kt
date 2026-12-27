package com.resqnet.location

/**
 * Pure rules for one location request, so the dangerous parts can be tested without Android.
 *
 * Two real-device defects are prevented here:
 *  - the GPS provider may be asked for a fix when only the approximate (coarse) permission was
 *    granted. Android answers that with a SecurityException, and an exception in a coroutine kills
 *    the app. GPS is therefore only used when the precise permission exists.
 *  - the request had no upper bound, so a phone indoors never answered and the caller stayed in
 *    "Locating…" forever. Every request now has a clamped timeout.
 */
object LocationRequestRules {

    /** Upper bound for one fix request. A live request waits at most this long. */
    const val MAX_TIMEOUT_MS = 15_000L

    /** Lower bound, so a caller cannot ask for an impossibly short window. */
    const val MIN_TIMEOUT_MS = 1_000L

    /** Default window used when the caller has no preference. */
    const val DEFAULT_TIMEOUT_MS = 12_000L

    /**
     * Chooses the provider to ask for one fix.
     *
     * The precise (fine) permission is required for the GPS provider. With only the approximate
     * permission the network provider is the only legal choice. Null means no provider can be used,
     * and the caller must fall back to the last known fix instead of asking.
     */
    fun providerFor(
        gpsEnabled: Boolean,
        networkEnabled: Boolean,
        fineGranted: Boolean,
        fusedAvailable: Boolean = false
    ): LocationProviderKind? =
        providerSequence(gpsEnabled, networkEnabled, fineGranted, fusedAvailable).firstOrNull()

    /**
     * Providers to try for one fix, in order. GPS is first only when the precise permission exists;
     * the network provider is the fallback when GPS is off or does not answer. With approximate
     * permission only, GPS is never included because Android would throw a SecurityException.
     */
    fun providerSequence(
        gpsEnabled: Boolean,
        networkEnabled: Boolean,
        fineGranted: Boolean,
        fusedAvailable: Boolean = false
    ): List<LocationProviderKind> = buildList {
        // The platform fused provider gives the best available fix (GPS plus network) when the
        // device has one and the precise permission exists. GPS and network stay as fallbacks.
        if (fusedAvailable && fineGranted) add(LocationProviderKind.FUSED)
        if (gpsEnabled && fineGranted) add(LocationProviderKind.GPS)
        if (networkEnabled) add(LocationProviderKind.NETWORK)
    }

    /**
     * Providers whose cached fix may be read. The GPS cache needs the precise permission; asking
     * for it with the approximate permission only throws.
     */
    fun providerCandidates(fineGranted: Boolean): List<String> =
        if (fineGranted) listOf("gps", "network") else listOf("network")

    /** Keeps a requested timeout inside the supported range. */
    fun clampTimeout(requestedMs: Long): Long = requestedMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)

    /**
     * Time given to one provider inside the shared request budget. When more providers follow,
     * the platform fused provider gets at most half of the remaining time, so a fused provider
     * that never answers cannot consume the whole window and leave GPS with no chance to run.
     * The last provider in the list gets all the time that is left.
     */
    fun providerBudgetMs(remainingMs: Long, providersLeft: Int, isFused: Boolean): Long {
        if (remainingMs <= 0L) return 0L
        if (providersLeft > 1 && isFused) {
            return (remainingMs / 2).coerceAtLeast(MIN_TIMEOUT_MS).coerceAtMost(remainingMs)
        }
        return remainingMs
    }

    /** Short reason shown to the user when no fix could be read. */
    fun unavailableReason(
        permissionGranted: Boolean,
        fineGranted: Boolean,
        locationServiceEnabled: Boolean
    ): String = when {
        !permissionGranted ->
            "Location permission is not granted on this phone."
        !locationServiceEnabled ->
            "Location services are off. Enable GPS, then try again."
        !fineGranted ->
            "This phone allows approximate location only, so no precise GPS fix is available."
        else ->
            "No GPS fix is available yet. Move to open sky and try again."
    }
}

/** The two Android providers this app uses, named without the framework class. */
enum class LocationProviderKind(val androidName: String) {
    /** Android's platform fused provider (API 31+), used when the device exposes it. */
    FUSED("fused"),
    GPS("gps"),
    NETWORK("network")
}
