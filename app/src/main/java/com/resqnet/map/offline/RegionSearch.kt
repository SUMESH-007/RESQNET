package com.resqnet.map.offline

import com.resqnet.location.GeoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One place found by a region search. */
data class RegionResult(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val bounds: MapBounds?
)

/**
 * Region search for the Offline Maps screen.
 *
 * It uses the public Nominatim search of OpenStreetMap, only when the user asks for a search and
 * only while internet exists. The result moves the selection map; nothing else. The search never
 * runs during a download and never in the background.
 */
object RegionSearch {

    private const val ENDPOINT = "https://nominatim.openstreetmap.org/search"
    private const val USER_AGENT = "RESQNET/1.0 (offline emergency map; Android)"

    suspend fun search(query: String): Result<List<RegionResult>> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext Result.success(emptyList())
        runCatching {
            val url = URL(
                "$ENDPOINT?format=jsonv2&limit=5&q=" + URLEncoder.encode(clean, "UTF-8")
            )
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("The place search is not available now.")
                }
                val body = connection.inputStream.use { it.readBytes().decodeToString() }
                parse(body)
            } finally {
                connection.disconnect()
            }
        }
    }

    /** Parses the Nominatim JSON. Unknown fields are ignored; a bad entry is skipped. */
    fun parse(body: String): List<RegionResult> {
        val array = runCatching { Json.parseToJsonElement(body).jsonArray }.getOrElse {
            return emptyList()
        }
        return array.mapNotNull { element -> element.toRegion() }
    }

    private fun JsonElement.toRegion(): RegionResult? {
        val item: JsonObject = runCatching { jsonObject }.getOrNull() ?: return null
        val name = item.string("display_name") ?: return null
        val latitude = item.string("lat")?.toDoubleOrNull() ?: return null
        val longitude = item.string("lon")?.toDoubleOrNull() ?: return null
        if (!GeoMath.isValid(latitude, longitude)) return null
        val bounds = item["boundingbox"]?.let { box ->
            val values = runCatching { box.jsonArray }.getOrNull()
                ?.mapNotNull { it.jsonPrimitive.content.toDoubleOrNull() }
            if (values != null && values.size == 4) {
                // Nominatim order is south, north, west, east.
                MapBounds(
                    north = values[1],
                    south = values[0],
                    east = values[3],
                    west = values[2]
                ).takeIf { it.isValid }
            } else {
                null
            }
        }
        return RegionResult(name = name, latitude = latitude, longitude = longitude, bounds = bounds)
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()
}
