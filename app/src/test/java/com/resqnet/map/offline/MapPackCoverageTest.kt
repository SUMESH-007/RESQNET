package com.resqnet.map.offline

import com.resqnet.data.database.entity.MapPackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPackCoverageTest {

    private fun pack(
        status: String = MapPackEntity.STATUS_COMPLETE,
        verified: Boolean = true,
        minZoom: Int = 10,
        maxZoom: Int = 16
    ) = MapPackEntity(
        id = "pack-1",
        name = "Kochi",
        north = 10.10,
        south = 10.00,
        east = 76.40,
        west = 76.30,
        minZoom = minZoom,
        maxZoom = maxZoom,
        tileCount = 100,
        downloadedTiles = 100,
        sizeBytes = 1_000_000,
        createdAt = 1L,
        status = status,
        verified = verified,
        fileName = "kochi.mbtiles"
    )

    @Test
    fun `a complete pack covers a point inside its bounds and zoom range`() {
        assertTrue(MapPackCoverage.covers(listOf(pack()), 10.05, 76.35, 15))
    }

    @Test
    fun `a point outside the bounds is not covered`() {
        assertFalse(MapPackCoverage.covers(listOf(pack()), 11.0, 76.35, 15))
        assertFalse(MapPackCoverage.covers(listOf(pack()), 10.05, 77.0, 15))
        assertFalse(MapPackCoverage.covers(listOf(pack()), Double.NaN, 76.35, 15))
    }

    @Test
    fun `a zoom outside the pack range is not covered`() {
        assertFalse(MapPackCoverage.covers(listOf(pack()), 10.05, 76.35, 9))
        assertFalse(MapPackCoverage.covers(listOf(pack()), 10.05, 76.35, 17))
    }

    @Test
    fun `an incomplete or unverified pack is never used`() {
        assertFalse(
            MapPackCoverage.covers(
                listOf(pack(status = MapPackEntity.STATUS_DOWNLOADING)),
                10.05, 76.35, 15
            )
        )
        assertFalse(
            MapPackCoverage.covers(
                listOf(pack(verified = false)),
                10.05, 76.35, 15
            )
        )
    }

    @Test
    fun `a pack below the preferred zoom is still usable at its maximum zoom`() {
        val lowDetail = pack(minZoom = 10, maxZoom = 14)
        val candidates = MapPackCoverage.candidates(listOf(lowDetail), 10.05, 76.35, 16)
        assertEquals(1, candidates.size)
        assertEquals(14, candidates.first().second)
        assertFalse("Zoom 16 is outside the pack range", MapPackCoverage.covers(listOf(lowDetail), 10.05, 76.35, 16))
    }

    @Test
    fun `candidates prefer the pack closest to the preferred zoom and skip other regions`() {
        val regional = pack(minZoom = 10, maxZoom = 13)
        val detailed = pack().copy(
            id = "pack-2",
            name = "Kochi detailed",
            north = 10.20,
            east = 76.50,
            minZoom = 12,
            maxZoom = 16
        )
        val other = pack().copy(id = "pack-3", name = "Delhi", north = 29.0, south = 28.0, east = 78.0, west = 76.0)
        val candidates = MapPackCoverage.candidates(listOf(regional, other, detailed), 10.05, 76.35, 15)
        assertEquals(2, candidates.size)
        assertEquals("pack-2", candidates.first().first.id)
        assertEquals(15, candidates.first().second)
        assertEquals("pack-1", candidates[1].first.id)
        assertEquals(13, candidates[1].second)
    }
}
