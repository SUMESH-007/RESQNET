package com.resqnet.location

import org.junit.Assert.*
import org.junit.Test

class LocationTargetTest {

    @Test
    fun `fromArgs rebuilds a target from valid arguments`() {
        val target = LocationTarget.fromArgs(
            latitude = "12.9716",
            longitude = "77.5946",
            accuracy = "8.5",
            fixTime = "1700000000000",
            owner = "Tester A",
            source = "CHAT",
            stale = "true"
        )
        assertNotNull(target)
        assertEquals(12.9716, target!!.latitude, 0.0001)
        assertEquals(77.5946, target.longitude, 0.0001)
        assertEquals(8.5f, target.accuracyMeters)
        assertEquals(1700000000000L, target.fixTime)
        assertEquals("Tester A", target.ownerName)
        assertEquals(LocationSource.CHAT, target.source)
        assertTrue(target.markedStale)
        assertTrue(target.isPlaceable)
    }

    @Test
    fun `fromArgs returns null for missing or non-numeric coordinates`() {
        assertNull(LocationTarget.fromArgs(null, "77.5"))
        assertNull(LocationTarget.fromArgs("12.9", null))
        assertNull(LocationTarget.fromArgs("", "77.5"))
        assertNull(LocationTarget.fromArgs("abc", "77.5"))
        assertNull(LocationTarget.fromArgs("12.9", "xyz"))
        assertNull(LocationTarget.fromArgs("NaN", "77.5"))
    }

    @Test
    fun `fromArgs defaults missing fields`() {
        val target = LocationTarget.fromArgs("12.9", "77.5", null, null, null, null, null)
        assertNotNull(target)
        assertNull(target!!.accuracyMeters)
        assertNull(target.fixTime)
        assertEquals("", target.ownerName)
        assertEquals(LocationSource.CHAT, target.source)
        assertFalse(target.markedStale)
    }

    @Test
    fun `fromArgs treats unknown source as CHAT`() {
        val target = LocationTarget.fromArgs("12.9", "77.5", null, null, null, "UNKNOWN_SOURCE", null)
        assertEquals(LocationSource.CHAT, target!!.source)
    }

    @Test
    fun `fromArgs parses stale as boolean`() {
        assertTrue(LocationTarget.fromArgs("12.9", "77.5", null, null, null, null, "true")!!.markedStale)
        assertFalse(LocationTarget.fromArgs("12.9", "77.5", null, null, null, null, "false")!!.markedStale)
        assertFalse(LocationTarget.fromArgs("12.9", "77.5", null, null, null, null, "no")!!.markedStale)
    }

    @Test
    fun `toRouteQuery produces the expected query`() {
        val target = LocationTarget(12.9716, 77.5946, 8.5f, 1700000000000L, "Tester A", LocationSource.CHAT, true)
        val query = target.toRouteQuery()
        assertTrue(query.startsWith("lat=12.9716&lon=77.5946"))
        assertTrue(query.contains("acc=8.5"))
        assertTrue(query.contains("fix=1700000000000"))
        assertTrue(query.contains("source=CHAT"))
        assertTrue(query.contains("stale=true"))
        assertTrue(query.contains("owner=Tester%20A"))
    }

    @Test
    fun `isPlaceable reflects coordinate validity`() {
        val valid = LocationTarget(12.9, 77.5)
        assertTrue(valid.isPlaceable)
        val invalid = LocationTarget(999.0, 77.5)
        assertFalse(invalid.isPlaceable)
    }

    @Test
    fun `freshness uses the target fix time`() {
        val target = LocationTarget(12.9, 77.5, null, 1700000000000L, "", LocationSource.CHAT, false)
        assertEquals(LocationFreshness.FRESH, target.freshness(now = 1700000000100L))
        assertEquals(LocationFreshness.UNKNOWN, LocationTarget(12.9, 77.5, null, null, "", LocationSource.CHAT, false).freshness())
    }

    @Test
    fun `ownerLabel falls back for blank names`() {
        assertEquals("Unknown device", LocationTarget(0.0, 0.0, null, null, "", LocationSource.CHAT, false).ownerLabel())
        assertEquals("Tester A", LocationTarget(0.0, 0.0, null, null, "Tester A", LocationSource.CHAT, false).ownerLabel())
    }
}
