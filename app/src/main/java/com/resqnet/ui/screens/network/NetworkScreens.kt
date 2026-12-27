package com.resqnet.ui.screens.network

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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.TimeUtil
import com.resqnet.discovery.NearbyDevice
import com.resqnet.discovery.NearbyState
import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import com.resqnet.mesh.DiscoveredDevice
import com.resqnet.permissions.ResqPermissions
import com.resqnet.ui.components.ActionTile
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.MeshModePill
import com.resqnet.ui.components.MetricTile
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.TransportBadge
import com.resqnet.ui.components.transportStatusColor
import com.resqnet.ui.components.transportStatusLabel
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.navigation.Routes
import com.resqnet.ui.permissions.rememberPermissionRequest
import com.resqnet.wifi.P2pPhase
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.TransportBluetooth
import com.resqnet.ui.theme.TransportWifi
import com.resqnet.ui.theme.WarningAmber

/** Android caps discoverable mode at 300 seconds. */
private const val DISCOVERABLE_SECONDS = 300

/** Plain-language name for each Wi-Fi Direct framework phase. */
private fun wifiPhaseLabel(phase: P2pPhase): String = when (phase) {
    P2pPhase.IDLE -> "ready"
    P2pPhase.INITIALIZING -> "starting"
    P2pPhase.DISCOVERING -> "searching"
    P2pPhase.PEERS_FOUND -> "search finished"
    P2pPhase.CONNECTING -> "group forming"
    P2pPhase.GROUP_FORMED -> "group formed"
    P2pPhase.APPLICATION_HANDSHAKE -> "checking the RESQNET handshake"
    P2pPhase.CONNECTED -> "linked"
    P2pPhase.DISCONNECTED -> "disconnected"
    P2pPhase.ERROR -> "error"
}

@Composable
fun DevicesScreen(viewModel: NetworkViewModel, onNavigate: (String) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val missing = ResqPermissions.missingMeshPermissions(context)
    val requestPermissions = rememberPermissionRequest { granted ->
        if (granted) viewModel.refresh()
    }

    // Taken from the engine's own status: no permission-checked adapter call from the UI thread.
    val bluetoothEnabled = state.mesh.bluetoothState?.let { radio ->
        radio.supported && radio.status != TransportStatus.DISABLED &&
            radio.status != TransportStatus.UNSUPPORTED
    } ?: false

    // A Bluetooth scan only sees a phone that is in discoverable mode. Android keeps a phone
    // hidden by default, so without this request Phone A can never find Phone B.
    val discoverableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.onDiscoverableResult(result.resultCode != Activity.RESULT_CANCELED)
    }
    val askDiscoverable: () -> Unit = {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
            .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_SECONDS)
        val launched = runCatching { discoverableLauncher.launch(intent) }
        if (launched.isFailure) viewModel.onDiscoverableResult(false)
    }
    ResqPage(
        title = "Nearby devices",
        subtitle = "Bluetooth and Wi-Fi Direct links to phones running RESQNET",
        onBack = null
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val discoveredNow = state.nearby.count { it.state == NearbyState.DISCOVERED }
                val searching = state.mesh.anyRadioScanning
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MeshModePill(state.mesh.mode)
                    Spacer(Modifier.width(8.dp))
                    // The label follows the real radio state: it says "Searching" only while a scan
                    // runs, and shows the final count when the scan has finished.
                    StatusPill(
                        if (searching) "Searching…" else "Scan finished · $discoveredNow found",
                        when {
                            searching -> WarningAmber
                            discoveredNow == 0 -> TextMuted
                            else -> InfoBlue
                        }
                    )
                }
            }

            if (state.actionMessage != null) {
                item {
                    InfoBanner(
                        text = state.actionMessage!!,
                        tone = BannerTone.INFO,
                        actionLabel = "Dismiss",
                        onAction = { viewModel.dismissMessage() }
                    )
                }
            }

            if (missing.isNotEmpty()) {
                item {
                    InfoBanner(
                        text = "Device discovery needs nearby-device permissions " +
                            "(${missing.size} not granted).",
                        tone = BannerTone.DANGER,
                        actionLabel = "Grant",
                        onAction = { requestPermissions(missing) }
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        "Scan now",
                        InfoBlue,
                        ResqIcons.Mesh,
                        Modifier.clickable { viewModel.refresh() }
                    )
                    StatusPill(
                        "Retry queue",
                        WarningAmber,
                        null,
                        Modifier.clickable { viewModel.retryQueue() }
                    )
                }
            }

            item { SectionHeader("Radio details") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionTile(
                        label = "Bluetooth",
                        icon = ResqIcons.Bluetooth,
                        accent = TransportBluetooth,
                        onClick = { onNavigate(Routes.BLUETOOTH) },
                        modifier = Modifier.weight(1f)
                    )
                    ActionTile(
                        label = "Wi-Fi Direct",
                        icon = ResqIcons.WifiDirect,
                        accent = TransportWifi,
                        onClick = { onNavigate(Routes.WIFI_DIRECT) },
                        modifier = Modifier.weight(1f)
                    )
                    ActionTile(
                        label = "Mesh status",
                        icon = ResqIcons.Mesh,
                        accent = InfoBlue,
                        onClick = { onNavigate(Routes.MESH) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                RadioCard(
                    icon = ResqIcons.Bluetooth,
                    title = "Bluetooth",
                    status = state.mesh.bluetoothState?.status ?: TransportStatus.IDLE,
                    detail = state.mesh.bluetoothState?.detail,
                    note = "Both phones must be paired in Android settings. A scan only sees a phone " +
                        "that is discoverable right now, so allow it on the phone you want to find.",
                    actionLabel = if (bluetoothEnabled) {
                        "Make this phone discoverable · 5 min"
                    } else {
                        "Turn Bluetooth on to make it discoverable"
                    },
                    actionEnabled = bluetoothEnabled,
                    onAction = askDiscoverable
                )
            }

            item {
                RadioCard(
                    icon = ResqIcons.WifiDirect,
                    title = "Wi-Fi Direct",
                    status = state.mesh.wifiState?.status ?: TransportStatus.IDLE,
                    detail = state.mesh.wifiState?.detail,
                    note = "No router and no pairing needed. ${state.wifiGroup}. " +
                        "State: ${wifiPhaseLabel(state.wifiPhase)}.",
                    actionLabel = if (state.wifiPhase == P2pPhase.DISCOVERING) {
                        "Searching…"
                    } else {
                        "Search again"
                    },
                    actionEnabled = state.wifiPhase != P2pPhase.CONNECTING &&
                        state.wifiPhase != P2pPhase.APPLICATION_HANDSHAKE &&
                        state.wifiPhase != P2pPhase.DISCOVERING,
                    onAction = { viewModel.refresh() }
                )
            }

            if (state.paired.isNotEmpty()) {
                item { SectionHeader("Paired phones · range not confirmed") }
                items(state.paired, key = { "paired-${it.id}" }) { device ->
                    DiscoveredCard(device, connecting = state.connectingId == device.id) {
                        viewModel.connect(device)
                    }
                }
            }

            val connected = state.nearby.filter { it.state == NearbyState.CONNECTED }
            val verified = state.nearby.filter { it.state == NearbyState.VERIFIED }
            val discovered = state.nearby.filter { it.state == NearbyState.DISCOVERED }
            val unavailable = state.nearby.filter { it.state == NearbyState.UNAVAILABLE }
            val known = state.nearby.filter { it.state == NearbyState.KNOWN }

            // 1. Linked and authenticated right now.
            item { SectionHeader("Connected now") }
            if (connected.isEmpty()) {
                item { HintCard("No open link", "A device appears here only while an authenticated, encrypted link is open.") }
            } else {
                items(connected, key = { "connected-${it.key}" }) { device ->
                    NearbyDeviceCard(
                        device = device,
                        label = "Connected",
                        accent = SafeGreen,
                        actionLabel = "Disconnect",
                        actionEnabled = true,
                        onAction = { viewModel.disconnectNearby(device) }
                    )
                }
            }

            // 2. Handshake verified earlier, link closed.
            if (verified.isNotEmpty()) {
                item { SectionHeader("Verified RESQNET devices") }
                items(verified, key = { "verified-${it.key}" }) { device ->
                    NearbyDeviceCard(
                        device = device,
                        label = "Verified · not connected",
                        accent = TransportBluetooth,
                        actionLabel = if (state.connectingId != null) "Connecting…" else "Connect",
                        actionEnabled = state.connectingId == null && device.connectTarget() != null,
                        onAction = { viewModel.connectNearby(device) }
                    )
                }
            }

            // 3. Found by a radio in this discovery session, not verified yet.
            item { SectionHeader("Discovered nearby") }
            if (discovered.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Devices,
                        "No device in range",
                        "Open RESQNET on another Android phone, keep both devices close and press " +
                            "Scan now. Bluetooth or Wi-Fi must be switched on. For Bluetooth, allow " +
                            "discoverable mode on the other phone. Scan results expire after 90 seconds."
                    )
                }
            } else {
                items(discovered, key = { "discovered-${it.key}" }) { device ->
                    NearbyDeviceCard(
                        device = device,
                        label = if (device.connectable) {
                            "Found · handshake not completed"
                        } else {
                            "Not a RESQNET device"
                        },
                        accent = InfoBlue,
                        actionLabel = if (state.connectingId != null) "Connecting…" else "Connect",
                        actionEnabled = state.connectingId == null && device.connectable &&
                            device.connectTarget() != null,
                        onAction = { viewModel.connectNearby(device) }
                    )
                }
            }

            // 4. Was found in this session but the scan result expired.
            if (unavailable.isNotEmpty()) {
                item { SectionHeader("Unavailable") }
                items(unavailable, key = { "unavailable-${it.key}" }) { device ->
                    NearbyDeviceCard(
                        device = device,
                        label = "No longer answering · press Scan now",
                        accent = WarningAmber,
                        actionLabel = "Scan again",
                        actionEnabled = true,
                        onAction = { viewModel.refresh() }
                    )
                }
            }

            // 5. From the local device directory: met before, not seen in this session.
            if (known.isNotEmpty()) {
                item { SectionHeader("Previously known") }
                items(known, key = { "known-${it.key}" }) { device ->
                    NearbyDeviceCard(
                        device = device,
                        label = "Last seen ${TimeUtil.relative(device.lastSeenAt)}",
                        accent = TextSecondary,
                        actionLabel = "Scan to reach",
                        actionEnabled = true,
                        onAction = { viewModel.refresh() }
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** One radio, its real status and the one action that makes it useful. */
@Composable
private fun RadioCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    status: TransportStatus,
    detail: String?,
    note: String,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit
) {
    ResqCard(accent = transportStatusColor(status)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = transportStatusColor(status),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    detail ?: transportStatusLabel(status),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            StatusPill(transportStatusLabel(status), transportStatusColor(status))
        }
        Spacer(Modifier.height(8.dp))
        Text(note, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Spacer(Modifier.height(10.dp))
        SecondaryAction(
            label = actionLabel,
            onClick = onAction,
            enabled = actionEnabled,
            color = transportStatusColor(status)
        )
    }
}

@Composable
private fun HintCard(title: String, message: String) {
    ResqCard {
        Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        Spacer(Modifier.height(4.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/**
 * One row of the classified device list. The label states the evidence in plain words, so the UI can
 * never claim a link or a verified peer that does not exist.
 */
@Composable
private fun NearbyDeviceCard(
    device: NearbyDevice,
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit
) {
    ResqCard(accent = accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .background(accent.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(ResqIcons.Devices, null, tint = accent, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    device.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            device.preferredTransport?.let { TransportBadge(it) }
        }
        device.addresses.firstOrNull()?.let { address ->
            Spacer(Modifier.height(8.dp))
            LabeledRow("Address", address)
        }
        device.deviceId?.let { id -> LabeledRow("Device id", id) }
        device.verifiedAt?.let { LabeledRow("Handshake verified", TimeUtil.relative(it)) }
        device.connectedAt?.let { LabeledRow("Linked since", TimeUtil.dateTime(it)) }
        Spacer(Modifier.height(10.dp))
        SecondaryAction(
            label = actionLabel,
            onClick = onAction,
            enabled = actionEnabled,
            color = accent
        )
    }
}

@Composable
private fun DiscoveredCard(device: DiscoveredDevice, connecting: Boolean, onConnect: () -> Unit) {
    ResqCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .background(InfoBlue.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(ResqIcons.Devices, null, tint = InfoBlue, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    device.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (device.connectable) {
                        device.address ?: device.detail ?: "Address hidden"
                    } else {
                        device.detail ?: "Not a RESQNET peer"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            TransportBadge(device.transport)
        }
        Spacer(Modifier.height(10.dp))
        if (device.isConnected) {
            StatusPill("Already linked", SafeGreen)
        } else if (!device.connectable) {
            StatusPill("Not supported", WarningAmber)
        } else {
            SecondaryAction(
                label = if (connecting) "Connecting…" else "Connect",
                onClick = onConnect,
                color = InfoBlue,
                enabled = !connecting
            )
        }
    }
}

@Composable
fun BluetoothScreen(viewModel: NetworkViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val status = state.mesh.bluetoothState?.status ?: TransportStatus.IDLE
    val bluetoothDevices = state.discovered.filter { it.transport == TransportType.BLUETOOTH }
    val missing = ResqPermissions.missingMeshPermissions(context)
    val requestPermissions = rememberPermissionRequest { granted -> if (granted) viewModel.refresh() }

    ResqPage(
        title = "Bluetooth",
        subtitle = "Classic RFCOMM links with authenticated, encrypted frames",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ResqCard(accent = transportStatusColor(status)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            ResqIcons.Bluetooth,
                            contentDescription = null,
                            tint = transportStatusColor(status),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Radio status",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                state.mesh.bluetoothState?.detail ?: transportStatusLabel(status),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        StatusPill(transportStatusLabel(status), transportStatusColor(status))
                    }
                }
            }

            if (state.mesh.bluetoothState?.supported == false) {
                item {
                    InfoBanner(
                        "This device reports no Bluetooth adapter. Use Wi-Fi Direct instead.",
                        BannerTone.DANGER
                    )
                }
            }

            if (missing.isNotEmpty()) {
                item {
                    InfoBanner(
                        "Bluetooth scanning and connecting need nearby-device permissions.",
                        BannerTone.DANGER,
                        actionLabel = "Grant",
                        onAction = { requestPermissions(missing) }
                    )
                }
            }

            item {
                InfoBanner(
                    "Devices must be paired at the OS level before RESQNET can open an RFCOMM socket. " +
                        "Pair them once in Android settings, then connect here.",
                    BannerTone.INFO
                )
            }

            item {
                InfoBanner(
                    "RESQNET needs Android on both phones. iPhones and iPads are shown as unsupported " +
                        "because iOS offers no Bluetooth Classic RFCOMM service that RESQNET can use. " +
                        "Headsets, speakers, keyboards and controllers are hidden: they can never join " +
                        "the mesh.",
                    BannerTone.INFO
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        "Search",
                        InfoBlue,
                        ResqIcons.Bluetooth,
                        Modifier.clickable { viewModel.refresh() }
                    )
                    StatusPill(
                        "Retry queue",
                        WarningAmber,
                        null,
                        Modifier.clickable { viewModel.retryQueue() }
                    )
                }
            }

            if (state.actionMessage != null) {
                item {
                    InfoBanner(
                        state.actionMessage!!,
                        BannerTone.INFO,
                        actionLabel = "Dismiss",
                        onAction = { viewModel.dismissMessage() }
                    )
                }
            }

            item { SectionHeader("Found in this scan") }
            if (bluetoothDevices.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Bluetooth,
                        "No Bluetooth device found",
                        "Pair the other phone in Android settings, open RESQNET on it and press Search. " +
                            "Found devices expire 90 seconds after the scan ends."
                    )
                }
            } else {
                items(bluetoothDevices, key = { it.id }) { device ->
                    DiscoveredCard(device, connecting = state.connectingId == device.id) { viewModel.connect(device) }
                }
            }

            // The bonded list is what Android remembers, not what is nearby. It is labelled as
            // such, and a Connect attempt is still only offered to a possible peer device.
            if (state.paired.isNotEmpty()) {
                item { SectionHeader("Paired phones · range not confirmed") }
                items(state.paired, key = { "paired-${it.id}" }) { device ->
                    DiscoveredCard(device, connecting = state.connectingId == device.id) {
                        viewModel.connect(device)
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun WifiDirectScreen(viewModel: NetworkViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val status = state.mesh.wifiState?.status ?: TransportStatus.IDLE
    val wifiDevices = state.discovered.filter { it.transport == TransportType.WIFI_DIRECT }
    val missing = ResqPermissions.missingMeshPermissions(context)
    val requestPermissions = rememberPermissionRequest { granted -> if (granted) viewModel.refresh() }

    ResqPage(
        title = "Wi-Fi Direct",
        subtitle = "Device-to-device TCP links without a router",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ResqCard(accent = transportStatusColor(status)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            ResqIcons.WifiDirect,
                            contentDescription = null,
                            tint = transportStatusColor(status),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Radio status", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                state.mesh.wifiState?.detail ?: transportStatusLabel(status),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        StatusPill(transportStatusLabel(status), transportStatusColor(status))
                    }
                    Spacer(Modifier.height(10.dp))
                    LabeledRow("Group", state.wifiGroup)
                    LabeledRow("Pending envelopes", "${state.mesh.pendingEnvelopes}")
                }
            }

            if (missing.isNotEmpty()) {
                item {
                    InfoBanner(
                        "Wi-Fi Direct needs nearby Wi-Fi device permissions (and location on newer Android).",
                        BannerTone.DANGER,
                        actionLabel = "Grant",
                        onAction = { requestPermissions(missing) }
                    )
                }
            }

            item {
                InfoBanner(
                    "Turning Wi-Fi Direct on can disconnect the phone from its current Wi-Fi network. " +
                        "RESQNET only enables it while you ask for a link.",
                    BannerTone.WARNING
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        "Search",
                        InfoBlue,
                        ResqIcons.WifiDirect,
                        Modifier.clickable { viewModel.refresh() }
                    )
                    StatusPill(
                        "Diagnostics",
                        TextSecondary,
                        ResqIcons.Shield,
                        Modifier.clickable { viewModel.refreshDiagnostics() }
                    )
                }
            }

            if (wifiDevices.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.WifiDirect,
                        "No Wi-Fi Direct peer found",
                        "Both phones must run RESQNET with Wi-Fi enabled. Keep them within a few metres."
                    )
                }
            } else {
                items(wifiDevices, key = { it.id }) { device ->
                    DiscoveredCard(device, connecting = state.connectingId == device.id) { viewModel.connect(device) }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun MeshStatusScreen(viewModel: NetworkViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val diagnostics = state.diagnostics

    ResqPage(
        title = "Mesh status",
        subtitle = "Routing, duplicate suppression and store-and-forward queue",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MeshModePill(state.mesh.mode)
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        if (state.mesh.running) "Service running" else "Service stopped",
                        if (state.mesh.running) SafeGreen else EmergencyRed
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        "PEERS",
                        "${state.mesh.connectedDeviceCount}",
                        if (state.mesh.connectedDeviceCount > 0) SafeGreen else TextMuted,
                        ResqIcons.Mesh,
                        Modifier.weight(1f)
                    )
                    MetricTile(
                        "QUEUED",
                        "${state.mesh.pendingEnvelopes}",
                        if (state.mesh.pendingEnvelopes > 0) WarningAmber else TextMuted,
                        null,
                        Modifier.weight(1f)
                    )
                    MetricTile(
                        "RECEIVED",
                        "${state.mesh.counters.received}",
                        InfoBlue,
                        null,
                        Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        "SENT",
                        "${state.mesh.counters.sent}",
                        SafeGreen,
                        null,
                        Modifier.weight(1f)
                    )
                    MetricTile(
                        "RELAYED",
                        "${state.mesh.counters.forwarded}",
                        InfoBlue,
                        null,
                        Modifier.weight(1f)
                    )
                    MetricTile(
                        "TRUSTED",
                        "${diagnostics?.pinnedPeers ?: 0}",
                        TextSecondary,
                        ResqIcons.Lock,
                        Modifier.weight(1f)
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("How routing works")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Every envelope is signed, encrypted per link and stored in the outbox before " +
                            "it is transmitted. It is relayed hop by hop with a TTL, loops are blocked " +
                            "by the recorded path, and duplicates are dropped using a persistent cache. " +
                            "A message is marked Delivered only when the recipient device returns a " +
                            "signed acknowledgement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    LabeledRow("Seen envelopes (disk)", "${diagnostics?.seenEnvelopes ?: 0}")
                    LabeledRow("Dedupe entries (memory)", "${diagnostics?.inMemoryDedupe ?: 0}")
                    LabeledRow("Last activity", state.mesh.counters.lastActivityAt.let {
                        if (it == 0L) "none yet" else TimeUtil.relative(it)
                    })
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        "Retry queue",
                        WarningAmber,
                        null,
                        Modifier.clickable { viewModel.retryQueue() }
                    )
                    StatusPill(
                        "Refresh",
                        InfoBlue,
                        null,
                        Modifier.clickable { viewModel.refreshDiagnostics() }
                    )
                    StatusPill(
                        "Clear dedupe",
                        EmergencyRed,
                        null,
                        Modifier.clickable { viewModel.clearDedupeCache() }
                    )
                }
            }

            if (state.actionMessage != null) {
                item {
                    InfoBanner(
                        state.actionMessage!!,
                        BannerTone.INFO,
                        actionLabel = "Dismiss",
                        onAction = { viewModel.dismissMessage() }
                    )
                }
            }

            item { SectionHeader("Network log") }

            if (state.events.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Shield,
                        "No network events",
                        "Link attempts, handshakes, relays and failures are recorded here."
                    )
                }
            } else {
                items(state.events, key = { it.id }) { event ->
                    ResqCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    event.type.replace('_', ' '),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                                Text(
                                    event.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                if (event.transport != null) {
                                    TransportBadge(
                                        if (event.transport == TransportType.BLUETOOTH.name) {
                                            TransportType.BLUETOOTH
                                        } else {
                                            TransportType.WIFI_DIRECT
                                        }
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    TimeUtil.clock(event.timestamp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
