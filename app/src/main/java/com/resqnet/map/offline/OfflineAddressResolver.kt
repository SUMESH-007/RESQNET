package com.resqnet.map.offline

import android.database.sqlite.SQLiteDatabase
import com.resqnet.location.GeoMath
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Result of an offline address lookup. An address is never invented. */
sealed class OfflineAddress {
    data class Resolved(val label: String) : OfflineAddress()
    data class Unavailable(val reason: String) : OfflineAddress()
}

/** One stored place name with coordinates. */
data class OfflinePlace(val name: String, val latitude: Double, val longitude: Double)

/** Pure nearest-place rule, so the lookup is testable without Android or SQLite. */
object OfflineAddressRules {
    const val MAX_DISTANCE_METERS = 250.0

    fun nearest(
        places: List<OfflinePlace>,
        latitude: Double,
        longitude: Double,
        maxMeters: Double = MAX_DISTANCE_METERS
    ): OfflinePlace? {
        if (!GeoMath.isValid(latitude, longitude)) return null
        var best: OfflinePlace? = null
        var bestDistance = Double.MAX_VALUE
        for (place in places) {
            if (place.name.isBlank()) continue
            if (!GeoMath.isValid(place.latitude, place.longitude)) continue
            val distance = GeoMath.distanceMeters(latitude, longitude, place.latitude, place.longitude)
                ?: continue
            if (distance <= maxMeters && distance < bestDistance) {
                best = place
                bestDistance = distance
            }
        }
        return best
    }
}

/**
 * Offline reverse geocoding from data stored on this device.
 *
 * The bundled Coimbatore pack is a raster MBTiles file: it holds map tiles and metadata only, no
 * street or address table. This resolver looks for an optional `places` table (columns `name`,
 * `latitude`, `longitude`) inside the installed MBTiles files. When no such data exists it returns
 * an explicit "address unavailable" result, so the screen shows the exact coordinates and never
 * invents a street name or area.
 */
@Singleton
class OfflineAddressResolver @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun resolve(latitude: Double, longitude: Double): OfflineAddress = withContext(Dispatchers.IO) {
        if (!GeoMath.isValid(latitude, longitude)) {
            return@withContext OfflineAddress.Unavailable(
                "Address unavailable: there are no valid coordinates to look up."
            )
        }
        val places = runCatching { loadPlaces() }.getOrDefault(emptyList())
        val nearest = OfflineAddressRules.nearest(places, latitude, longitude)
        if (nearest != null) {
            return@withContext OfflineAddress.Resolved(nearest.name)
        }
        OfflineAddress.Unavailable(
            if (places.isEmpty()) {
                "Address unavailable offline: installed map packs contain map tiles only, " +
                    "with no address or place-name data. Use the coordinates below."
            } else {
                "Address unavailable offline: no stored place name is near this position. " +
                    "Use the coordinates below."
            }
        )
    }

    private fun loadPlaces(): List<OfflinePlace> {
        val external = context.getExternalFilesDir(null) ?: context.filesDir
        val directory = java.io.File(external, "map_packs")
        val files = directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".mbtiles", ignoreCase = true) && it.length() > 0 }
            .orEmpty()
        if (files.isEmpty()) return emptyList()
        val places = ArrayList<OfflinePlace>()
        for (file in files) {
            if (!MapPackArchive.hasSqliteHeader(file)) continue
            var db: SQLiteDatabase? = null
            try {
                db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
                val hasTable = db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('places','place_names')",
                    null
                ).use { it.moveToFirst() }
                if (!hasTable) continue
                db.rawQuery("SELECT name, latitude, longitude FROM places LIMIT 5000", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    val latIndex = cursor.getColumnIndex("latitude")
                    val lonIndex = cursor.getColumnIndex("longitude")
                    if (nameIndex < 0 || latIndex < 0 || lonIndex < 0) return@use
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameIndex)?.trim().orEmpty()
                        val lat = cursor.getDouble(latIndex)
                        val lon = cursor.getDouble(lonIndex)
                        if (name.isNotEmpty()) places.add(OfflinePlace(name, lat, lon))
                    }
                }
            } catch (_: Exception) {
                // A damaged or unusual pack must never break the details screen.
            } finally {
                runCatching { db?.close() }
            }
        }
        return places
    }
}
