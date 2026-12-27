package com.resqnet.map.offline

import java.io.File

/**
 * Result of checking the installed offline map packs for one position.
 *
 * [covered] is true only when a complete, verified pack contains a real image tile for this
 * position at a supported zoom. A valid MBTiles file for another region is [installed] but not
 * [covered], so the screen shows the coordinate fallback instead of an empty tile grid.
 */
data class MapAvailability(
    /** At least one verified pack file exists in the app's map folder. */
    val installed: Boolean = false,
    /** A pack has a real tile at this position and a zoom in its range. */
    val covered: Boolean = false,
    /** Zoom that has a tile at this position; null when not covered. */
    val effectiveZoom: Int? = null,
    /** Zoom bounds of the covering pack, used to limit the map controls. */
    val zoomRange: IntRange? = null,
    /** Name of the covering pack, for the map status line. */
    val packName: String? = null,
    /** Verified pack files only, for osmdroid. Empty when nothing can be shown. */
    val files: List<File> = emptyList()
) {
    val canShowMap: Boolean get() = covered && effectiveZoom != null && files.isNotEmpty()

    companion object {
        fun none(): MapAvailability = MapAvailability()

        fun installedOnly(files: List<File>): MapAvailability =
            MapAvailability(installed = files.isNotEmpty(), files = files)
    }
}
