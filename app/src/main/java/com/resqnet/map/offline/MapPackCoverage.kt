package com.resqnet.map.offline

import com.resqnet.data.database.entity.MapPackEntity
import kotlin.math.abs

/**
 * Pure coverage rule for installed offline map packs. A pack only counts when it is complete and
 * verified, its zoom range includes the requested zoom, and the point is inside its bounds.
 */
object MapPackCoverage {
    fun covers(packs: List<MapPackEntity>, latitude: Double, longitude: Double, zoom: Int): Boolean {
        if (latitude.isNaN() || longitude.isNaN() || !latitude.isFinite() || !longitude.isFinite()) {
            return false
        }
        return packs.any { pack ->
            pack.isComplete &&
                zoom >= pack.minZoom && zoom <= pack.maxZoom &&
                pack.bounds.contains(latitude, longitude)
        }
    }

    /**
     * Packs that contain this point, each with the zoom the map should use: the preferred zoom
     * clamped into the pack's own range. The closest zoom to the preference comes first.
     *
     * A pack with a maximum zoom below the preference is still usable at its maximum zoom; this is
     * why the screen does not require the exact preferred zoom to be inside the range.
     */
    fun candidates(
        packs: List<MapPackEntity>,
        latitude: Double,
        longitude: Double,
        preferredZoom: Int
    ): List<Pair<MapPackEntity, Int>> {
        if (!com.resqnet.location.GeoMath.isValid(latitude, longitude)) return emptyList()
        return packs
            .filter { pack ->
                pack.isComplete && pack.bounds.isValid && pack.minZoom <= pack.maxZoom &&
                    pack.maxZoom >= MapPackTileRules.MIN_SUPPORTED_ZOOM &&
                    pack.minZoom <= MapPackTileRules.MAX_SUPPORTED_ZOOM &&
                    pack.bounds.contains(latitude, longitude)
            }
            .map { pack ->
                pack to preferredZoom.coerceIn(pack.minZoom, pack.maxZoom)
            }
            .sortedWith(
                compareBy<Pair<MapPackEntity, Int>> { abs(it.second - preferredZoom) }
                    .thenByDescending { it.second }
            )
    }
}
