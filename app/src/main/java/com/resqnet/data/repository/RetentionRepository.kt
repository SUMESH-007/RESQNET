package com.resqnet.data.repository

import com.resqnet.data.preferences.UserPreferences
import javax.inject.Inject
import javax.inject.Singleton

/** Pure retention arithmetic so the boundary rules can be unit-tested off-device. */
object RetentionPolicy {
    const val FOREVER = 0
    const val DAY_MS = 24L * 60L * 60L * 1000L

    /** Cutoff timestamp; everything created strictly before it is eligible. */
    fun cutoff(days: Int, now: Long = System.currentTimeMillis()): Long =
        if (days <= FOREVER) Long.MIN_VALUE else now - days * DAY_MS

    fun isEligible(createdAt: Long, days: Int, now: Long = System.currentTimeMillis()): Boolean =
        days > FOREVER && createdAt < cutoff(days, now)

    /** Pending records are never eligible, whatever their age. */
    fun isProtectedPending(status: String): Boolean = when (status) {
        "QUEUED", "SENT", "FORWARDED", "NEW", "ACKNOWLEDGED", "RESCUE_ASSIGNED", "RESCUING" -> true
        else -> false
    }
}

data class RetentionPlan(
    val days: Int,
    val cutoff: Long,
    val messages: Int,
    val alerts: Int,
    val cancellations: Int,
    val broadcasts: Int
) {
    val total: Int get() = messages + alerts + cancellations + broadcasts
}

data class RetentionResult(
    val days: Int,
    val messages: Int,
    val alerts: Int,
    val cancellations: Int,
    val broadcasts: Int
) {
    val total: Int get() = messages + alerts + cancellations + broadcasts
}

/**
 * Applies the user's retention setting. Nothing is deleted while [UserPreferences.retentionDays] is
 * 0 (the default), so an upgrade can never remove history the user did not agree to drop; pending SOS
 * alerts, queued messages and archived records are excluded by the DAO queries themselves.
 */
@Singleton
class RetentionRepository @Inject constructor(
    private val prefs: UserPreferences,
    private val messageRepository: MessageRepository,
    private val sosRepository: SosRepository,
    private val broadcastRepository: BroadcastRepository,
    private val cancellationRepository: SosCancellationRepository
) {
    suspend fun plan(): RetentionPlan? {
        val days = prefs.current().retentionDays
        if (days <= RetentionPolicy.FOREVER) return null
        val cutoff = RetentionPolicy.cutoff(days)
        return RetentionPlan(
            days = days,
            cutoff = cutoff,
            messages = messageRepository.retentionCount(cutoff),
            alerts = sosRepository.retentionCount(cutoff),
            cancellations = cancellationRepository.retentionCount(cutoff),
            broadcasts = 0
        )
    }

    suspend fun apply(): RetentionResult? {
        val days = prefs.current().retentionDays
        if (days <= RetentionPolicy.FOREVER) return null
        val cutoff = RetentionPolicy.cutoff(days)
        val messages = messageRepository.applyRetention(cutoff)
        val alerts = sosRepository.applyRetention(cutoff)
        val cancellations = cancellationRepository.applyRetention(cutoff)
        // Broadcasts expire on their own; drop only those that expired before the cutoff.
        broadcastRepository.pruneExpired(cutoff)
        return RetentionResult(
            days = days,
            messages = messages,
            alerts = alerts,
            cancellations = cancellations,
            broadcasts = 0
        )
    }
}
