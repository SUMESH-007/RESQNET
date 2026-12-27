package com.resqnet.data.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Metadata for one offline map pack. The tiles themselves live in an MBTiles file in the app's
 * private external storage; only this small record is kept in Room.
 */
@Entity(tableName = "map_packs")
data class MapPackEntity(
    @PrimaryKey val id: String,
    val name: String,
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double,
    val minZoom: Int,
    val maxZoom: Int,
    val tileCount: Int,
    val downloadedTiles: Int,
    val sizeBytes: Long,
    val createdAt: Long,
    val completedAt: Long? = null,
    val source: String = MapPackEntity.SOURCE_OSM,
    val formatVersion: Int = 1,
    /** One of [STATUS_PENDING], [STATUS_DOWNLOADING], [STATUS_PAUSED], [STATUS_COMPLETE], [STATUS_FAILED]. */
    val status: String = STATUS_PENDING,
    /** True only after the finished file was opened and checked. */
    val verified: Boolean = false,
    /** File name inside the map pack directory. Never a path supplied by another app. */
    val fileName: String,
    val error: String? = null
) {
    val progress: Float
        get() = if (tileCount <= 0) 0f else (downloadedTiles.toFloat() / tileCount).coerceIn(0f, 1f)

    val isComplete: Boolean get() = status == STATUS_COMPLETE && verified

    val bounds: com.resqnet.map.offline.MapBounds
        get() = com.resqnet.map.offline.MapBounds(north = north, south = south, east = east, west = west)

    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_DOWNLOADING = "DOWNLOADING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_COMPLETE = "COMPLETE"
        const val STATUS_FAILED = "FAILED"

        const val SOURCE_OSM = "OpenStreetMap"

        /**
         * No tile URL is kept here. Downloads use [com.resqnet.map.offline.MapProviders], which is
         * empty unless a licensed provider is configured. No Google tile server is ever used.
         */
        const val ATTRIBUTION = com.resqnet.map.offline.MapProviders.ATTRIBUTION
    }
}
