package com.resqnet.map.offline

/**
 * Which tile provider, if any, this build may bulk-download map tiles from.
 *
 * The public OpenStreetMap tile servers do not allow offline or bulk downloads: the OSM tile usage
 * policy says that "download for offline" features are prohibited, and that offline maps must use
 * self-hosted tiles or a provider that explicitly allows offline use. This app therefore ships with
 * the download source turned off and supports importing an authorised MBTiles file instead.
 *
 * The source is configurable at build time through [BuildConfig], but a URL on an OpenStreetMap
 * community host is always rejected, even when it is configured, so the policy cannot be broken by a
 * build setting.
 */
object MapProviders {

    /** Attribution that must stay visible for OpenStreetMap-derived data. */
    const val ATTRIBUTION = "© OpenStreetMap contributors"

    /** The data licence of OpenStreetMap. */
    const val LICENCE = "Open Database License (ODbL) 1.0"

    const val OSM_TILE_POLICY_URL = "https://operations.osmfoundation.org/policies/tiles"

    /** Message shown wherever a download is offered while no licensed source is configured. */
    const val DOWNLOAD_DISABLED_MESSAGE =
        "Tile download is turned off. The public OpenStreetMap tile servers do not allow offline " +
            "downloads. Import a map pack file, or build the app with a provider that allows it."

    /**
     * Hosts that must never be bulk-downloaded from. Matched against the whole URL, so both
     * `tile.openstreetmap.org` and `vector.openstreetmap.org` are blocked.
     */
    private val BLOCKED_HOST_MARKERS = listOf("openstreetmap.org", "openstreetmap.fr", "osm.org")

    /** A tile source that may be used for an offline download. */
    data class DownloadSource(
        val name: String,
        val urlTemplate: String,
        val attribution: String,
        val licence: String
    )

    /**
     * Resolves a configured source, or null when downloads must stay off.
     *
     * The template must be an `https` URL that still contains `{z}`, `{x}` and `{y}`, and its host
     * must not be a blocked community host.
     */
    fun resolve(
        name: String?,
        urlTemplate: String?,
        attribution: String?,
        licence: String?
    ): DownloadSource? {
        val template = urlTemplate?.trim().orEmpty()
        if (template.isEmpty() || !isPermitted(template)) return null
        return DownloadSource(
            name = name?.trim()?.ifBlank { "Configured map provider" } ?: "Configured map provider",
            urlTemplate = template,
            attribution = attribution?.trim()?.ifBlank { ATTRIBUTION } ?: ATTRIBUTION,
            licence = licence?.trim()?.ifBlank { LICENCE } ?: LICENCE
        )
    }

    /** True when a URL is safe to use for bulk tiles: https, a full template, and not a blocked host. */
    fun isPermitted(urlTemplate: String): Boolean {
        val lower = urlTemplate.lowercase()
        if (!lower.startsWith("https://")) return false
        if (!lower.contains("{z}") || !lower.contains("{x}") || !lower.contains("{y}")) return false
        return BLOCKED_HOST_MARKERS.none { lower.contains(it) }
    }

    /**
     * The source for this build. Null means the download feature is off and only imported packs can
     * be used. Set `OFFLINE_TILE_*` in app/build.gradle.kts to enable it.
     */
    val downloadSource: DownloadSource? by lazy {
        resolve(
            name = com.resqnet.BuildConfig.OFFLINE_TILE_PROVIDER_NAME,
            urlTemplate = com.resqnet.BuildConfig.OFFLINE_TILE_URL_TEMPLATE,
            attribution = com.resqnet.BuildConfig.OFFLINE_TILE_ATTRIBUTION,
            licence = com.resqnet.BuildConfig.OFFLINE_TILE_LICENCE
        )
    }

    val downloadsEnabled: Boolean get() = downloadSource != null
}
