package com.resqnet.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.resqnet.R
import com.resqnet.location.MapOverlayMath
import com.resqnet.map.offline.MapAvailability
import com.resqnet.map.offline.OfflineMapTiles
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
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

/** Which symbol a small map preview draws at the centre. */
enum class MapPreviewMarker { ME, SHARED, LIVE, SOS }

fun markerDrawableRes(marker: MapPreviewMarker): Int = when (marker) {
    MapPreviewMarker.ME -> R.drawable.ic_map_me
    MapPreviewMarker.SHARED -> R.drawable.ic_map_marker_shared
    MapPreviewMarker.LIVE -> R.drawable.ic_map_marker_live
    MapPreviewMarker.SOS -> R.drawable.ic_map_marker_sos
}

fun markerAnchor(marker: MapPreviewMarker): Pair<Float, Float> = when (marker) {
    MapPreviewMarker.ME -> Marker.ANCHOR_CENTER to Marker.ANCHOR_CENTER
    else -> Marker.ANCHOR_CENTER to Marker.ANCHOR_BOTTOM
}

/** Adds the real reported accuracy circle to an osmdroid map. Nothing is added for bad values. */
fun addAccuracyCircleOverlay(
    mapView: MapView,
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float?,
    strokeColor: Int,
    fillColor: Int
) {
    val points = MapOverlayMath.accuracyCirclePoints(latitude, longitude, accuracyMeters)
    if (points.size < 3) return
    val polygon = Polygon().apply {
        setPoints(points.map { GeoPoint(it.first, it.second) })
        setStrokeColor(strokeColor)
        setStrokeWidth(3f)
        setFillColor(fillColor)
    }
    mapView.overlays.add(polygon)
}

/** Adds the direction cone. Empty when the heading is missing or not reliable. */
fun addHeadingConeOverlay(
    mapView: MapView,
    latitude: Double,
    longitude: Double,
    headingDegrees: Float?,
    accuracyMeters: Float?
) {
    val points = MapOverlayMath.headingConePoints(latitude, longitude, headingDegrees, accuracyMeters)
    if (points.size < 3) return
    val polygon = Polygon().apply {
        setPoints(points.map { GeoPoint(it.first, it.second) })
        setStrokeColor(android.graphics.Color.argb(150, 21, 101, 192))
        setStrokeWidth(2f)
        setFillColor(android.graphics.Color.argb(55, 21, 101, 192))
    }
    mapView.overlays.add(polygon)
}

/** Colour used for the accuracy circle of a reported fix. Poor accuracy is amber, never green. */
fun accuracyStrokeColor(accuracyMeters: Float?): Int = when (MapOverlayMath.accuracyTreatment(accuracyMeters)) {
    com.resqnet.location.AccuracyTreatment.GOOD -> android.graphics.Color.rgb(30, 142, 62)
    com.resqnet.location.AccuracyTreatment.MODERATE -> android.graphics.Color.rgb(21, 101, 192)
    com.resqnet.location.AccuracyTreatment.POOR -> android.graphics.Color.rgb(178, 106, 0)
    com.resqnet.location.AccuracyTreatment.UNKNOWN -> android.graphics.Color.rgb(138, 143, 152)
}

fun accuracyFillColor(accuracyMeters: Float?): Int = when (MapOverlayMath.accuracyTreatment(accuracyMeters)) {
    com.resqnet.location.AccuracyTreatment.GOOD -> android.graphics.Color.argb(38, 30, 142, 62)
    com.resqnet.location.AccuracyTreatment.MODERATE -> android.graphics.Color.argb(34, 21, 101, 192)
    com.resqnet.location.AccuracyTreatment.POOR -> android.graphics.Color.argb(48, 178, 106, 0)
    com.resqnet.location.AccuracyTreatment.UNKNOWN -> android.graphics.Color.argb(24, 138, 143, 152)
}

/**
 * Small offline map preview used in the location message bubble and the share-location preview.
 *
 * It reads only installed, verified MBTiles files. When no pack has a real tile at this point it
 * stops being a map and shows a clean explanation; it never draws a blank grid or invented roads.
 */
@Composable
fun OfflineMapThumbnail(
    availability: MapAvailability?,
    latitude: Double,
    longitude: Double,
    modifier: Modifier = Modifier,
    marker: MapPreviewMarker = MapPreviewMarker.SHARED,
    accuracyMeters: Float? = null,
    headingDegrees: Float? = null,
    showAccuracyCircle: Boolean = true,
    fallbackTitle: String = "No offline map for this area",
    fallbackMessage: String = "The exact coordinates are still shown and stay available offline.",
    loadingText: String = "Checking offline map…"
) {
    val shape = RoundedCornerShape(14.dp)
    if (availability == null) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(SurfaceAlt),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = InfoBlue
                )
                Spacer(Modifier.height(6.dp))
                Text(loadingText, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
        return
    }
    if (!availability.canShowMap || !com.resqnet.location.GeoMath.isValid(latitude, longitude)) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(SurfaceAlt)
                .border(1.dp, CardOutline, shape)
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(38.dp)
                        .background(Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(markerDrawableRes(marker)),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    fallbackTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    fallbackMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    val filesKey = availability.files.joinToString("|") { it.name + ":" + it.length() }
    val zoom = availability.effectiveZoom?.toDouble() ?: 15.0
    Box(modifier = modifier.clip(shape).background(SurfaceAlt)) {
        key(filesKey, latitude, longitude) {
            AndroidView(
                factory = { viewContext ->
                    OfflineMapTiles.mapView(viewContext, availability.files).apply {
                        setUseDataConnection(false)
                        setMultiTouchControls(false)
                        setBuiltInZoomControls(false)
                        setTilesScaledToDpi(false)
                        setOnTouchListener { _, _ -> true }
                        controller.setZoom(zoom)
                        controller.setCenter(GeoPoint(latitude, longitude))
                        onResume()
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    view.overlays.clear()
                    if (showAccuracyCircle) {
                        addAccuracyCircleOverlay(
                            mapView = view,
                            latitude = latitude,
                            longitude = longitude,
                            accuracyMeters = accuracyMeters,
                            strokeColor = accuracyStrokeColor(accuracyMeters),
                            fillColor = accuracyFillColor(accuracyMeters)
                        )
                    }
                    addHeadingConeOverlay(
                        mapView = view,
                        latitude = latitude,
                        longitude = longitude,
                        headingDegrees = headingDegrees,
                        accuracyMeters = accuracyMeters
                    )
                    val drawableRes = if (marker == MapPreviewMarker.ME &&
                        MapOverlayMath.accuracyTreatment(accuracyMeters) ==
                        com.resqnet.location.AccuracyTreatment.POOR
                    ) {
                        R.drawable.ic_map_me_poor
                    } else {
                        markerDrawableRes(marker)
                    }
                    val pin = Marker(view).apply {
                        position = GeoPoint(latitude, longitude)
                        val anchor = markerAnchor(marker)
                        setAnchor(anchor.first, anchor.second)
                        icon = ContextCompat.getDrawable(view.context, drawableRes)
                        setFlat(true)
                    }
                    view.overlays.add(pin)
                    view.invalidate()
                },
                onRelease = { view ->
                    view.onPause()
                    view.onDetach()
                }
            )
        }
        Text(
            "© OpenStreetMap contributors",
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp, 2.dp, 6.dp, 2.dp)
                .background(Color.White.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

/** Compact warning/status row: much smaller than a full banner, but still readable. */
@Composable
fun CompactNotice(
    text: String,
    tone: BannerTone = BannerTone.INFO,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val color = when (tone) {
        BannerTone.DANGER -> EmergencyRed
        BannerTone.WARNING -> WarningAmber
        BannerTone.SUCCESS -> SafeGreen
        BannerTone.INFO -> InfoBlue
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.09f)
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(color, CircleShape)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            if (actionLabel != null && onAction != null) {
                Text(
                    actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    modifier = Modifier
                        .clickable { onAction() }
                        .padding(start = 8.dp, top = 3.dp, bottom = 3.dp)
                )
            }
        }
    }
}

/** Small square floating map control. */
@Composable
fun MapControlButton(
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, CardOutline),
        shadowElevation = 2.dp,
        modifier = modifier
            .size(size)
            .clickable(enabled = enabled, onClickLabel = contentDescription) { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) TextPrimary else TextMuted
            )
        }
    }
}

/** Tiny scale bar for the map card. Hidden when the scale cannot be calculated. */
@Composable
fun MapScaleIndicator(
    latitude: Double,
    zoom: Double,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 74.dp
) {
    val bar = com.resqnet.map.MapScaleRules.scaleBar(latitude, zoom, maxWidth.value.toDouble()) ?: return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Column {
            Box(
                Modifier
                    .width(bar.widthPx.coerceIn(20.0, maxWidth.value.toDouble()).dp)
                    .height(3.dp)
                    .background(TextPrimary)
            )
            Box(
                Modifier
                    .width(1.dp)
                    .height(4.dp)
                    .background(TextPrimary)
            )
        }
        Text(bar.label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

/** Small neutral placeholder used while a map file check is still running. */
@Composable
fun MapLoadingPlaceholder(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardSurface),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
                color = InfoBlue
            )
            Spacer(Modifier.height(8.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
    }
}
