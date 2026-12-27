package com.resqnet.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import com.resqnet.permissions.ResqPermissions
import com.resqnet.service.MeshService
import com.resqnet.ui.components.ActionTile
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.MeshModePill
import com.resqnet.ui.components.MetricTile
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqBackdrop
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.deliveryLabel
import com.resqnet.ui.components.priorityColor
import com.resqnet.ui.components.sosDeliveryColor
import com.resqnet.ui.components.sosDeliveryLabel
import com.resqnet.ui.components.safetyColor
import com.resqnet.ui.components.sosStatusColor
import com.resqnet.ui.components.transportStatusColor
import com.resqnet.ui.components.transportStatusLabel
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.navigation.Routes
import com.resqnet.ui.permissions.rememberPermissionRequest
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.TransportBluetooth
import com.resqnet.ui.theme.TransportWifi
import com.resqnet.ui.theme.WarningAmber

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigate: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val missingPermissions = ResqPermissions.missingMeshPermissions(context)
    val requestPermissions = rememberPermissionRequest { granted ->
        if (granted) MeshService.startIfPermitted(context)
    }

    // SOS needs an explicit confirmation and a chosen category: nothing is sent on a single tap.
    var showSosDialog by remember { mutableStateOf(false) }
    var sosCategory by remember { mutableStateOf<SosCategory?>(null) }

    ResqBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 18.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { Spacer(Modifier.height(6.dp)) }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "RESQNET",
                            style = MaterialTheme.typography.labelMedium,
                            color = SafeGreen,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Hi ${state.displayName.ifBlank { "there" }}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary
                        )
                        Text(
                            "${state.role.label} · this device",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    HeaderIcon(ResqIcons.Bell, "Notifications") { onNavigate(Routes.NOTIFICATIONS) }
                    Spacer(Modifier.width(8.dp))
                    HeaderIcon(ResqIcons.Mesh, "Settings") { onNavigate(Routes.SETTINGS) }
                    Spacer(Modifier.width(8.dp))
                    HeaderIcon(ResqIcons.Shield, "Profile") { onNavigate(Routes.PROFILE) }
                }
            }

            item {
                // The banner describes the mesh only, and it names each radio with its real state.
                // A ready radio is not a connected peer, so "MESH READY" alone is never shown.
                val banner = HomeMeshStatus.banner(state.mesh)
                InfoBanner(
                    text = banner.text,
                    tone = if (banner.warning) BannerTone.WARNING else BannerTone.INFO
                )
            }

            item {
                LabeledRow(
                    "Delivery path",
                    state.route.summary,
                    if (state.route.canDeliverNow) SafeGreen else TextSecondary
                )
            }

            item {
                // Counters live in memory, so the value is honestly limited to this app session.
                LabeledRow(
                    "Last activity",
                    state.mesh.counters.lastActivityAt
                        .takeIf { it > 0L }
                        ?.let { "${TimeUtil.relative(it)} · this session" }
                        ?: "No message activity yet",
                    TextSecondary
                )
            }

            item {
                ResqCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Location",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                when {
                                    !state.locationPermission ->
                                        "Permission not granted. Map and location sharing cannot show your position."
                                    !state.locationServicesOn ->
                                        "Location services are off. Enable GPS for a current fix."
                                    else -> "Location is available for GPS fixes and map display."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            when {
                                !state.locationPermission -> "No permission"
                                !state.locationServicesOn -> "GPS off"
                                else -> "Available"
                            },
                            when {
                                !state.locationPermission -> EmergencyRed
                                !state.locationServicesOn -> WarningAmber
                                else -> SafeGreen
                            }
                        )
                    }
                }
            }

            if (missingPermissions.isNotEmpty()) {
                item {
                    InfoBanner(
                        text = "Nearby-device permissions are required before Bluetooth and Wi-Fi Direct " +
                            "can find other RESQNET phones.",
                        tone = BannerTone.DANGER,
                        actionLabel = "Grant",
                        onAction = { requestPermissions(missingPermissions) }
                    )
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MeshModePill(state.mesh.mode)
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        if (state.mesh.pendingEnvelopes > 0) "${state.mesh.pendingEnvelopes} queued" else "Queue empty",
                        if (state.mesh.pendingEnvelopes > 0) WarningAmber else TextMuted
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        "${state.discoveredCount} discovered",
                        if (state.discoveredCount > 0) InfoBlue else TextMuted
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        label = "PEERS",
                        value = "${state.mesh.connectedDeviceCount}",
                        accent = if (state.mesh.connectedDeviceCount > 0) SafeGreen else TextMuted,
                        icon = ResqIcons.Mesh,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "BLUETOOTH",
                        value = transportStatusLabel(state.mesh.bluetoothState?.status ?: TransportStatus.IDLE),
                        accent = transportStatusColor(state.mesh.bluetoothState?.status ?: TransportStatus.IDLE),
                        icon = ResqIcons.Bluetooth,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "WI-FI DIRECT",
                        value = transportStatusLabel(state.mesh.wifiState?.status ?: TransportStatus.IDLE),
                        accent = transportStatusColor(state.mesh.wifiState?.status ?: TransportStatus.IDLE),
                        icon = ResqIcons.WifiDirect,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                ResqCard(accent = SafeGreen, onClick = { onNavigate(Routes.WALKIE_TALKIE) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .background(SafeGreen.copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(ResqIcons.Megaphone, null, tint = SafeGreen, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Walkie-talkie",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                "Push-to-talk voice to a linked RESQNET phone",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        Text("\u203A", style = MaterialTheme.typography.headlineSmall, color = TextMuted)
                    }
                }
            }

            item { SosButton { sosCategory = null; showSosDialog = true } }

            if (state.sosMessage != null) {
                item {
                    InfoBanner(
                        text = state.sosMessage!!,
                        tone = BannerTone.INFO,
                        actionLabel = "Dismiss",
                        onAction = { viewModel.dismissSosMessage() }
                    )
                }
            }

            state.activeSos?.let { alert ->
                item {
                    ActiveSosCard(
                        alert = alert,
                        onCancel = { viewModel.cancelSos() },
                        onRetry = { viewModel.retrySos() },
                        onDetails = { onNavigate(Routes.SOS) }
                    )
                }
            }

            item {
                Column {
                    SectionHeader(title = "Tools")
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionTile(
                                label = "Situation map",
                                icon = Icons.Filled.LocationOn,
                                accent = InfoBlue,
                                onClick = { onNavigate(Routes.MAP) },
                                modifier = Modifier.weight(1f)
                            )
                            ActionTile(
                                label = "Safety status",
                                icon = ResqIcons.Shield,
                                accent = SafeGreen,
                                onClick = { onNavigate(Routes.SAFETY) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionTile(
                                label = "Rescue coordination",
                                icon = ResqIcons.Rescue,
                                accent = EmergencyRed,
                                onClick = { onNavigate(Routes.RESCUE) },
                                modifier = Modifier.weight(1f)
                            )
                            ActionTile(
                                label = "Emergency broadcast",
                                icon = ResqIcons.Megaphone,
                                accent = WarningAmber,
                                onClick = { onNavigate(Routes.BROADCAST) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = "Recent SOS alerts",
                    actionLabel = "History",
                    onAction = { onNavigate(Routes.SOS_HISTORY) }
                )
            }

            if (state.recentSos.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Sos,
                        "No SOS alerts yet",
                        "Alerts you send and alerts received from nearby devices appear here."
                    )
                }
            } else {
                items(state.recentSos, key = { it.id }) { alert ->
                    SosRow(alert) { onNavigate(Routes.SOS_HISTORY) }
                }
            }

            item {
                SectionHeader(
                    title = "Nearby devices",
                    actionLabel = "Manage",
                    onAction = { onNavigate(Routes.DEVICES) }
                )
            }

            if (state.peers.isEmpty()) {
                item {
                    ResqCard {
                        Text(
                            "No RESQNET device connected",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Open Nearby devices to scan with Bluetooth or Wi-Fi Direct. " +
                                "Messages and SOS alerts stay queued until a peer appears.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(
                                "Scan",
                                InfoBlue,
                                ResqIcons.Bluetooth,
                                Modifier.clickable { viewModel.refreshDiscovery() }
                            )
                            StatusPill(
                                "Retry queue",
                                WarningAmber,
                                null,
                                Modifier.clickable { viewModel.retryPending() }
                            )
                        }
                    }
                }
            } else {
                items(state.peers, key = { it.peerId + it.transport.name }) { peer ->
                    ResqCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .background(SafeGreen.copy(alpha = 0.15f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(ResqIcons.Devices, null, tint = SafeGreen, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(peer.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    "${peer.transport.label} · ${peer.role.label} · ${TimeUtil.relative(peer.connectedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                            StatusPill("Linked", SafeGreen)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }

        if (showSosDialog) {
            SosConfirmDialog(
                selected = sosCategory,
                onSelect = { sosCategory = it },
                busy = state.sosBusy,
                locationPermission = state.locationPermission,
                locationServicesOn = state.locationServicesOn,
                onConfirm = {
                    val category = sosCategory ?: return@SosConfirmDialog
                    showSosDialog = false
                    viewModel.raiseSos(category)
                },
                onDismiss = { showSosDialog = false },
                onMoreOptions = {
                    showSosDialog = false
                    onNavigate(Routes.SOS)
                }
            )
        }
    }
}

/**
 * Confirmation sheet for the Home SOS button. It states exactly what will happen, shows whether a
 * GPS fix will be attached, and refuses to send until a category is picked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SosConfirmDialog(
    selected: SosCategory?,
    onSelect: (SosCategory) -> Unit,
    busy: Boolean,
    locationPermission: Boolean,
    locationServicesOn: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onMoreOptions: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Send an SOS alert?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text(
                    "The alert is saved on this phone, then sent to every nearby RESQNET device " +
                        "and relayed across the mesh. If no device is connected it stays pending and " +
                        "is sent automatically when one appears.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        !locationPermission -> "No location permission: the alert will have no coordinates."
                        !locationServicesOn -> "Location services are off: only a last known fix can be attached."
                        else -> "Your current GPS position is attached when a fix is available."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (locationPermission) TextSecondary else WarningAmber
                )
                Spacer(Modifier.height(12.dp))
                Text("Emergency type", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SosCategory.entries.forEach { category ->
                        SelectableChip(
                            label = category.label,
                            selected = selected == category,
                            onClick = { onSelect(category) },
                            accent = EmergencyRed
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = selected != null && !busy) {
                Text(if (busy) "Sending…" else "Send SOS", color = EmergencyRed)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onMoreOptions) {
                    Text("More options", color = TextSecondary)
                }
                TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
            }
        }
    )
}

/** Real state of the alert raised on this device, including delivery evidence. */
@Composable
private fun ActiveSosCard(
    alert: SosAlertEntity,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDetails: () -> Unit
) {
    ResqCard(accent = EmergencyRed) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(EmergencyRed.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(ResqIcons.Sos, null, tint = EmergencyRed, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Your active SOS · ${alert.category.label}",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    "Raised ${TimeUtil.relative(alert.createdAt)} · ${alert.status.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            StatusPill(alert.status.label, sosStatusColor(alert.status))
        }
        Spacer(Modifier.height(10.dp))
        LabeledRow(
            "Delivery",
            sosDeliveryLabel(alert.deliveryStatus),
            sosDeliveryColor(alert.deliveryStatus)
        )
        LabeledRow(
            "Position",
            if (alert.latitude != null && alert.longitude != null) {
                Formatters.coordinatesShort(alert.latitude, alert.longitude) +
                    if (alert.locationIsStale) " · last known" else ""
            } else {
                "Not attached"
            }
        )
        LabeledRow("Alert id", alert.id)
        if (alert.deliveryStatus == DeliveryStatus.DELIVERED) {
            LabeledRow("Acknowledged", TimeUtil.relative(alert.acknowledgedAt ?: alert.updatedAt))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryAction(
                label = "Cancel SOS",
                onClick = onCancel,
                color = EmergencyRed,
                modifier = Modifier.weight(1f)
            )
            SecondaryAction(
                label = "Retry",
                onClick = onRetry,
                color = WarningAmber,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        PrimaryAction(
            label = "Open SOS panel",
            onClick = onDetails,
            color = SurfaceAlt,
            contentColor = TextPrimary
        )
    }
}

@Composable
private fun HeaderIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(SurfaceAlt, CircleShape)
            .clickable(onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = TextSecondary, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun SosButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(196.dp)
                .border(BorderStroke(1.dp, EmergencyRed.copy(alpha = 0.18f)), CircleShape)
                .background(EmergencyRed.copy(alpha = 0.05f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .size(152.dp)
                    .clickable { onClick() },
                shape = CircleShape,
                color = EmergencyRed,
                shadowElevation = 10.dp
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        ResqIcons.Sos,
                        contentDescription = "Send SOS",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "SOS",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Emergency alert",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SosRow(alert: SosAlertEntity, onClick: () -> Unit) {
    ResqCard(accent = priorityColor(alert.priority), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(priorityColor(alert.priority).copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(ResqIcons.Sos, null, tint = priorityColor(alert.priority), modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${alert.category.label} · ${if (alert.isMine) "You" else alert.senderName}",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${TimeUtil.relative(alert.createdAt)} · ${alert.status.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                if (alert.latitude != null && alert.longitude != null) {
                    Text(
                        Formatters.coordinatesShort(alert.latitude, alert.longitude) +
                            if (alert.locationIsStale) " · stale fix" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (alert.locationIsStale) WarningAmber else TextSecondary
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(alert.status.label, sosStatusColor(alert.status))
                Spacer(Modifier.height(4.dp))
                Text(
                    deliveryLabel(alert.deliveryStatus),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }
}
