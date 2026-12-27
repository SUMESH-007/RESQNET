package com.resqnet.location

/**
 * One live position received from another device.
 *
 * [sequence] counts the sender's live updates. [sentAt] is the envelope creation time, so a late
 * message that travelled a longer path is recognised as older even when its GPS fix is newer.
 */
data class LiveFix(
    val deviceId: String,
    val deviceName: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val fixTime: Long,
    val sentAt: Long,
    val sequence: Long
) {
    fun ageMs(now: Long): Long = (now - sentAt).coerceAtLeast(0L)

    fun isStale(now: Long): Boolean = ageMs(now) > LiveLocationRules.STALE_AFTER_MS

    fun isExpired(now: Long): Boolean = ageMs(now) > LiveLocationRules.DROP_AFTER_MS
}

/** Accept, stale and expire rules for live positions. Pure, so it is covered by JVM tests. */
object LiveLocationRules {

    /** No update for this long means the sender stopped sharing or left the mesh. */
    const val STALE_AFTER_MS = 120_000L

    /** Longer than this and the marker is removed from the map completely. */
    const val DROP_AFTER_MS = 600_000L

    /**
     * True when [candidate] may replace [current].
     *
     * Duplicates (same sequence and same send time) and older updates are rejected, so a message
     * that arrives late over a longer path cannot move a marker backwards.
     */
    fun shouldAccept(candidate: LiveFix, current: LiveFix?): Boolean {
        if (current == null) return true
        if (candidate.sequence > current.sequence) return true
        if (candidate.sequence < current.sequence) return false
        return candidate.sentAt > current.sentAt
    }

    /** Marks a fix as stale when it is older than [STALE_AFTER_MS]. */
    fun isStale(fix: LiveFix, now: Long): Boolean = fix.isStale(now)

    /** Removes fixes that have not been refreshed for [DROP_AFTER_MS]. */
    fun prune(fixes: Map<String, LiveFix>, now: Long): Map<String, LiveFix> =
        fixes.filterValues { !it.isExpired(now) }

    /** Short status line for a marker. Never claims more precision than the fix reported. */
    fun describe(fix: LiveFix, now: Long): String = buildString {
        append("Live location · updated ")
        append(com.resqnet.core.TimeUtil.relative(fix.fixTime))
        fix.accuracyMeters?.let { meters ->
            append(" · accuracy ")
            append(String.format(java.util.Locale.US, "%.0f m", meters))
        }
        if (fix.isStale(now)) append(" · no recent update")
    }
}
