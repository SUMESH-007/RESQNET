package com.resqnet.ui.screens.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.resqnet.data.database.entity.MapPackEntity
import com.resqnet.data.model.ConnectivityWatcher
import com.resqnet.location.LocationProvider
import com.resqnet.map.offline.BundledMapInstaller
import com.resqnet.map.offline.BundledMapState
import com.resqnet.map.offline.MapBounds
import com.resqnet.map.offline.MapPackDownloader
import com.resqnet.map.offline.MapPackLimitReason
import com.resqnet.map.offline.MapPackMath
import com.resqnet.map.offline.MapPackRepository
import com.resqnet.map.offline.MapPackStorage
import com.resqnet.map.offline.MapProviders
import com.resqnet.map.offline.MapStorageStats
import com.resqnet.map.offline.RegionResult
import com.resqnet.map.offline.RegionSearch
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The area the user picked for a new map pack. */
data class OfflineAreaSelection(
    val latitude: Double = 10.0,
    val longitude: Double = 76.9,
    val halfWidthKm: Double = 5.0,
    val minZoom: Int = MapPackMath.DEFAULT_MIN_ZOOM,
    val maxZoom: Int = MapPackMath.DEFAULT_MAX_ZOOM,
    val name: String = "",
    /** Changes only when the selection map must move to a new centre. */
    val recenterToken: Int = 0
) {
    val bounds: MapBounds get() = MapPackMath.boundsAround(latitude, longitude, halfWidthKm)
    val tileCount: Long get() = MapPackMath.tileCount(bounds, minZoom, maxZoom)
    val limit: MapPackLimitReason? get() = MapPackMath.checkLimits(bounds, minZoom, maxZoom)
}

data class OfflineMapsState(
    val packs: List<MapPackEntity> = emptyList(),
    val storage: MapStorageStats = MapStorageStats(0L, 0L, 0L),
    val online: Boolean = false,
    val downloading: Set<String> = emptySet(),
    val busy: Boolean = false,
    val message: String? = null,
    val searchResults: List<RegionResult> = emptyList(),
    val searching: Boolean = false,
    val selection: OfflineAreaSelection = OfflineAreaSelection(),
    val locating: Boolean = false,
    /** False when this build has no tile provider that allows offline downloads. */
    val downloadsEnabled: Boolean = MapProviders.downloadsEnabled,
    val downloadSourceName: String? = MapProviders.downloadSource?.name
)

/**
 * Backs the Offline Maps screen.
 *
 * Downloads are explicit and limited. The screen never starts a download by itself, and the state
 * says clearly when the phone is offline, when a pack failed its check, and how much space is left.
 */
@HiltViewModel
class OfflineMapsViewModel @Inject constructor(
    private val repository: MapPackRepository,
    private val downloader: MapPackDownloader,
    private val locationProvider: LocationProvider,
    private val bundledInstaller: BundledMapInstaller,
    connectivityWatcher: ConnectivityWatcher
) : ViewModel() {

    /** Progress and result of the bundled Coimbatore offline map setup. */
    val bundled: StateFlow<BundledMapState> = bundledInstaller.state

    private val message = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)
    private val searchResults = MutableStateFlow<List<RegionResult>>(emptyList())
    private val searching = MutableStateFlow(false)
    private val selection = MutableStateFlow(OfflineAreaSelection())
    private val locating = MutableStateFlow(false)

    /** Ids whose download loop is running right now (shown as Downloading). */
    private val active = MutableStateFlow<Set<String>>(emptySet())

    val state: StateFlow<OfflineMapsState> = combine(
        combine(repository.observeAll(), repository.observeStorage()) { packs, storage ->
            packs to storage
        },
        connectivityWatcher.state,
        combine(message, busy) { text, work -> text to work },
        combine(searchResults, searching) { results, isSearching -> results to isSearching },
        combine(selection, locating, active) { pick, isLocating, running ->
            Triple(pick, isLocating, running)
        }
    ) { packsAndStorage, connectivity, messaging, search, pickedAndRunning ->
        val (packs, storage) = packsAndStorage
        val (pick, isLocating, running) = pickedAndRunning
        OfflineMapsState(
            packs = packs,
            storage = storage,
            online = !connectivity.isOffline,
            downloading = running,
            busy = messaging.second,
            message = messaging.first,
            searchResults = search.first,
            searching = search.second,
            selection = pick,
            locating = isLocating
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OfflineMapsState())

    init {
        viewModelScope.launch { runCatching { repository.tidyPartialFiles() } }
    }

    fun setArea(latitude: Double, longitude: Double) {
        if (latitude.isNaN() || longitude.isNaN()) return
        selection.value = selection.value.copy(latitude = latitude, longitude = longitude)
    }

    fun setHalfWidth(km: Double) {
        selection.value = selection.value.copy(halfWidthKm = km.coerceIn(0.5, 100.0))
    }

    fun setMinZoom(zoom: Int) {
        val current = selection.value
        val next = zoom.coerceIn(MapPackMath.MIN_ZOOM, current.maxZoom)
        selection.value = current.copy(minZoom = next)
    }

    fun setMaxZoom(zoom: Int) {
        val current = selection.value
        val next = zoom.coerceIn(current.minZoom, MapPackMath.MAX_ZOOM)
        selection.value = current.copy(maxZoom = next)
    }

    fun setName(name: String) {
        selection.value = selection.value.copy(name = name.take(60))
    }

    fun search(query: String) {
        if (searching.value) return
        searching.value = true
        message.value = null
        viewModelScope.launch {
            RegionSearch.search(query)
                .onSuccess { results ->
                    searchResults.value = results
                    if (results.isEmpty()) {
                        message.value = "No place found. Try a town, district or landmark name."
                    }
                }
                .onFailure {
                    message.value = "The place search needs internet. Select the area on the map instead."
                }
            searching.value = false
        }
    }

    fun selectRegion(result: RegionResult) {
        selection.value = selection.value.copy(
            latitude = result.latitude,
            longitude = result.longitude,
            name = result.name.substringBefore(',').take(60).ifBlank { selection.value.name },
            recenterToken = selection.value.recenterToken + 1
        )
        searchResults.value = emptyList()
    }

    fun useMyPosition() {
        if (locating.value) return
        if (!locationProvider.hasPermission()) {
            message.value = "The location permission is not granted, so your position is not available."
            return
        }
        locating.value = true
        viewModelScope.launch {
            val fix = locationProvider.currentLocation(10_000) ?: withContext(Dispatchers.IO) {
                runCatching { locationProvider.lastKnownLocation() }.getOrNull()
            }
            if (fix != null) {
                selection.value = selection.value.copy(
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    recenterToken = selection.value.recenterToken + 1
                )
                if (fix.isStale) {
                    message.value = "No new GPS fix, so the selection uses the last known position."
                }
            } else {
                message.value = "No GPS fix yet. Move to open sky and try again."
            }
            locating.value = false
        }
    }

    fun download() {
        // Licence gate: no request is made without a provider that allows offline downloads.
        if (!MapProviders.downloadsEnabled) {
            message.value = MapProviders.DOWNLOAD_DISABLED_MESSAGE
            return
        }
        val pick = selection.value
        val limit = pick.limit
        if (limit != null) {
            message.value = limit.message
            return
        }
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            repository.prepare(pick.name, pick.bounds, pick.minZoom, pick.maxZoom)
                .onSuccess { pack ->
                    active.value = active.value + pack.id
                    downloader.start(pack)
                    message.value =
                        "Download started. You can leave this screen; progress is saved."
                }
                .onFailure { error ->
                    message.value = error.message ?: "The download could not be started."
                }
            busy.value = false
        }
    }

    fun pause(pack: MapPackEntity) {
        downloader.pause(pack)
        active.value = active.value - pack.id
    }

    fun retry(pack: MapPackEntity) {
        active.value = active.value + pack.id
        downloader.retry(pack)
    }

    fun cancel(pack: MapPackEntity) {
        downloader.cancel(pack)
        active.value = active.value - pack.id
    }

    fun delete(pack: MapPackEntity) {
        viewModelScope.launch {
            repository.delete(pack)
                .onSuccess { message.value = "The map pack was deleted." }
                .onFailure { message.value = "The map pack could not be deleted." }
        }
    }

    fun import(uri: Uri) {
        if (busy.value) return
        busy.value = true
        message.value = "Checking the map pack…"
        viewModelScope.launch {
            repository.import(uri)
                .onSuccess { message.value = "Imported ${it.name}." }
                .onFailure { message.value = it.message ?: "The map pack could not be imported." }
            busy.value = false
        }
    }

    fun export(pack: MapPackEntity, uri: Uri) {
        viewModelScope.launch {
            repository.export(pack, uri)
                .onSuccess { message.value = "The map pack was saved." }
                .onFailure { message.value = it.message ?: "The map pack could not be saved." }
        }
    }

    fun clearMessage() {
        message.value = null
    }

    fun retryBundledMap() {
        viewModelScope.launch { bundledInstaller.installIfNeeded(force = true) }
    }

    fun dismissBundledMessage() = bundledInstaller.dismissMessage()
}
