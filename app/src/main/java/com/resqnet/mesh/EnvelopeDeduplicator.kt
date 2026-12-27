package com.resqnet.mesh

import com.resqnet.core.MeshConstants
import com.resqnet.data.database.dao.SeenEnvelopeDao
import com.resqnet.data.database.entity.SeenEnvelopeEntity
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Two-level duplicate detection: a hot in-memory map for the current session plus a persistent
 * table so duplicates that arrive after a restart are still suppressed.
 */
@Singleton
class EnvelopeDeduplicator @Inject constructor(
    private val seenEnvelopeDao: SeenEnvelopeDao
) {
    private val memory = ConcurrentHashMap<String, Long>()

    suspend fun isDuplicate(envelopeId: String): Boolean {
        if (memory.containsKey(envelopeId)) return true
        return seenEnvelopeDao.exists(envelopeId)
    }

    suspend fun markSeen(envelopeId: String, originId: String, hopCount: Int) {
        memory[envelopeId] = System.currentTimeMillis()
        seenEnvelopeDao.insert(
            SeenEnvelopeEntity(
                envelopeId = envelopeId,
                originId = originId,
                seenAt = System.currentTimeMillis(),
                hopCount = hopCount
            )
        )
        if (memory.size > MeshConstants.SEEN_CACHE_LIMIT) {
            val oldest = memory.entries.sortedBy { it.value }.take(memory.size / 4)
            oldest.forEach { memory.remove(it.key) }
        }
        seenEnvelopeDao.prune(MeshConstants.SEEN_CACHE_LIMIT)
    }

    fun memorySize(): Int = memory.size

    suspend fun persistentSize(): Int = seenEnvelopeDao.count()

    suspend fun clear() {
        memory.clear()
        seenEnvelopeDao.clear()
    }
}
