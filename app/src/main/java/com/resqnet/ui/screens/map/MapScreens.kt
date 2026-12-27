package com.resqnet.ui.screens.map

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.R
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.location.AccuracyTreatment
import com.resqnet.location.GeoMath
import com.resqnet.location.LocationActions
import com.resqnet.location.LocationFreshness
import com.resqnet.location.LocationSource
import com.resqnet.location.LocationTarget
import com.resqnet.location.MapOverlayMath
import com.resqnet.map.offline.MapAvailability
import com.resqnet.map.offline.OfflineMapTiles
import com.resqnet.permissions.ResqPermissions
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.BundledMapBanner
import com.resqnet.ui.components.CompactNotice
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.MapControlButton
import com.resqnet.ui.components.MapScaleIndicator
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.accuracyFillColor
import com.resqnet.ui.components.accuracyStrokeColor
import com.resqnet.ui.components.addAccuracyCircleOverlay
import com.resqnet.ui.components.addHeadingConeOverlay
import com.resqnet.ui.components.freshnessColor
import com.resqnet.ui.permissions.rememberLocationPermissionRequest
import com.resqnet.ui.theme.AppBackground
import com.resqnet.ui.theme.CardSurface
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.OnAccent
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
import org.osmdroid.views.overlay.Marker

/**
 * Map-first situation map.
 *
 * Tiles come from installed offline MBTiles packs only, and only when the pack has a real image
 * tile at the focused position. Without a covering pack the screen shows a clean unavailable state
 * with exact coordinates, accuracy, source and time. No street, marker or coordinate is invented,
 * and no online tile server is contacted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    viewModel: MapViewModel,
    onBack: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onOpenLocation: (LocationTarget) -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bundled by viewModel.bundledMaps.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val density = LocalDensity.current
    val requestLocation = rememberLocationPermissionRequest { granted ->
        if (granted) viewModel.refresh()
    }

    val availability = state.mapAvailability
    val canShowMap = availability?.canShowMap == true
    val filesKey = availability?.files?.joinToString("|") { it.name + ":" + it.length() }.orEmpty()
    val zoomRange = availability?.zoomRange

    var mapView by remember { mutableStateOf<MapView?>(null) }
    var selectedMarkerId by remember { mutableStateOf<String?>(null) }
    var mapReady by remember(filesKey) { mutableStateOf(false) }
    val camera = remember { MapCamera() }
    val currentZoom = remember { mutableDoubleStateOf(MapViewModel.MAP_FIX_ZOOM) }
    val centerLatitude = remember { mutableDoubleStateOf(0.0) }

    val selectedMarker = state.markers.firstOrNull { it.id == selectedMarkerId }
    val selectedIsMe = selectedMarkerId == "me" && state.myLocation != null

    LaunchedEffect(canShowMap, availability?.effectiveZoom) {
        availability?.effectiveZoom?.let { currentZoom.doubleValue = it.toDouble() }
        if (!canShowMap) mapReady = false
    }

    val mapListener = remember {
        object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                val source = event?.source ?: return false
                centerLatitude.doubleValue = source.mapCenter.latitude
                currentZoom.doubleValue = source.zoomLevelDouble
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                val source = event?.source ?: return false
                centerLatitude.doubleValue = source.mapCenter.latitude
                currentZoom.doubleValue = source.zoomLevelDouble
                return false
            }
        }
    }

    // Refresh and resume the map when the screen returns to the foreground; cancel a pending fix
    // request when the screen leaves composition.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
        mapView?.onResume()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        mapView?.onPause()
    }
    DisposableEffect(Unit) {
        onDispose {
            viewModel.cancelLocationRequests()
            mapView = null
        }
    }

    fun zoomBy(delta: Double) {
        val view = mapView ?: return
        val min = zoomRange?.first?.toDouble() ?: 0.0
        val max = zoomRange?.last?.toDouble() ?: 22.0
        val target = (view.zoomLevelDouble + delta).coerceIn(min, max)
        view.controller.setZoom(target)
        currentZoom.doubleValue = target
        mapReady = true
    }

    fun recenter() {
        val view = mapView ?: return
        val me = state.myLocation ?: return
        val min = zoomRange?.first?.toDouble() ?: 0.0
        val max = zoomRange?.last?.toDouble() ?: 22.0
        val zoom = (availability?.effectiveZoom?.toDouble() ?: MapViewModel.MAP_FIX_ZOOM)
            .coerceIn(min, max)
        camera.reset()
        view.controller.setZoom(zoom)
        view.controller.animateTo(GeoPoint(me.latitude, me.longitude))
        currentZoom.doubleValue = zoom
        centerLatitude.doubleValue = me.latitude
        selectedMarkerId = null
    }

    Box(Modifier.fillMaxSize().background(AppBackground)) {
        if (canShowMap) {
            AndroidView(
                // A fresh view for every entry into the map. Reusing a detached view crashed before.
                factory = { viewContext ->
                    OfflineMapTiles.mapView(viewContext, availability!!.files).apply {
                        // Tiles come from this phone only. The map never contacts a tile server.
                        setUseDataConnection(false)
                        setMultiTouchControls(true)
                        setBuiltInZoomControls(false)
                        setTilesScaledToDpi(false)
                        zoomRange?.let { range ->
                            setMinZoomLevel(range.first.toDouble())
                            setMaxZoomLevel(range.last.toDouble())
                        }
                        addMapListener(mapListener)
                        onResume()
                        mapView = this
                        post { mapReady = true }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { view ->
                    view.removeMapListener(mapListener)
                    view.onPause()
                    view.onDetach()
                    if (mapView === view) mapView = null
                },
                update = { view ->
                    view.overlays.clear()
                    state.myLocation?.let { location ->
                        addAccuracyCircleOverlay(
                            mapView = view,
                            latitude = location.latitude,
                            longitude = location.longitude,
                            accuracyMeters = location.accuracyMeters,
                            strokeColor = accuracyStrokeColor(location.accuracyMeters),
                            fillColor = accuracyFillColor(location.accuracyMeters)
                        )
                        addHeadingConeOverlay(
                            mapView = view,
                            latitude = location.latitude,
                            longitude = location.longitude,
                            headingDegrees = location.headingDegrees,
                            accuracyMeters = location.accuracyMeters
                        )
                        val poor = MapOverlayMath.accuracyTreatment(location.accuracyMeters) ==
                            AccuracyTreatment.POOR
                        val me = Marker(view).apply {
                            position = GeoPoint(location.latitude, location.longitude)
                            title = "You"
                            snippet = if (location.isStale) "Last known position" else "Current position"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = ContextCompat.getDrawable(
                                context,
                                if (poor) R.drawable.ic_map_me_poor else R.drawable.ic_map_me
                            )
                            setOnMarkerClickListener { _, _ ->
                                selectedMarkerId = "me"
                                true
                            }
                        }
                        view.overlays.add(me)
                    }
                    state.markers.forEach { point ->
                        val markerResource = when {
                            point.isSos -> R.drawable.ic_map_marker_sos
                            point.live -> R.drawable.ic_map_marker_live
                            else -> R.drawable.ic_map_marker_shared
                        }
                        point.accuracyMeters?.let { accuracy ->
                            addAccuracyCircleOverlay(
                                mapView = view,
                                latitude = point.latitude,
                                longitude = point.longitude,
                                accuracyMeters = accuracy,
                                strokeColor = accuracyStrokeColor(accuracy),
                                fillColor = accuracyFillColor(accuracy)
                            )
                        }
                        val marker = Marker(view).apply {
                            position = GeoPoint(point.latitude, point.longitude)
                            title = point.label
                            snippet = point.detail
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            icon = ContextCompat.getDrawable(context, markerResource)
                            setOnMarkerClickListener { _, _ ->
                                selectedMarkerId = point.id
                                true
                            }
                        }
                        view.overlays.add(marker)
                    }
                    val target = state.myLocation?.let {
                        Triple(it.latitude, it.longitude, it.timestamp)
                    } ?: state.markers.firstOrNull()?.let {
                        Triple(it.latitude, it.longitude, it.fixTime ?: 0L)
                    }
                    val focus = target?.let { camera.focusFor(it.first, it.second, it.third) }
                    if (focus != null) {
                        val min = zoomRange?.first?.toDouble() ?: 0.0
                        val max = zoomRange?.last?.toDouble() ?: 22.0
                        val focusZoom = (availability?.effectiveZoom?.toDouble()
                            ?: if (state.myLocation != null) MapViewModel.MAP_FIX_ZOOM
                            else MapViewModel.MAP_REPORT_ZOOM).coerceIn(min, max)
                        view.controller.setZoom(focusZoom)
                        view.controller.animateTo(GeoPoint(focus.first, focus.second))
                        currentZoom.doubleValue = focusZoom
                        centerLatitude.doubleValue = focus.first
                    }
                    view.invalidate()
                }
            )
        } else {
            MapUnavailablePanel(
                state = state,
                availability = availability,
                onGrant = { requestLocation(ResqPermissions.locationPermissions()) },
                onRefresh = { viewModel.refresh() },
                onOpenOfflineMaps = onOpenOfflineMaps
            )
        }

        // Compact top bar: title, offline map state and close. It never grows into a diagnostic card.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.96f),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .size(44.dp)
                    .clickable(onClickLabel = "Back") { onBack() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("‹", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                }
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.96f),
                shadowElevation = 2.dp,
                modifier = Modifier.weight(1f)
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Map",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        MapAvailabilityPill(availability, canShowMap)
                    }
                    val me = state.myLocation
                    Text(
                        when {
                            me != null -> buildString {
                                append(Formatters.accuracy(me.accuracyMeters))
                                append(" · ")
                                append(MapOverlayMath.sourceLabel(me.provider))
                                append(" · ")
                                append(TimeUtil.relative(me.timestamp))
                                if (me.isStale) append(" · last known")
                            }
                            state.loading -> "Locating…"
                            !state.permissionGranted -> "Location permission needed"
                            !state.locationEnabled -> "Location is off"
                            else -> "${state.markers.size} report(s) nearby"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (bundled.isWorking || bundled.message != null) {
            BundledMapBanner(
                state = bundled,
                onRetry = { viewModel.retryBundledMap() },
                onDismiss = { viewModel.dismissBundledMessage() },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(top = 80.dp)
            )
        }

        // Bottom controls stay out of the top bar. The map stays visible behind them.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (canShowMap) {
                Box(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.align(Alignment.BottomEnd),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val minZoom = zoomRange?.first?.toDouble() ?: 0.0
                        val maxZoom = zoomRange?.last?.toDouble() ?: 22.0
                        MapControlButton(
                            label = "+",
                            contentDescription = "Zoom in",
                            onClick = { zoomBy(1.0) },
                            enabled = currentZoom.doubleValue < maxZoom - 0.01
                        )
                        MapControlButton(
                            label = "−",
                            contentDescription = "Zoom out",
                            onClick = { zoomBy(-1.0) },
                            enabled = currentZoom.doubleValue > minZoom + 0.01
                        )
                        MapControlButton(
                            label = "◎",
                            contentDescription = "Recenter on my location",
                            onClick = { recenter() },
                            enabled = state.myLocation != null
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.96f),
                shadowElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    val me = state.myLocation
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(9.dp)
                                .background(
                                    when {
                                        me == null -> WarningAmber
                                        me.isStale -> WarningAmber
                                        MapOverlayMath.accuracyTreatment(me.accuracyMeters) == AccuracyTreatment.POOR -> WarningAmber
                                        else -> SafeGreen
                                    },
                                    CircleShape
                                )
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                when {
                                    me != null && me.isStale -> "Your last known position"
                                    me != null -> "Your position"
                                    state.loading -> "Getting your location…"
                                    !state.permissionGranted -> "Location permission not granted"
                                    !state.locationEnabled -> "Location services are off"
                                    else -> "No position yet"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            if (me != null) {
                                Text(
                                    Formatters.coordinates(me.latitude, me.longitude),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary
                                )
                            }
                        }
                        if (canShowMap && !mapReady) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = InfoBlue
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Loading map…", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                        }
                        val actionLabel = when {
                            !state.permissionGranted -> "Grant"
                            state.loading -> "Locating…"
                            else -> "Refresh"
                        }
                        Text(
                            actionLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = InfoBlue,
                            modifier = Modifier
                                .clickable(enabled = !state.loading) {
                                    if (!state.permissionGranted) {
                                        requestLocation(ResqPermissions.locationPermissions())
                                    } else {
                                        viewModel.refresh()
                                    }
                                }
                                .padding(6.dp)
                        )
                    }

                    if (canShowMap) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val scaleLat = centerLatitude.doubleValue.takeIf { it != 0.0 }
                                ?: me?.latitude ?: 0.0
                            MapScaleIndicator(
                                latitude = scaleLat,
                                zoom = currentZoom.doubleValue
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                OfflineMapTiles.ATTRIBUTION,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }

                    me?.let {
                        val accuracy = MapOverlayMath.accuracyTreatment(it.accuracyMeters)
                        if (accuracy == AccuracyTreatment.POOR) {
                            Spacer(Modifier.height(6.dp))
                            CompactNotice(
                                "Poor GPS accuracy (${Formatters.accuracy(it.accuracyMeters)}). " +
                                    "Indoors or weak satellite visibility can reduce accuracy. " +
                                    "Move to open sky and press Refresh.",
                                BannerTone.WARNING
                            )
                        }
                        if (it.isStale) {
                            Spacer(Modifier.height(6.dp))
                            CompactNotice(
                                "This is a last known fix, not a current position.",
                                BannerTone.WARNING
                            )
                        }
                    }

                    val message = state.message
                    if (message != null) {
                        Spacer(Modifier.height(6.dp))
                        CompactNotice(message, BannerTone.INFO)
                    }
                    val liveMessage = state.liveMessage
                    if (liveMessage != null) {
                        Spacer(Modifier.height(6.dp))
                        CompactNotice(
                            liveMessage,
                            BannerTone.INFO,
                            actionLabel = "OK",
                            onAction = { viewModel.clearLiveMessage() }
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    if (state.liveSharing) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SafeGreen.copy(alpha = 0.10f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .background(SafeGreen, CircleShape)
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    buildString {
                                        append("Live location on")
                                        state.liveLastSentAt?.let { at ->
                                            append(" · last update ")
                                            append(TimeUtil.relative(at))
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "Stop",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmergencyRed,
                                    modifier = Modifier
                                        .clickable { viewModel.stopLiveSharing() }
                                        .padding(6.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (state.liveSharing) SafeGreen.copy(alpha = 0.12f) else SurfaceAlt
                        ) {
                            Text(
                                if (state.liveSharing) "Live sharing on" else "Start live location",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.liveSharing) SafeGreen else TextPrimary,
                                modifier = Modifier
                                    .clickable {
                                        if (state.liveSharing) viewModel.stopLiveSharing()
                                        else viewModel.startLiveSharing()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (availability?.installed == true) "Offline maps" else "Import map pack",
                            style = MaterialTheme.typography.labelMedium,
                            color = InfoBlue,
                            modifier = Modifier
                                .clickable { onOpenOfflineMaps() }
                                .padding(6.dp)
                        )
                    }
                }
            }
        }
    }

    val sheetMarker = selectedMarker
    if (sheetMarker != null || selectedIsMe) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedMarkerId = null },
            sheetState = sheetState,
            containerColor = Color.White
        ) {
            if (sheetMarker != null) {
                MapMarkerSheetContent(
                    title = sheetMarker.label,
                    ownerName = sheetMarker.ownerName,
                    latitude = sheetMarker.latitude,
                    longitude = sheetMarker.longitude,
                    accuracyMeters = sheetMarker.accuracyMeters,
                    fixTime = sheetMarker.fixTime,
                    source = if (sheetMarker.isSos) LocationSource.SOS else LocationSource.CHAT,
                    stale = sheetMarker.stale,
                    myLatitude = state.myLocation?.latitude,
                    myLongitude = state.myLocation?.longitude,
                    onOpenDetails = {
                        val target = LocationTarget(
                            latitude = sheetMarker.latitude,
                            longitude = sheetMarker.longitude,
                            accuracyMeters = sheetMarker.accuracyMeters,
                            fixTime = sheetMarker.fixTime,
                            ownerName = sheetMarker.ownerName.ifBlank { sheetMarker.label },
                            source = if (sheetMarker.isSos) LocationSource.SOS else LocationSource.CHAT,
                            markedStale = sheetMarker.stale,
                            emergencyId = sheetMarker.sosId
                        )
                        selectedMarkerId = null
                        onOpenLocation(target)
                    },
                    onClose = { selectedMarkerId = null }
                )
            } else {
                val me = state.myLocation
                if (me != null) {
                    MapMarkerSheetContent(
                        title = "Your location",
                        ownerName = "You",
                        latitude = me.latitude,
                        longitude = me.longitude,
                        accuracyMeters = me.accuracyMeters,
                        fixTime = me.timestamp,
                        source = LocationSource.SELF,
                        stale = me.isStale,
                        myLatitude = null,
                        myLongitude = null,
                        onOpenDetails = {
                            val target = LocationTarget(
                                latitude = me.latitude,
                                longitude = me.longitude,
                                accuracyMeters = me.accuracyMeters,
                                fixTime = me.timestamp,
                                ownerName = "You",
                                source = LocationSource.SELF,
                                markedStale = me.isStale
                            )
                            selectedMarkerId = null
                            onOpenLocation(target)
                        },
                        onClose = { selectedMarkerId = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun MapAvailabilityPill(availability: MapAvailability?, canShowMap: Boolean) {
    when {
        canShowMap -> StatusPill("Offline map ready", SafeGreen)
        availability == null -> StatusPill("Checking map…", WarningAmber)
        availability.installed -> StatusPill("No map for this area", WarningAmber)
        else -> StatusPill("No offline map", WarningAmber)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapMarkerSheetContent(
    title: String,
    ownerName: String,
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float?,
    fixTime: Long?,
    source: LocationSource,
    stale: Boolean,
    myLatitude: Double?,
    myLongitude: Double?,
    onOpenDetails: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var actionMessage by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis()
    val freshness = GeoMath.freshness(fixTime, stale, now)
    val treatment = MapOverlayMath.accuracyTreatment(accuracyMeters)
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(bottom = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    "$ownerName · ${source.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            StatusPill(freshness.label, freshnessColor(freshness))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            Formatters.coordinates(latitude, longitude),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            color = TextPrimary
        )
        Spacer(Modifier.height(8.dp))
        LabeledRow(
            "Accuracy",
            Formatters.accuracy(accuracyMeters) +
                if (treatment == AccuracyTreatment.POOR) " · poor" else "",
            if (treatment == AccuracyTreatment.POOR) WarningAmber else TextPrimary
        )
        LabeledRow(
            "Recorded",
            fixTime?.let { TimeUtil.dateTime(it) + " · " + TimeUtil.relative(it, now) } ?: "not reported"
        )
        val distance = GeoMath.distanceMeters(myLatitude, myLongitude, latitude, longitude)
        if (distance != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Straight-line distance from you: ${GeoMath.formatDistance(distance)} (not road distance)",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        if (stale || freshness.isStale) {
            Spacer(Modifier.height(8.dp))
            CompactNotice(
                "This is an old position, not the sender's current place.",
                BannerTone.WARNING
            )
        }
        if (treatment == AccuracyTreatment.POOR) {
            Spacer(Modifier.height(8.dp))
            CompactNotice(
                "The reported accuracy is poor. The true position may be far from this marker.",
                BannerTone.WARNING
            )
        }
        actionMessage?.let {
            Spacer(Modifier.height(8.dp))
            CompactNotice(it, BannerTone.INFO, actionLabel = "OK") { actionMessage = null }
        }
        Spacer(Modifier.height(12.dp))
        PrimaryAction(label = "View location details", onClick = onOpenDetails)
        Spacer(Modifier.height(8.dp))
        SecondaryAction(
            label = "Copy coordinates",
            onClick = {
                val copied = LocationActions.copyCoordinates(
                    context,
                    LocationActions.coordinatesText(latitude, longitude, ownerName)
                )
                if (!copied) actionMessage = "The clipboard is not available on this device."
            }
        )
        Spacer(Modifier.height(8.dp))
        SecondaryAction(
            label = "Open in another map app",
            onClick = {
                val opened = LocationActions.openInMapApp(context, latitude, longitude, ownerName)
                if (!opened) {
                    actionMessage = "No map app on this phone accepted the coordinates. " +
                        "Copy them and enter them in the app you use."
                }
            }
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Close",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClose() }
                .padding(8.dp),
            textAlign = TextAlign.Center
        )
    }
}

/** Clean map-unavailable state with exact coordinates and a clear path to import a map pack. */
@Composable
private fun MapUnavailablePanel(
    state: MapUiState,
    availability: MapAvailability?,
    onGrant: () -> Unit,
    onRefresh: () -> Unit,
    onOpenOfflineMaps: () -> Unit
) {
    val context = LocalContext.current
    val me = state.myLocation
    val title: String
    val message: String
    when {
        availability == null -> {
            title = "Checking offline map…"
            message = "Looking for an installed map pack that contains real tiles for this position."
        }
        !state.permissionGranted -> {
            title = "Location permission needed"
            message = "Allow approximate or precise location to show your position on the map. " +
                "The map still uses offline packs only."
        }
        !state.locationEnabled -> {
            title = "Location is off"
            message = "Turn on GPS or network location, then press Refresh position."
        }
        me == null && state.loading -> {
            title = "Getting your location…"
            message = "Waiting for a real GPS or network fix. Indoors this can take a few seconds."
        }
        me == null -> {
            title = "No position yet"
            message = state.message
                ?: "Press Refresh position to get a fix. No position is invented."
        }
        availability.installed -> {
            title = "No offline map covers this position"
            message = "The installed map packs do not contain tiles for this point. Import an " +
                ".mbtiles pack for this area from Offline maps."
        }
        else -> {
            title = "Offline map not installed"
            message = "Import an .mbtiles map pack for this area from Offline maps. The exact " +
                "coordinates below still work with no connection."
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 96.dp, bottom = 212.dp)
            .padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(64.dp)
                .background(SurfaceAlt, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (availability == null || state.loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = InfoBlue
                )
            } else {
                Text("◎", style = MaterialTheme.typography.headlineMedium, color = InfoBlue)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(5.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        if (me != null) {
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = CardSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "Your reported position",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        Formatters.coordinates(me.latitude, me.longitude),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "${Formatters.accuracy(me.accuracyMeters)} · " +
                            "${MapOverlayMath.sourceLabel(me.provider)} · " +
                            "updated ${TimeUtil.relative(me.timestamp)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (me.isStale) {
                        Spacer(Modifier.height(6.dp))
                        CompactNotice(
                            "Last known fix, not a current position.",
                            BannerTone.WARNING
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (!state.permissionGranted) {
            PrimaryAction(label = "Grant location permission", onClick = onGrant, color = InfoBlue)
            Spacer(Modifier.height(8.dp))
        } else {
            PrimaryAction(
                label = if (state.loading) "Locating…" else "Refresh position",
                onClick = onRefresh,
                enabled = !state.loading
            )
            Spacer(Modifier.height(8.dp))
        }
        SecondaryAction(label = "Import offline map pack", onClick = onOpenOfflineMaps, color = InfoBlue)
        if (me != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Copy coordinates",
                style = MaterialTheme.typography.labelMedium,
                color = InfoBlue,
                modifier = Modifier
                    .clickable {
                        LocationActions.copyCoordinates(
                            context,
                            LocationActions.coordinatesText(me.latitude, me.longitude, "My location")
                        )
                    }
                    .padding(6.dp)
            )
        }
    }
}
