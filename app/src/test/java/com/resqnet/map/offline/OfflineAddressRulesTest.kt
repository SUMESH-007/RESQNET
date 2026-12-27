package com.resqnet.map.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineAddressRulesTest {

    private val places = listOf(
        OfflinePlace("Gandhipuram", 11.0183, 76.9725),
        OfflinePlace("RS Puram", 11.0093, 76.9490),
        OfflinePlace("", 11.0168, 76.9558)
    )

    @Test
    fun `nearest stored place within range is returned`() {
        val nearest = OfflineAddressRules.nearest(places, 11.0180, 76.9720)
        assertEquals("Gandhipuram", nearest?.name)
    }

    @Test
    fun `no place is returned when none is close or the list is empty`() {
        assertNull(OfflineAddressRules.nearest(emptyList(), 11.0168, 76.9558))
        assertNull(OfflineAddressRules.nearest(places, 13.0827, 80.2707))
    }

    @Test
    fun `invalid coordinates and blank names are ignored`() {
        assertNull(OfflineAddressRules.nearest(places, 95.0, 76.9))
        val blankOnly = listOf(OfflinePlace("   ", 11.0168, 76.9558))
        assertNull(OfflineAddressRules.nearest(blankOnly, 11.0168, 76.9558))
    }

    @Test
    fun `nearest picks the closest among several places in range`() {
        val close = listOf(
            OfflinePlace("Far but in range", 11.0180, 76.9558),
            OfflinePlace("Closest", 11.0169, 76.9558)
        )
        assertEquals("Closest", OfflineAddressRules.nearest(close, 11.0168, 76.9558)?.name)
    }
}
