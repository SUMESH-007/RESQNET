package com.resqnet.mesh

import com.resqnet.data.database.dao.SeenEnvelopeDao
import com.resqnet.data.database.entity.SeenEnvelopeEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EnvelopeDeduplicatorTest {

    private class FakeSeenEnvelopeDao : SeenEnvelopeDao {
        private val store = mutableMapOf<String, SeenEnvelopeEntity>()
        override suspend fun insert(entity: SeenEnvelopeEntity): Long {
            store[entity.envelopeId] = entity
            return entity.envelopeId.hashCode().toLong()
        }
        override suspend fun exists(envelopeId: String): Boolean = store.containsKey(envelopeId)
        override suspend fun count(): Int = store.size
        override suspend fun prune(limit: Int) { /* no-op for testing */ }
        override suspend fun clear() { store.clear() }
    }

    @Test
    fun `isDuplicate returns false for a new envelope`() = runTest {
        val dedup = EnvelopeDeduplicator(FakeSeenEnvelopeDao())
        assertFalse(dedup.isDuplicate("env-1"))
    }

    @Test
    fun `isDuplicate returns true after markSeen in memory`() = runTest {
        val dao = FakeSeenEnvelopeDao()
        val dedup = EnvelopeDeduplicator(dao)
        assertFalse(dedup.isDuplicate("env-1"))
        dedup.markSeen("env-1", "dev-1", 0)
        assertTrue(dedup.isDuplicate("env-1"))
    }

    @Test
    fun `isDuplicate returns true for a previously persisted envelope`() = runTest {
        val dao = FakeSeenEnvelopeDao()
        val dedup = EnvelopeDeduplicator(dao)
        dao.insert(SeenEnvelopeEntity("env-1", "dev-1", 1700000000000L, 0))
        assertTrue(dedup.isDuplicate("env-1"))
    }

    @Test
    fun `markSeen persists the envelope and updates memory`() = runTest {
        val dao = FakeSeenEnvelopeDao()
        val dedup = EnvelopeDeduplicator(dao)
        dedup.markSeen("env-1", "dev-1", 3)
        assertEquals(1, dedup.memorySize())
        assertTrue(dedup.isDuplicate("env-1"))
        assertEquals(1, dao.count())
    }

    @Test
    fun `clear empties memory and the persistent store`() = runTest {
        val dao = FakeSeenEnvelopeDao()
        val dedup = EnvelopeDeduplicator(dao)
        dedup.markSeen("env-1", "dev-1", 0)
        dedup.markSeen("env-2", "dev-2", 0)
        assertEquals(2, dedup.memorySize())
        assertEquals(2, dao.count())
        dedup.clear()
        assertEquals(0, dedup.memorySize())
        assertEquals(0, dao.count())
        assertFalse(dedup.isDuplicate("env-1"))
    }
}
