package com.resqnet.ui.screens.safety

import androidx.compose.foundation.background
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.data.model.SafetyStatus
import com.resqnet.permissions.ResqPermissions
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.safetyColor
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.permissions.rememberLocationPermissionRequest
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary

@Composable
fun SafetyScreen(viewModel: SafetyViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val hasLocation = ResqPermissions.hasLocationPermission(context)
    val requestLocation = rememberLocationPermissionRequest { granted -> if (granted) viewModel.refreshLocation() }

    ResqPage(
        title = "Safety status",
        subtitle = "Let nearby rescuers know whether you are safe",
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
                    StatusPill(
                        state.myStatus?.label ?: "Not shared",
                        state.myStatus?.let { safetyColor(it) } ?: TextMuted,
                        ResqIcons.Shield
                    )
                    Spacer(Modifier.width(8.dp))
                    if (state.myUpdatedAt > 0) {
                        StatusPill("Updated ${TimeUtil.relative(state.myUpdatedAt)}", TextSecondary)
                    }
                }
            }

            if (state.message != null) {
                item {
                    InfoBanner(
                        state.message!!,
                        if (state.messageIsError) BannerTone.DANGER else BannerTone.SUCCESS,
                        actionLabel = "Dismiss",
                        onAction = { viewModel.dismissMessage() }
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("Your status")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "This is shared with every RESQNET device in range and relayed through the " +
                            "mesh. It is not sent to any emergency service.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SafetyStatus.entries.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { status ->
                                    SelectableChip(
                                        label = status.label,
                                        selected = state.myStatus == status,
                                        onClick = { viewModel.publish(status) },
                                        modifier = Modifier.weight(1f),
                                        accent = safetyColor(status)
                                    )
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    ResqTextField(
                        value = state.myNote,
                        onValueChange = { viewModel.updateNote(it) },
                        label = "Note for rescuers (optional)",
                        singleLine = false,
                        minLines = 2,
                        maxLines = 3,
                        placeholder = "e.g. trapped on the 2nd floor, need water"
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Attach my coordinates",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            Text(
                                if (hasLocation) {
                                    state.location?.let {
                                        "${Formatters.coordinatesShort(it.latitude, it.longitude)} · " +
                                            Formatters.accuracy(it.accuracyMeters)
                                    } ?: (state.locationMessage ?: "Waiting for a GPS fix")
                                } else {
                                    "Location permission not granted"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = state.shareLocation,
                            onCheckedChange = { enabled ->
                                if (enabled && !hasLocation) {
                                    requestLocation(ResqPermissions.locationPermissions())
                                } else {
                                    viewModel.setShareLocation(enabled)
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    PrimaryAction(
                        label = if (state.publishing) "Publishing…" else "Publish current status",
                        onClick = { viewModel.publish(state.myStatus ?: SafetyStatus.SAFE) },
                        enabled = !state.publishing,
                        icon = ResqIcons.Mesh
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("${state.safeCount} safe", SafeGreen)
                    StatusPill("${state.needHelpCount} need help", com.resqnet.ui.theme.EmergencyRed)
                }
            }

            item { SectionHeader("Statuses from nearby devices") }

            if (state.peers.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Rescue,
                        "No status received yet",
                        "When another RESQNET device publishes its safety status, it appears here."
                    )
                }
            } else {
                items(state.peers, key = { it.deviceId }) { peer ->
                    ResqCard(accent = safetyColor(peer.status)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .background(safetyColor(peer.status).copy(alpha = 0.15f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    ResqIcons.Rescue,
                                    contentDescription = null,
                                    tint = safetyColor(peer.status),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    peer.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${peer.role.label} · ${TimeUtil.relative(peer.updatedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                            StatusPill(peer.status.label, safetyColor(peer.status))
                        }
                        if (!peer.note.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                peer.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        if (peer.latitude != null && peer.longitude != null) {
                            Spacer(Modifier.height(6.dp))
                            LabeledRow(
                                "Last shared position",
                                Formatters.coordinatesShort(peer.latitude, peer.longitude)
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
