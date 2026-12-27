package com.resqnet.map.offline

import android.content.Context
import org.osmdroid.tileprovider.MapTileProviderBase
import org.osmdroid.tileprovider.modules.OfflineTileProvider
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import java.io.File

/**
 * Connects the offline map pack files to osmdroid.
 *
 * osmdroid 6.1 can read MBTiles archives; `OfflineTileProvider` serves tiles from those files only
 * and never from the internet. When no pack is installed the map view has no online tile source:
 * the caller shows the coordinate fallback and says that map data is unavailable. No tile is ever
 * invented and no public tile server is contacted.
 */
object OfflineMapTiles {

    const val NO_DATA_MESSAGE =
        "Offline map data is unavailable for this area. Import or download this region when " +
            "internet is available."

    /** Attribution that stays on screen wherever map tiles are shown. */
    const val ATTRIBUTION = MapProviders.ATTRIBUTION

    /** One line of licence text for the map screens. */
    const val LICENCE_LINE = MapProviders.ATTRIBUTION + " · " + MapProviders.LICENCE

    /** The map pack directory used by [MapPackStorage]. Read without Hilt, for the view layer. */
    fun directory(context: Context): File {
        val external = context.getExternalFilesDir(null) ?: context.filesDir
        return File(external, "map_packs")
    }

    fun installedFiles(context: Context): List<File> = runCatching {
        directory(context).listFiles()
            ?.filter {
                it.isFile && it.name.endsWith(".mbtiles", ignoreCase = true) &&
                    it.length() > 0 && MapPackArchive.hasSqliteHeader(it)
            }
            ?.sortedBy { it.name }
            .orEmpty()
    }.getOrDefault(emptyList())

    /**
     * Null when no pack is installed or no pack file is a real SQLite file.
     *
     * osmdroid opens an archive file without complaining even when the file is not SQLite, so a
     * damaged copy would be served as "no tiles" and hide the reason. The header check keeps a
     * broken file out of the map, and the screen then says that map data is unavailable.
     */
    fun provider(context: Context, files: List<File> = installedFiles(context)): MapTileProviderBase? {
        val readable = files.filter { MapPackArchive.hasSqliteHeader(it) }
        if (readable.isEmpty()) return null
        return runCatching {
            OfflineTileProvider(SimpleRegisterReceiver(context), readable.toTypedArray())
        }.getOrNull()
    }

    /**
     * A map view that reads only from the given pack files. When [files] is empty the view has no
     * online tile source and data use is off, so it cannot contact a public tile server. Callers
     * show the coordinate fallback in that case.
     */
    fun mapView(context: Context, files: List<File>): MapView {
        // osmdroid needs the app's user agent before the first tile request.
        org.osmdroid.config.Configuration.getInstance().userAgentValue = context.packageName
        val created = provider(context, files)
        val view = if (created != null) MapView(context, created) else MapView(context)
        view.setUseDataConnection(false)
        view.setMultiTouchControls(true)
        view.setBuiltInZoomControls(false)
        view.controller.setZoom(2.5)
        view.controller.setCenter(GeoPoint(10.0, 0.0))
        return view
    }
}
