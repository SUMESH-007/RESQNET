package com.resqnet.ui.screens.sos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.database.entity.SosCancellationEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.location.GeoMath
import com.resqnet.location.LocationActions
import com.resqnet.location.LocationSource
import com.resqnet.location.LocationTarget
import com.resqnet.permissions.ResqPermissions
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.ConfirmDialog
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.deliveryColor
import com.resqnet.ui.components.deliveryLabel
import com.resqnet.ui.components.priorityColor
import com.resqnet.ui.components.sosStatusColor
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.permissions.rememberLocationPermissionRequest
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber

@Composable
fun SosScreen(
    viewModel: SosViewModel,
    onBack: (() -> Unit)? = null,
    onOpenCategories: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenMap: () -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmOpen by remember { mutableStateOf(false) }
    var cancelConfirmOpen by remember { mutableStateOf(false) }
    val requestLocation = rememberLocationPermissionRequest { granted ->
        if (granted) viewModel.refreshLocation()
    }

    ResqPage(
        title = "SOS emergency",
        subtitle = "Broadcast to nearby RESQNET devices and relay across the mesh",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                InfoBanner(
                    "Use SOS only for a real emergency. Alerts are visible to every participating " +
                        "device in radio range and are relayed further by them.",
                    BannerTone.DANGER
                )
            }

            state.sentConfirmation?.let { confirmation ->
                item {
                    SentConfirmationCard(
                        confirmation = confirmation,
                        onDismiss = viewModel::dismissSentConfirmation
                    )
                }
            }

            if (state.activeAlert != null) {
                item {
                    ResqCard(accent = EmergencyRed) {
                        SectionHeader("Active alert")
                        Spacer(Modifier.height(6.dp))
                        Text(
                            state.activeAlert!!.category.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        LabeledRow("Created", TimeUtil.dateTime(state.activeAlert!!.createdAt))
                        LabeledRow(
                            "Delivery",
                            deliveryLabel(state.activeAlert!!.deliveryStatus),
                            deliveryColor(state.activeAlert!!.deliveryStatus)
                        )
                        LabeledRow(
                            "Location tracking",
                            when {
                                state.tracking.tracking && state.tracking.gpsLost ->
                                    "GPS signal lost — last known location is kept"
                                state.tracking.tracking -> "Active — ${state.tracking.statusText.lowercase()}"
                                else -> state.tracking.statusText
                            },
                            if (state.tracking.tracking && !state.tracking.gpsLost) SafeGreen else WarningAmber
                        )
                        state.tracking.lastSuccessfulUpdateAt?.let { at ->
                            LabeledRow("Last update sent", TimeUtil.relative(at))
                        }
                        state.tracking.lastAccuracyMeters?.let { accuracy ->
                            LabeledRow("Update accuracy", Formatters.accuracy(accuracy))
                        }
                        LabeledRow(
                            "GPS signal",
                            when {
                                state.tracking.gpsLost -> "Lost — showing last known location"
                                !state.tracking.tracking -> "Not tracking"
                                else -> "Available"
                            },
                            if (state.tracking.gpsLost) WarningAmber else SafeGreen
                        )
                        Spacer(Modifier.height(8.dp))
                        if (state.activeAlert!!.deliveryStatus != DeliveryStatus.DELIVERED) {
                            SecondaryAction(
                                label = "Retry delivery",
                                onClick = viewModel::retryDelivery,
                                color = InfoBlue
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        SecondaryAction(
                            label = "Cancel this SOS",
                            onClick = { cancelConfirmOpen = true },
                            color = EmergencyRed
                        )
                    }
                }
            }

            state.latestCancellation?.let { cancellation ->
                item { CancellationCard(cancellation) }
            }

            item {
                ResqCard {
                    SectionHeader("Emergency category")
                    Spacer(Modifier.height(8.dp))
                    SosCategory.entries.chunked(2).forEach { row ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { category ->
                                SelectableChip(
                                    label = category.label,
                                    selected = state.category == category,
                                    onClick = { viewModel.selectCategory(category) },
                                    accent = priorityColor(category.priority),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (state.category != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            state.category!!.guidance,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    SecondaryAction("Category guidance", onOpenCategories)
                }
            }

            item {
                ResqCard {
                    SectionHeader("Details (optional)")
                    Spacer(Modifier.height(8.dp))
                    ResqTextField(
                        value = state.description,
                        onValueChange = viewModel::updateDescription,
                        label = "Describe the emergency",
                        placeholder = "Floor, injuries, number of people, hazards…",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5
                    )
                }
            }

            item {
                ResqCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Attach GPS location", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Text(
                                "Coordinates are shared with nearby devices in the SOS payload",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        Switch(
                            checked = state.shareLocation,
                            onCheckedChange = viewModel::setShareLocation
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (!ResqPermissions.hasLocationPermission(context)) {
                        InfoBanner(
                            text = "Location permission is not granted.",
                            tone = BannerTone.WARNING,
                            actionLabel = "Allow",
                            onAction = { requestLocation(ResqPermissions.locationPermissions()) }
                        )
                    } else {
                        val location = state.location
                        if (location == null) {
                            Text(
                                state.locationMessage ?: "No GPS fix yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = WarningAmber
                            )
                        } else {
                            LabeledRow("Coordinates", Formatters.coordinates(location.latitude, location.longitude))
                            LabeledRow("Accuracy", Formatters.accuracy(location.accuracyMeters))
                            LabeledRow(
                                "Fix time",
                                "${TimeUtil.relative(location.timestamp)} (${TimeUtil.clock(location.timestamp)})",
                                if (location.isStale) WarningAmber else TextPrimary
                            )
                            if (location.isStale) {
                                Text(
                                    "This is a last known fix, not the current position.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WarningAmber
                                )
                            }
                        }
                        if (state.locationMessage != null && location != null) {
                            Text(
                                state.locationMessage!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = WarningAmber
                            )
                        }
                        state.gpsStatus?.let { status ->
                            LabeledRow(
                                "GPS status",
                                status,
                                if (location == null || location.isStale) WarningAmber else TextPrimary
                            )
                        }
                        if (location != null) {
                            location.altitudeMeters?.let { altitude ->
                                LabeledRow(
                                    "Altitude",
                                    com.resqnet.location.EmergencyLocationRules.formatAltitude(altitude)
                                )
                            }
                            location.speedMps?.let { speed ->
                                LabeledRow(
                                    "Speed",
                                    com.resqnet.location.EmergencyLocationRules.formatSpeed(speed)
                                )
                            }
                            location.bearingDegrees?.let { bearing ->
                                LabeledRow(
                                    "Bearing",
                                    com.resqnet.location.EmergencyLocationRules.formatBearing(bearing)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (state.locationLoading) "Locating…" else "Refresh fix",
                                style = MaterialTheme.typography.labelMedium,
                                color = InfoBlue,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "${state.connectedPeers} peer(s) reachable",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        SecondaryAction("Refresh GPS fix", viewModel::refreshLocation, enabled = !state.locationLoading)
                    }
                }
            }

            if (state.resultMessage != null) {
                item {
                    InfoBanner(
                        state.resultMessage!!,
                        if (state.resultIsError) BannerTone.DANGER else BannerTone.INFO
                    )
                }
            }

            item {
                PrimaryAction(
                    label = if (state.submitting) "Sending SOS…" else "SEND SOS NOW",
                    onClick = { confirmOpen = true },
                    enabled = state.category != null && !state.submitting,
                    color = EmergencyRed,
                    icon = ResqIcons.Sos
                )
            }

            item {
                Text(
                    "Delivery is never assumed. A queued alert stays on this device and is retried " +
                        "until a participating device acknowledges it.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            item {
                SecondaryAction("Situation map", onOpenMap, color = InfoBlue)
                Spacer(Modifier.height(8.dp))
                SecondaryAction("View SOS history", onOpenHistory)
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (confirmOpen) {
        ConfirmDialog(
            title = "Send ${state.category?.label ?: "SOS"}?",
            message = "This will broadcast an SOS alert to nearby RESQNET devices. " +
                "It cannot be recalled from devices that already received it.",
            confirmLabel = "Send SOS",
            danger = true,
            onConfirm = {
                confirmOpen = false
                viewModel.submitSos()
            },
            onDismiss = { confirmOpen = false }
        )
    }

    if (cancelConfirmOpen) {
        ConfirmDialog(
            title = "Cancel your SOS?",
            message = "A signed cancellation is queued and sent to every device that holds the " +
                "alert, which marks it cancelled instead of keeping it in the active rescue list. " +
                "The alert stays in SOS history as an audit record. Delivery is shown once a device " +
                "acknowledges it.",
            confirmLabel = "Cancel SOS",
            dismissLabel = "Keep active",
            danger = true,
            onConfirm = {
                cancelConfirmOpen = false
                viewModel.cancelActiveAlert()
            },
            onDismiss = { cancelConfirmOpen = false }
        )
    }
}

@Composable
private fun SentConfirmationCard(
    confirmation: com.resqnet.notifications.SosSentConfirmation,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = EmergencyRed,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    ResqIcons.Sos,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "SOS SENT · ${confirmation.categoryLabel}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                confirmation.headline,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                confirmation.detail,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White
            )
            Spacer(Modifier.height(4.dp))
            Text(
                confirmation.locationLine,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Dismiss",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier
                    .clickable { onDismiss() }
                    .padding(vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun CancellationCard(cancellation: SosCancellationEntity) {
    ResqCard(accent = TextMuted) {
        SectionHeader("Cancellation notice")
        Spacer(Modifier.height(6.dp))
        Text(
            "Signed cancellation for ${cancellation.sosId.take(16)}",
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        LabeledRow("Queued", TimeUtil.dateTime(cancellation.createdAt))
        LabeledRow(
            "Delivery",
            deliveryLabel(cancellation.deliveryStatus),
            deliveryColor(cancellation.deliveryStatus)
        )
        if (cancellation.acknowledgedAt != null) {
            LabeledRow(
                "Acknowledged by",
                cancellation.acknowledgedByName ?: "a device",
                SafeGreen
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "The original alert remains in SOS history with status Cancelled; nothing was deleted.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

@Composable
fun SosCategoriesScreen(onBack: () -> Unit, onComposeSos: () -> Unit) {
    ResqPage(
        title = "Emergency categories",
        subtitle = "What to include in each type of alert",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(SosCategory.entries) { category ->
                ResqCard(accent = priorityColor(category.priority)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .background(priorityColor(category.priority).copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                ResqIcons.Sos,
                                contentDescription = null,
                                tint = priorityColor(category.priority),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            category.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(category.priority.label, priorityColor(category.priority))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(category.guidance, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                PrimaryAction("Compose SOS", onComposeSos, color = EmergencyRed, icon = ResqIcons.Sos)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun SosHistoryScreen(
    viewModel: SosHistoryViewModel,
    onBack: () -> Unit,
    onOpenLocation: (LocationTarget) -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var cancelAlert by remember { mutableStateOf<SosAlertEntity?>(null) }

    ResqPage(
        title = "SOS history",
        subtitle = "Stored on this device",
        onBack = onBack
    ) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectableChip(
                    label = "Received",
                    selected = !state.showMine,
                    onClick = { viewModel.toggleMine(false) }
                )
                SelectableChip(
                    label = "Sent by me",
                    selected = state.showMine,
                    onClick = { viewModel.toggleMine(true) }
                )
                SelectableChip(
                    label = if (state.hideArchived) "Archived hidden" else "Archived shown",
                    selected = state.hideArchived,
                    onClick = { viewModel.setHideArchived(!state.hideArchived) }
                )
            }
            Spacer(Modifier.height(10.dp))
            if (state.message != null) {
                InfoBanner(
                    state.message!!,
                    if (state.messageIsError) BannerTone.DANGER else BannerTone.SUCCESS,
                    actionLabel = "Dismiss",
                    onAction = { viewModel.dismissMessage() }
                )
                Spacer(Modifier.height(8.dp))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.visible.isEmpty()) {
                    item {
                        EmptyState(
                            ResqIcons.Sos,
                            "Nothing here yet",
                            if (state.showMine) "SOS alerts you send are stored here with their delivery state."
                            else "SOS alerts received from other devices will appear here."
                        )
                    }
                } else {
                    items(state.visible, key = { it.id }) { alert ->
                        SosHistoryCard(
                            alert = alert,
                            myLocation = state.myLocation,
                            cancellation = state.cancellationFor(alert.id),
                            onCancel = { cancelAlert = alert },
                            onRetry = { viewModel.retry(alert) },
                            onToggleArchive = { viewModel.setArchived(alert, !alert.archived) },
                            onOpenLocation = onOpenLocation
                        )
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    if (cancelAlert != null) {
        ConfirmDialog(
            title = "Cancel this SOS?",
            message = "A signed cancellation is sent to every device that holds this alert and to " +
                "devices that reconnect later. The alert is kept in history as cancelled.",
            confirmLabel = "Cancel alert",
            dismissLabel = "Keep",
            danger = true,
            onConfirm = {
                cancelAlert?.let(viewModel::cancelOwn)
                cancelAlert = null
            },
            onDismiss = { cancelAlert = null }
        )
    }
}

@Composable
private fun SosHistoryCard(
    alert: SosAlertEntity,
    myLocation: com.resqnet.location.LocationSnapshot?,
    cancellation: SosCancellationEntity?,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onToggleArchive: () -> Unit,
    onOpenLocation: (LocationTarget) -> Unit
) {
    val context = LocalContext.current
    val target = if (alert.latitude != null && alert.longitude != null) {
        LocationTarget(
            latitude = alert.latitude,
            longitude = alert.longitude,
            accuracyMeters = alert.locationAccuracyMeters,
            fixTime = alert.locationTimestamp,
            ownerName = if (alert.isMine) "You" else alert.senderName,
            source = LocationSource.SOS,
            markedStale = alert.locationIsStale,
            emergencyId = alert.id
        )
    } else {
        null
    }
    val distance = GeoMath.distanceMeters(
        myLocation?.latitude,
        myLocation?.longitude,
        alert.latitude,
        alert.longitude
    )
    ResqCard(accent = priorityColor(alert.priority)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(alert.category.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    "${if (alert.isMine) "You" else alert.senderName} · ${TimeUtil.dateTime(alert.createdAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            StatusPill(alert.status.label, sosStatusColor(alert.status))
        }
        if (alert.archived) {
            Spacer(Modifier.height(4.dp))
            StatusPill("Archived · protected from retention", InfoBlue, ResqIcons.Lock)
        }
        if (alert.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                alert.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
        LabeledRow("Priority", alert.priority.label, priorityColor(alert.priority))
        LabeledRow("Delivery", deliveryLabel(alert.deliveryStatus), deliveryColor(alert.deliveryStatus))
        LabeledRow("Hops", "${alert.hopCount}")
        LabeledRow(
            "Location",
            if (alert.latitude != null && alert.longitude != null) {
                Formatters.coordinatesShort(alert.latitude, alert.longitude) +
                    if (alert.locationIsStale) " (last known)" else ""
            } else {
                "unavailable"
            },
            if (alert.locationIsStale) WarningAmber else TextPrimary
        )
        if (target != null) {
            LabeledRow(
                "Distance",
                if (distance != null) {
                    GeoMath.formatDistance(distance) + " · straight line"
                } else {
                    "cannot be calculated (no GPS fix on this phone)"
                },
                if (distance != null) TextPrimary else WarningAmber
            )
            LabeledRow(
                "GPS accuracy",
                Formatters.accuracy(alert.locationAccuracyMeters),
                TextPrimary
            )
            Spacer(Modifier.height(8.dp))
            SecondaryAction(
                label = "Open map and distance",
                onClick = { onOpenLocation(target) },
                color = InfoBlue
            )
            Spacer(Modifier.height(6.dp))
            SecondaryAction(
                label = "Copy coordinates",
                onClick = {
                    LocationActions.copyCoordinates(
                        context,
                        LocationActions.coordinatesText(
                            target.latitude,
                            target.longitude,
                            target.ownerLabel()
                        )
                    )
                }
            )
        }
        if (alert.acknowledgedAt != null) {
            LabeledRow("Acknowledged", TimeUtil.dateTime(alert.acknowledgedAt))
        }
        if (alert.assignedToName != null) {
            LabeledRow("Assigned to", alert.assignedToName)
        }
        if (alert.notes != null) {
            LabeledRow("Rescue notes", alert.notes, TextSecondary)
        }
        if (cancellation != null) {
            LabeledRow(
                "Cancellation",
                deliveryLabel(cancellation.deliveryStatus) +
                    if (cancellation.acknowledgedAt != null) " · acknowledged" else "",
                deliveryColor(cancellation.deliveryStatus)
            )
        }
        if (alert.isMine && alert.status.isOpen) {
            Spacer(Modifier.height(8.dp))
            if (alert.deliveryStatus != DeliveryStatus.DELIVERED) {
                SecondaryAction("Retry delivery", onRetry, color = InfoBlue)
                Spacer(Modifier.height(6.dp))
            }
            SecondaryAction("Cancel alert", onCancel, color = EmergencyRed)
        }
        Spacer(Modifier.height(6.dp))
        SecondaryAction(
            label = if (alert.archived) "Remove from archive" else "Archive this record",
            onClick = onToggleArchive,
            color = if (alert.archived) WarningAmber else InfoBlue
        )
        if (!alert.isMine) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Sender role: ${alert.senderRole.label} (self-declared; see Rescue for local trust)",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}
