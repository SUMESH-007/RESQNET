package com.resqnet.ui.screens.map

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.data.database.entity.MapPackEntity
import com.resqnet.map.offline.MapPackMath
import com.resqnet.map.offline.MapProviders
import com.resqnet.map.offline.MapStorageStats
import com.resqnet.map.offline.OfflineMapTiles
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.BundledMapBanner
import com.resqnet.ui.components.ConfirmDialog
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.CardSurface
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polygon
import java.io.File

/**
 * Offline map management: storage summary, area selection, download progress, import and export.
 *
 * The screen never downloads by itself. Every download starts from the button, is limited by
 * [MapPackMath], and says how much space it will use before it starts.
 */
@Composable
fun OfflineMapsScreen(viewModel: OfflineMapsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bundled by viewModel.bundled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf<MapPackEntity?>(null) }
    var exportPack by remember { mutableStateOf<MapPackEntity?>(null) }
    var searchText by remember { mutableStateOf("") }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.import(uri)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pack = exportPack
        exportPack = null
        if (uri != null && pack != null) viewModel.export(pack, uri)
    }

    ResqPage(
        title = "Offline maps",
        subtitle = "Downloaded map areas work with no internet",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                StorageCard(
                    used = state.storage.usedText(),
                    free = state.storage.freeText(),
                    total = state.storage.totalText()
                )
            }
            item {
                InfoBanner(
                    when {
                        !state.downloadsEnabled ->
                            MapProviders.DOWNLOAD_DISABLED_MESSAGE
                        state.online ->
                            "You are online. Download only the area you need. Tiles come from " +
                                (state.downloadSourceName ?: "the configured provider") +
                                " and the download is rate limited."
                        else ->
                            "You are offline. Installed map packs still work. " +
                                "A download needs a connection."
                    },
                    if (!state.downloadsEnabled) BannerTone.WARNING
                    else if (state.online) BannerTone.INFO else BannerTone.WARNING
                )
            }
            if (state.message != null) {
                item {
                    InfoBanner(
                        state.message!!,
                        BannerTone.INFO,
                        actionLabel = "OK",
                        onAction = { viewModel.clearMessage() }
                    )
                }
            }

            if (bundled.isWorking || bundled.message != null) {
                item {
                    BundledMapBanner(
                        state = bundled,
                        onRetry = viewModel::retryBundledMap,
                        onDismiss = viewModel::dismissBundledMessage
                    )
                }
            }

            item { SectionHeader("Download a new area") }
            item {
                SelectionCard(
                    state = state,
                    searchText = searchText,
                    onSearchTextChange = { searchText = it },
                    onSearch = { viewModel.search(searchText) },
                    onSelectRegion = { result ->
                        viewModel.selectRegion(result)
                        searchText = result.name
                    },
                    onAreaChange = { latitude, longitude -> viewModel.setArea(latitude, longitude) },
                    onHalfWidthChange = viewModel::setHalfWidth,
                    onMinZoomChange = viewModel::setMinZoom,
                    onMaxZoomChange = viewModel::setMaxZoom,
                    onNameChange = viewModel::setName,
                    onUseMyPosition = viewModel::useMyPosition,
                    onDownload = viewModel::download,
                    online = state.online,
                    downloadsEnabled = state.downloadsEnabled,
                    busy = state.busy || state.locating
                )
            }

            item { SectionHeader("Map packs on this phone") }
            if (state.packs.isEmpty()) {
                item {
                    EmptyState(
                        icon = ResqIcons.Mesh,
                        title = "No map packs yet",
                        message = "Download an area while you have internet, or import a map " +
                            "pack file from this phone's storage."
                    )
                }
            }
            items(state.packs, key = { it.id }) { pack ->
                PackCard(
                    pack = pack,
                    downloading = pack.id in state.downloading ||
                        pack.status == MapPackEntity.STATUS_DOWNLOADING,
                    onPause = { viewModel.pause(pack) },
                    onRetry = { viewModel.retry(pack) },
                    onCancel = { viewModel.cancel(pack) },
                    onDelete = { confirmDelete = pack },
                    onOpenMap = onBack,
                    onShare = { sharePack(context, pack) },
                    onExport = {
                        exportPack = pack
                        exportLauncher.launch("${pack.name.replace(' ', '_')}.mbtiles")
                    }
                )
            }

            item { SectionHeader("Import and export") }
            item {
                SecondaryAction(
                    label = "Import a map pack file (.mbtiles)",
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    enabled = !state.busy
                )
            }
            item {
                Text(
                    "Use the share button on a finished map pack to send the file to another " +
                        "phone. Android offers Bluetooth and Wi-Fi sharing. The receiving phone " +
                        "checks the file before it uses it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            item {
                Text(
                    OfflineMapTiles.ATTRIBUTION + ". Map data is made available under the " +
                        MapProviders.LICENCE + ". Map data is stored on this phone only. " +
                        "RESQNET does not use Google Maps, an online map API or a cloud service.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
            item {
                Text(
                    "Public OpenStreetMap tile servers do not allow offline or bulk downloads, so " +
                        "this build does not download from them. Only a provider that allows offline " +
                        "use may be configured in the build.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }

    confirmDelete?.let { pack ->
        ConfirmDialog(
            title = "Delete map pack?",
            message = "“${pack.name}” will be removed from this phone. " +
                "You can download it again later.",
            confirmLabel = "Delete",
            danger = true,
            onConfirm = {
                viewModel.delete(pack)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null }
        )
    }
}

@Composable
private fun StorageCard(used: String, free: String, total: String) {
    ResqCard {
        Text("Map storage", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        LabeledRow("Map packs", used)
        LabeledRow("Free space", free)
        LabeledRow("Total space", total)
        Spacer(Modifier.height(4.dp))
        Text(
            "Map packs are kept in this app's own storage and are removed when you uninstall " +
                "the app.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

@Composable
private fun SelectionCard(
    state: OfflineMapsState,
    searchText: String,
    onSearchTextChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectRegion: (com.resqnet.map.offline.RegionResult) -> Unit,
    onAreaChange: (Double, Double) -> Unit,
    onHalfWidthChange: (Double) -> Unit,
    onMinZoomChange: (Int) -> Unit,
    onMaxZoomChange: (Int) -> Unit,
    onNameChange: (String) -> Unit,
    onUseMyPosition: () -> Unit,
    onDownload: () -> Unit,
    online: Boolean,
    downloadsEnabled: Boolean,
    busy: Boolean
) {
    val context = LocalContext.current
    val selection = state.selection
    val installedFiles = remember(state.packs.size) { OfflineMapTiles.installedFiles(context) }
    val hasTiles = installedFiles.isNotEmpty()
    val mapView = remember(state.packs.size) {
        OfflineMapTiles.mapView(context, installedFiles).apply {
            controller.setZoom(11.0)
            controller.setCenter(GeoPoint(selection.latitude, selection.longitude))
        }
    }
    val rectangle = remember {
        Polygon().apply {
            setStrokeColor(android.graphics.Color.parseColor("#1565C0"))
            setStrokeWidth(5f)
            setFillColor(android.graphics.Color.argb(40, 21, 101, 192))
        }
    }
    val listener = remember {
        object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                val source = event?.source ?: return false
                val centre = source.mapCenter
                onAreaChange(centre.latitude, centre.longitude)
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean = false
        }
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        mapView.addMapListener(listener)
        if (!mapView.overlays.contains(rectangle)) mapView.overlays.add(rectangle)
        onDispose {
            mapView.removeMapListener(listener)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    // Only an explicit choice (search result or "my position") moves the selection map.
    LaunchedEffect(selection.recenterToken, mapView) {
        if (mapView.mapCenter.latitude != selection.latitude ||
            mapView.mapCenter.longitude != selection.longitude
        ) {
            mapView.controller.animateTo(GeoPoint(selection.latitude, selection.longitude))
        }
    }

    val bounds = selection.bounds
    rectangle.setPoints(
        listOf(
            GeoPoint(bounds.north, bounds.west),
            GeoPoint(bounds.north, bounds.east),
            GeoPoint(bounds.south, bounds.east),
            GeoPoint(bounds.south, bounds.west)
        )
    )
    mapView.invalidate()

    ResqCard {
        Text("Search for a place", style = MaterialTheme.typography.labelMedium, color = TextMuted)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchText,
                onValueChange = onSearchTextChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Town, district or landmark") }
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (state.searching) "…" else "Search",
                style = MaterialTheme.typography.labelLarge,
                color = InfoBlue,
                modifier = Modifier
                    .clickable(enabled = !state.searching) { onSearch() }
                    .padding(8.dp)
            )
        }
        state.searchResults.forEach { result ->
            Text(
                result.name,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectRegion(result) }
                    .padding(vertical = 8.dp)
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "Move the map to centre the box on the area you need.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, TextMuted.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
        ) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { mapView },
                    modifier = Modifier.fillMaxSize(),
                    update = { view ->
                        // Offline only: this picker never contacts an online tile server, even when
                        // the phone has internet. Tiles come from installed packs only.
                        view.setUseDataConnection(false)
                        if (!view.overlays.contains(rectangle)) view.overlays.add(rectangle)
                        view.invalidate()
                    }
                )
                if (!hasTiles) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CardSurface.copy(alpha = 0.94f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(16.dp)
                    ) {
                        Text(
                            "No offline tiles installed. The selection box still marks the area; " +
                                "use search or “Use my position” to move it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("Area size", style = MaterialTheme.typography.labelMedium, color = TextMuted)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(2.0, 5.0, 10.0, 25.0).forEach { km ->
                ChoiceChip(
                    label = "±${km.toInt()} km",
                    selected = selection.halfWidthKm == km,
                    onClick = { onHalfWidthChange(km) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        ZoomRow(
            label = "Lowest zoom",
            value = selection.minZoom,
            onMinus = { onMinZoomChange(selection.minZoom - 1) },
            onPlus = { onMinZoomChange(selection.minZoom + 1) }
        )
        ZoomRow(
            label = "Highest zoom",
            value = selection.maxZoom,
            onMinus = { onMaxZoomChange(selection.maxZoom - 1) },
            onPlus = { onMaxZoomChange(selection.maxZoom + 1) }
        )

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = selection.name,
            onValueChange = onNameChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Name for this area (optional)") }
        )

        Spacer(Modifier.height(10.dp))
        LabeledRow("Tiles", MapPackMath.tileCountText(selection.tileCount))
        LabeledRow("Estimated download", MapPackMath.estimateText(selection.tileCount))
        LabeledRow("Zoom range", "${selection.minZoom} to ${selection.maxZoom}")

        val limit = selection.limit
        if (limit != null) {
            Spacer(Modifier.height(8.dp))
            InfoBanner(limit.message, BannerTone.WARNING)
        }
        if (!online) {
            Spacer(Modifier.height(8.dp))
            InfoBanner(
                "A download needs internet. Connect to Wi-Fi or mobile data first.",
                BannerTone.WARNING
            )
        }
        if (!downloadsEnabled) {
            Spacer(Modifier.height(8.dp))
            InfoBanner(
                "Download is off in this build. Import a map pack file below.",
                BannerTone.WARNING
            )
        }

        Spacer(Modifier.height(10.dp))
        SecondaryAction(
            label = if (state.locating) "Locating…" else "Use my position",
            onClick = onUseMyPosition,
            enabled = !state.locating,
            color = InfoBlue
        )
        Spacer(Modifier.height(8.dp))
        PrimaryAction(
            label = when {
                busy -> "Working…"
                !downloadsEnabled -> "Download unavailable"
                else -> "Download this area"
            },
            onClick = onDownload,
            enabled = online && downloadsEnabled && limit == null && !busy
        )
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) InfoBlue.copy(alpha = 0.15f) else CardSurface,
        border = BorderStroke(1.dp, if (selected) InfoBlue else TextMuted.copy(alpha = 0.3f)),
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) InfoBlue else TextSecondary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ZoomRow(label: String, value: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextMuted, modifier = Modifier.weight(1f))
        StepButton("−", onMinus)
        Text(
            value.toString(),
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = 14.dp)
        )
        StepButton("+", onPlus)
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(40.dp)
            .height(36.dp)
            .background(SurfaceAlt, RoundedCornerShape(10.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
    }
}

@Composable
private fun PackCard(
    pack: MapPackEntity,
    downloading: Boolean,
    onPause: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onOpenMap: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit
) {
    ResqCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(pack.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    "Zoom ${pack.minZoom}–${pack.maxZoom} · " +
                        MapStorageStats.formatBytes(pack.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            val (label, color) = packStatus(pack, downloading)
            StatusPill(label, color)
        }

        Spacer(Modifier.height(6.dp))
        Text(
            pack.bounds.describe().replace("\n", "  ·  "),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(4.dp))
        LabeledRow("Tiles", "${pack.downloadedTiles} of ${pack.tileCount}")

        if (pack.status == MapPackEntity.STATUS_DOWNLOADING || pack.status == MapPackEntity.STATUS_PAUSED) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { pack.progress },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (pack.error != null) {
            Spacer(Modifier.height(6.dp))
            Text(pack.error, style = MaterialTheme.typography.bodySmall, color = EmergencyRed)
        }
        if (pack.isComplete) {
            Spacer(Modifier.height(2.dp))
            Text(
                if (pack.verified) "Checked and ready to use offline" else "Not checked",
                style = MaterialTheme.typography.labelSmall,
                color = if (pack.verified) SafeGreen else WarningAmber
            )
        }

        Spacer(Modifier.height(10.dp))
        when (pack.status) {
            MapPackEntity.STATUS_COMPLETE -> {
                PrimaryAction(label = "Open map", onClick = onOpenMap, color = SafeGreen)
                Spacer(Modifier.height(6.dp))
                SecondaryAction(label = "Send to another phone", onClick = onShare)
                Spacer(Modifier.height(6.dp))
                SecondaryAction(label = "Save a copy", onClick = onExport)
                Spacer(Modifier.height(6.dp))
                SecondaryAction(label = "Delete map pack", onClick = onDelete, color = EmergencyRed)
            }

            MapPackEntity.STATUS_DOWNLOADING -> {
                SecondaryAction(label = "Pause download", onClick = onPause, color = WarningAmber)
                Spacer(Modifier.height(6.dp))
                SecondaryAction(label = "Cancel download", onClick = onCancel, color = EmergencyRed)
            }

            MapPackEntity.STATUS_PAUSED -> {
                PrimaryAction(label = "Resume download", onClick = onRetry, color = InfoBlue)
                Spacer(Modifier.height(6.dp))
                SecondaryAction(label = "Cancel download", onClick = onCancel, color = EmergencyRed)
            }

            MapPackEntity.STATUS_FAILED -> {
                PrimaryAction(label = "Try again", onClick = onRetry, color = InfoBlue)
                Spacer(Modifier.height(6.dp))
                SecondaryAction(label = "Remove", onClick = onCancel, color = EmergencyRed)
            }

            else -> {
                PrimaryAction(
                    label = if (downloading) "Starting…" else "Download",
                    onClick = onRetry,
                    enabled = !downloading
                )
                Spacer(Modifier.height(6.dp))
                SecondaryAction(label = "Cancel", onClick = onCancel, color = EmergencyRed)
            }
        }
    }
}

private fun packStatus(pack: MapPackEntity, downloading: Boolean): Pair<String, Color> = when {
    pack.isComplete -> "Ready offline" to SafeGreen
    pack.status == MapPackEntity.STATUS_DOWNLOADING || downloading -> "Downloading" to InfoBlue
    pack.status == MapPackEntity.STATUS_PAUSED -> "Paused" to WarningAmber
    pack.status == MapPackEntity.STATUS_FAILED -> "Failed" to EmergencyRed
    else -> "Not started" to TextMuted
}

/** Shares the pack file with another app. Android offers Bluetooth and Wi-Fi in the chooser. */
private fun sharePack(context: android.content.Context, pack: MapPackEntity) {
    val file = File(OfflineMapTiles.directory(context), pack.fileName)
    if (!file.isFile) return
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            putExtra(android.content.Intent.EXTRA_SUBJECT, "RESQNET map pack: ${pack.name}")
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            android.content.Intent.createChooser(intent, "Send map pack")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
