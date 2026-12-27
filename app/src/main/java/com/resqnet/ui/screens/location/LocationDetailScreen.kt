package com.resqnet.ui.screens.location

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.R
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.location.AccuracyBand
import com.resqnet.location.AccuracyTreatment
import com.resqnet.location.GeoMath
import com.resqnet.location.LocationActions
import com.resqnet.location.LocationFreshness
import com.resqnet.location.LocationSource
import com.resqnet.location.LocationTarget
import com.resqnet.location.MapOverlayMath
import com.resqnet.map.offline.MapAvailability
import com.resqnet.map.offline.OfflineMapTiles
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.CompactNotice
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.accuracyColor
import com.resqnet.ui.components.accuracyFillColor
import com.resqnet.ui.components.accuracyStrokeColor
import com.resqnet.ui.components.addAccuracyCircleOverlay
import com.resqnet.ui.components.freshnessColor
import com.resqnet.ui.components.sosStatusColor
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.CardSurface
import com.resqnet.ui.theme.CardOutline
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker

/** Street-level zoom for a single shared position. */
private const val LOCATION_ZOOM = 16.0

/**
 * Full-screen detail view of one shared position.
 *
 * A map preview is drawn only from an installed offline pack that has a real tile at this point.
 * Otherwise the top area is a clean coordinate-only fallback. The bottom card holds compact
 * location details, distance and actions; warnings appear only when they apply to this position.
 */
@Composable
fun LocationDetailScreen(
    viewModel: LocationDetailViewModel,
    onBack: () -> Unit,
    onOpenOfflineMaps: () -> Unit = {},
    onOpenMap: () -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val target = state.target
    val now = remember(state) { System.currentTimeMillis() }
    val availability = state.mapAvailability
    val placeable = target != null && target.isPlaceable
    val canShowMap = placeable && availability?.canShowMap == true

    var actionMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { viewModel.cancelRequests() }
    }

    val freshness = target?.freshness(now) ?: LocationFreshness.UNKNOWN
    val accuracyBand = GeoMath.accuracyBand(target?.accuracyMeters)
    val accuracyTreatment = MapOverlayMath.accuracyTreatment(target?.accuracyMeters)

    Box(Modifier.fillMaxSize().background(SurfaceAlt)) {
        if (canShowMap && target != null) {
            val filesKey = availability!!.files.joinToString("|") { it.name + ":" + it.length() }
            val zoom = (availability.effectiveZoom?.toDouble() ?: LOCATION_ZOOM)
                .coerceIn(
                    availability.zoomRange?.first?.toDouble() ?: 0.0,
                    availability.zoomRange?.last?.toDouble() ?: 22.0
                )
            AndroidView(
                // One fresh view per entry: a detached MapView must never be attached again.
                factory = { viewContext ->
                    OfflineMapTiles.mapView(viewContext, availability.files).apply {
                        controller.setZoom(zoom)
                        controller.setCenter(GeoPoint(target.latitude, target.longitude))
                        setUseDataConnection(false)
                        setMultiTouchControls(true)
                        setBuiltInZoomControls(false)
                        setTilesScaledToDpi(false)
                        onResume()
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { view ->
                    view.onPause()
                    view.onDetach()
                },
                update = { view ->
                    view.overlays.clear()
                    state.myLocation?.let { me ->
                        addAccuracyCircleOverlay(
                            mapView = view,
                            latitude = me.latitude,
                            longitude = me.longitude,
                            accuracyMeters = me.accuracyMeters,
                            strokeColor = accuracyStrokeColor(me.accuracyMeters),
                            fillColor = accuracyFillColor(me.accuracyMeters)
                        )
                        view.overlays.add(
                            Marker(view).apply {
                                position = GeoPoint(me.latitude, me.longitude)
                                title = "You"
                                snippet = if (me.isStale) "Last known position" else "Current position"
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                icon = ContextCompat.getDrawable(
                                    context,
                                    if (MapOverlayMath.accuracyTreatment(me.accuracyMeters) ==
                                        AccuracyTreatment.POOR
                                    ) R.drawable.ic_map_me_poor else R.drawable.ic_map_me
                                )
                            }
                        )
                    }
                    addAccuracyCircleOverlay(
                        mapView = view,
                        latitude = target.latitude,
                        longitude = target.longitude,
                        accuracyMeters = target.accuracyMeters,
                        strokeColor = accuracyStrokeColor(target.accuracyMeters),
                        fillColor = accuracyFillColor(target.accuracyMeters)
                    )
                    view.overlays.add(
                        Marker(view).apply {
                            position = GeoPoint(target.latitude, target.longitude)
                            title = target.ownerLabel()
                            snippet = Formatters.coordinates(target.latitude, target.longitude)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            icon = ContextCompat.getDrawable(
                                context,
                                when (target.source) {
                                    LocationSource.SOS -> R.drawable.ic_map_marker_sos
                                    LocationSource.SELF -> R.drawable.ic_map_me
                                    else -> R.drawable.ic_map_marker_shared
                                }
                            )
                            setFlat(true)
                        }
                    )
                    view.invalidate()
                }
            )
        } else {
            CoordinateFallback(
                target = target,
                availability = availability,
                onOpenOfflineMaps = onOpenOfflineMaps
            )
        }

        // Compact top bar: selected title, owner/source and close.
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White.copy(alpha = 0.96f),
            shadowElevation = 2.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when (target?.source) {
                            LocationSource.SOS -> "SOS location"
                            LocationSource.SAFETY -> "Safety location"
                            LocationSource.SELF -> "My location"
                            else -> "Shared location"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        listOfNotNull(
                            target?.ownerLabel(),
                            target?.source?.label
                        ).distinct().joinToString(" · ").ifBlank { "Location unavailable" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1
                    )
                }
                Box(
                    Modifier
                        .size(36.dp)
                        .background(SurfaceAlt, CircleShape)
                        .clickable(onClickLabel = "Close") { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
            }
        }

        // Bottom detail sheet. It always shows the exact coordinates, even when the map is absent.
        Surface(
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 540.dp)
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Emergency location",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        if (state.isLive) "Live location" else "Last known location",
                        if (state.isLive) SafeGreen else WarningAmber
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (state.isLive) {
                        "This position is current. It updates when a newer fix arrives."
                    } else {
                        "This is the last known position, not a live fix. It is kept when GPS is lost."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )

                state.alert?.let { alert ->
                    Spacer(Modifier.height(6.dp))
                    LabeledRow("Emergency status", alert.status.label, sosStatusColor(alert.status))
                    LabeledRow(
                        "Sender",
                        (if (alert.isMine) "You" else alert.senderName.ifBlank { "Unknown device" }) +
                            " · ${alert.senderRole.label} (self-declared)"
                    )
                    LabeledRow("Emergency ID", alert.id)
                }

                Spacer(Modifier.height(8.dp))
                if (target != null && target.isPlaceable) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Latitude",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                String.format(java.util.Locale.US, "%.6f", target.latitude),
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                color = TextPrimary
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Longitude",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                String.format(java.util.Locale.US, "%.6f", target.longitude),
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                color = TextPrimary
                            )
                        }
                    }
                } else {
                    Text(
                        "No valid coordinates",
                        style = MaterialTheme.typography.titleMedium,
                        color = EmergencyRed
                    )
                }

                Spacer(Modifier.height(8.dp))
                LabeledRow(
                    "Accuracy",
                    Formatters.accuracy(target?.accuracyMeters) + " · " + accuracyBand.label,
                    accuracyColor(accuracyBand)
                )
                LabeledRow(
                    "Recorded",
                    target?.fixTime?.let {
                        TimeUtil.dateTime(it) + " · " + TimeUtil.relative(it, now)
                    } ?: "not reported",
                    if (freshness.isStale) EmergencyRed else TextPrimary
                )
                state.alert?.let { alert ->
                    LabeledRow(
                        "Last updated",
                        (alert.locationUpdatedAt ?: alert.createdAt)?.let {
                            TimeUtil.dateTime(it) + " · " + TimeUtil.relative(it, now)
                        } ?: "not reported"
                    )
                    LabeledRow(
                        "Address (offline)",
                        when (val address = state.address) {
                            is com.resqnet.map.offline.OfflineAddress.Resolved -> address.label
                            is com.resqnet.map.offline.OfflineAddress.Unavailable -> "Address unavailable"
                            null -> "Looking up offline…"
                        },
                        TextSecondary
                    )
                    LabeledRow("Altitude", com.resqnet.location.EmergencyLocationRules.formatAltitude(alert.altitudeMeters))
                    LabeledRow("Speed", com.resqnet.location.EmergencyLocationRules.formatSpeed(alert.speedMps))
                    LabeledRow("Direction of travel", com.resqnet.location.EmergencyLocationRules.formatBearing(alert.bearingDegrees))
                    LabeledRow("Battery", com.resqnet.location.EmergencyLocationRules.formatBattery(alert.batteryPercent))
                    LabeledRow(
                        "GPS signal",
                        state.gpsSignalStatus,
                        if (alert.gpsAvailable == false) WarningAmber else TextPrimary
                    )
                    LabeledRow(
                        "Position updates",
                        "${alert.locationSequence} received",
                        TextSecondary
                    )
                }
                (state.address as? com.resqnet.map.offline.OfflineAddress.Unavailable)?.let { unavailable ->
                    Spacer(Modifier.height(4.dp))
                    CompactNotice(unavailable.reason, BannerTone.INFO)
                }
                LabeledRow("Location source", target?.source?.label ?: "unknown")
                LabeledRow("Freshness", freshness.label)
                LabeledRow("Owner", target?.ownerLabel() ?: "unknown")

                if (placeable && availability == null) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = InfoBlue
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Checking offline map data…",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                } else if (placeable && !canShowMap) {
                    Spacer(Modifier.height(6.dp))
                    CompactNotice(
                        if (availability?.installed == true) {
                            "No installed offline map pack covers this location. Import a pack for this area to see a map preview."
                        } else {
                            "Offline map data is unavailable for this area. Import an .mbtiles pack in Offline maps."
                        },
                        BannerTone.INFO,
                        actionLabel = "Offline maps",
                        onAction = onOpenOfflineMaps
                    )
                }

                if (freshness.isStale) {
                    Spacer(Modifier.height(6.dp))
                    CompactNotice(
                        "This is an old position, not the sender's current place. Ask them to share again.",
                        BannerTone.WARNING
                    )
                }
                if (accuracyBand == AccuracyBand.POOR) {
                    Spacer(Modifier.height(6.dp))
                    CompactNotice(
                        "Poor GPS accuracy (${Formatters.accuracy(target?.accuracyMeters)}). " +
                            "The true position may be far from this point.",
                        BannerTone.WARNING
                    )
                }

                Spacer(Modifier.height(10.dp))
                DistanceSection(state)

                if (placeable) {
                    Spacer(Modifier.height(8.dp))
                    CompactNotice(
                        "Offline route calculation is not available: this map pack has no routing " +
                            "data. Use the straight-line distance and open the point in a map app.",
                        BannerTone.INFO
                    )
                }

                state.message?.let { text ->
                    Spacer(Modifier.height(8.dp))
                    CompactNotice(
                        text,
                        BannerTone.WARNING,
                        actionLabel = "Dismiss",
                        onAction = { viewModel.dismissMessage() }
                    )
                }
                actionMessage?.let { text ->
                    Spacer(Modifier.height(8.dp))
                    CompactNotice(
                        text,
                        BannerTone.INFO,
                        actionLabel = "OK",
                        onAction = { actionMessage = null }
                    )
                }

                Spacer(Modifier.height(10.dp))
                SecondaryAction(
                    label = "Navigation: open situation map",
                    onClick = onOpenMap,
                    color = InfoBlue
                )
                Spacer(Modifier.height(8.dp))
                if (placeable && target != null) {
                    SecondaryAction(
                        label = "Copy coordinates",
                        icon = ResqIcons.Chat,
                        onClick = {
                            val copied = LocationActions.copyCoordinates(
                                context,
                                LocationActions.coordinatesText(
                                    target.latitude,
                                    target.longitude,
                                    target.ownerLabel()
                                )
                            )
                            actionMessage = if (copied) null
                            else "The clipboard is not available on this device."
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryAction(
                        label = "Open in another map app",
                        onClick = {
                            val opened = LocationActions.openInMapApp(
                                context, target.latitude, target.longitude, target.ownerLabel()
                            )
                            actionMessage = if (opened) {
                                null
                            } else {
                                "No map application on this phone accepted the coordinates. " +
                                    "Copy them and enter them in the app you use."
                            }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                SecondaryAction(
                    label = if (state.locating) "Locating…" else "Refresh my position",
                    onClick = { viewModel.refreshMyPosition() },
                    enabled = !state.locating,
                    color = InfoBlue
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** Compact distance block. Says straight-line, and says when it cannot be calculated. */
@Composable
private fun DistanceSection(state: LocationDetailState) {
    val distance = state.distanceMeters
    val report = state.distanceReport
    Text(
        "Distance from you (straight line)",
        style = MaterialTheme.typography.labelMedium,
        color = TextMuted
    )
    Spacer(Modifier.height(2.dp))
    Text(
        GeoMath.formatDistance(distance),
        style = MaterialTheme.typography.headlineSmall,
        color = if (distance == null) TextMuted else TextPrimary
    )
    if (distance == null) {
        Text(
            when {
                !state.permissionGranted ->
                    "Not available: the location permission is not granted on this phone."
                !state.locationEnabled ->
                    "Not available: location services are off on this phone."
                else -> "Not available: this phone has no GPS fix yet."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted
        )
        return
    }
    Text(
        "Straight line only. Not a walking or road distance: RESQNET has no road data.",
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted
    )
    if (state.directionIsMeaningful) {
        Text(
            GeoMath.bearingSummary(state.bearingDegrees),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
    } else {
        Text(
            if (distance >= GeoMath.MIN_MEANINGFUL_DISTANCE_METERS) {
                "Direction hidden: reported GPS uncertainty is larger than this distance."
            } else {
                "You are within a few metres of this point, so no direction is shown."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
    }
    val uncertainty = state.uncertaintyNotice
    if (uncertainty != null) {
        Spacer(Modifier.height(5.dp))
        CompactNotice(uncertainty, BannerTone.WARNING)
    }
    state.myLocation?.let { me ->
        Spacer(Modifier.height(3.dp))
        Text(
            "Your position: ${Formatters.accuracy(me.accuracyMeters)} · " +
                if (me.isStale) "last known fix ${TimeUtil.relative(me.timestamp)}"
                else "fix ${TimeUtil.relative(me.timestamp)}",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

/** Coordinate-only view: used when no tile covers this point or the coordinates are invalid. */
@Composable
private fun CoordinateFallback(
    target: LocationTarget?,
    availability: MapAvailability?,
    onOpenOfflineMaps: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceAlt),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier.padding(top = 112.dp, start = 28.dp, end = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(62.dp)
                    .background(
                        if (target?.isPlaceable == true) Color.White else EmergencyRed.copy(alpha = 0.12f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (availability == null && target?.isPlaceable == true) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = InfoBlue
                    )
                } else {
                    Text(
                        "◎",
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (target?.isPlaceable == true) SafeGreen else EmergencyRed
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    target?.isPlaceable != true -> "No valid position"
                    availability == null -> "Checking offline map…"
                    availability.installed -> "No map covers this location"
                    else -> "Coordinate view"
                },
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(5.dp))
            Text(
                when {
                    target?.isPlaceable != true ->
                        "This location carries no usable coordinates, so no map and no distance are shown."
                    availability == null ->
                        "Looking for an installed map pack with a real tile for this point."
                    availability.installed ->
                        "The installed map packs do not contain tiles for this point. " +
                            "The exact reported coordinates are shown below."
                    else ->
                        "No offline map data is stored for this area. The exact reported " +
                            "coordinates are shown below and stay available offline."
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            if (target?.isPlaceable == true && availability != null && !availability.canShowMap) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White,
                    border = androidx.compose.foundation.BorderStroke(1.dp, CardOutline),
                    modifier = Modifier.clickable { onOpenOfflineMaps() }
                ) {
                    Text(
                        "Import an offline map pack",
                        style = MaterialTheme.typography.labelMedium,
                        color = InfoBlue,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}
