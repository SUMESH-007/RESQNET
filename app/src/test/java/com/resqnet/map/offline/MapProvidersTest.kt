package com.resqnet.map.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MapProvidersTest {

    @Test
    fun osmCommunityTileServersAreRejected() {
        assertFalse(MapProviders.isPermitted("https://tile.openstreetmap.org/{z}/{x}/{y}.png"))
        assertFalse(MapProviders.isPermitted("https://vector.openstreetmap.org/{z}/{x}/{y}.mvt"))
        assertFalse(MapProviders.isPermitted("https://a.osm.org/{z}/{x}/{y}.png"))
    }

    @Test
    fun osmCommunitySourceCannotBeConfigured() {
        assertNull(
            MapProviders.resolve(
                name = "OSM",
                urlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
                attribution = null,
                licence = null
            )
        )
    }

    @Test
    fun emptyConfigurationKeepsDownloadsOff() {
        assertNull(MapProviders.resolve(null, null, null, null))
        assertNull(MapProviders.resolve("Provider", "   ", null, null))
    }

    @Test
    fun licensedProviderIsAccepted() {
        val source = MapProviders.resolve(
            name = "Paid provider",
            urlTemplate = "https://api.example.com/tiles/{z}/{x}/{y}.png?key=abc",
            attribution = "© Example",
            licence = "Commercial"
        )
        assertNotNull(source)
        assertEquals("Paid provider", source!!.name)
        assertEquals("© Example", source.attribution)
        assertEquals("Commercial", source.licence)
    }

    @Test
    fun sourceMustBeACompleteHttpsTemplate() {
        assertFalse(MapProviders.isPermitted("http://api.example.com/{z}/{x}/{y}.png"))
        assertFalse(MapProviders.isPermitted("https://api.example.com/tiles.png"))
    }

    @Test
    fun defaultAttributionIsKeptWhenMissing() {
        val source = MapProviders.resolve("P", "https://api.example.com/{z}/{x}/{y}.png", "", "")
        assertEquals(MapProviders.ATTRIBUTION, source!!.attribution)
        assertEquals(MapProviders.LICENCE, source.licence)
    }

    @Test
    fun defaultBuildHasNoDownloadSource() {
        assertNull(MapProviders.downloadSource)
        assertFalse(MapProviders.downloadsEnabled)
    }
}
