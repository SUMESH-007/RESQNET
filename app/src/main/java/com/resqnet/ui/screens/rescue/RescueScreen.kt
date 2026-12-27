package com.resqnet.ui.screens.rescue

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.RescueTrustLevel
import com.resqnet.data.model.SosStatus
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.deliveryColor
import com.resqnet.ui.components.deliveryLabel
import com.resqnet.ui.components.priorityColor
import com.resqnet.ui.components.sosStatusColor
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.MedicalPink
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber

@Composable
fun RescueScreen(viewModel: RescueViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var assignTarget by remember { mutableStateOf<SosAlertEntity?>(null) }
    var noteTarget by remember { mutableStateOf<SosAlertEntity?>(null) }

    ResqPage(
        title = "Rescue coordination",
        subtitle = "Acknowledge alerts, assign volunteers and share progress",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        "Role: ${state.myRole.label}",
                        if (state.canCoordinate) SafeGreen else TextMuted,
                        ResqIcons.Shield
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        "${state.openAlerts.size} open",
                        if (state.openAlerts.isEmpty()) TextMuted else EmergencyRed
                    )
                }
            }

            if (!state.canCoordinate) {
                item {
                    InfoBanner(
                        "Your local role is ${state.myRole.label}. You can follow alerts, but " +
                            "acknowledging and assigning requires the Rescue volunteer or " +
                            "Rescue coordinator role in your profile.",
                        BannerTone.WARNING
                    )
                }
            }

            item {
                InfoBanner(
                    "RESQNET is not connected to emergency services. Coordination here is only " +
                        "between devices in radio range and is limited to what the mesh can carry.",
                    BannerTone.INFO
                )
            }

            if (state.statusMessage != null) {
                item {
                    InfoBanner(
                        state.statusMessage!!,
                        if (state.statusIsError) BannerTone.DANGER else BannerTone.SUCCESS,
                        actionLabel = "Dismiss",
                        onAction = { viewModel.dismissMessage() }
                    )
                }
            }

            item {
                SectionHeader("Coordinator trust (prototype)")
            }

            item {
                InfoBanner(
                    "RESQNET has no authority infrastructure. A trust record is created on this " +
                        "device only after you compare the coordinator's key fingerprint out of " +
                        "band. Rescue updates from a device without a record are ignored here.",
                    BannerTone.WARNING
                )
            }

            if (state.candidates.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Shield,
                        "No volunteer or coordinator seen yet",
                        "Link to a device whose profile role is Rescue volunteer or Rescue " +
                            "coordinator to review and trust its key."
                    )
                }
            } else {
                items(state.candidates, key = { "trust-" + it.deviceId }) { candidate ->
                    ResqCard(
                        accent = if (candidate.trustLevel == RescueTrustLevel.TRUSTED) SafeGreen
                        else TextMuted
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    candidate.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                                Text(
                                    "${candidate.role.label} · key ${candidate.fingerprint}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                                Text(
                                    if (candidate.connected) "Linked now" else "Last seen earlier · offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            StatusPill(
                                candidate.trustLevel.label,
                                when (candidate.trustLevel) {
                                    RescueTrustLevel.TRUSTED -> SafeGreen
                                    RescueTrustLevel.REVOKED -> EmergencyRed
                                    RescueTrustLevel.UNVERIFIED -> WarningAmber
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        SecondaryAction(
                            label = when (candidate.trustLevel) {
                                RescueTrustLevel.TRUSTED -> "Revoke trust"
                                RescueTrustLevel.REVOKED -> "Trust this key again"
                                RescueTrustLevel.UNVERIFIED -> "Trust this key"
                            },
                            onClick = {
                                if (candidate.trustLevel == RescueTrustLevel.TRUSTED) {
                                    viewModel.revoke(candidate.deviceId, candidate.displayName)
                                } else {
                                    viewModel.trust(candidate)
                                }
                            },
                            color = if (candidate.trustLevel == RescueTrustLevel.TRUSTED) {
                                EmergencyRed
                            } else {
                                SafeGreen
                            }
                        )
                    }
                }
            }

            item {
                SectionHeader(
                    title = "Open alerts",
                    actionLabel = "Retry links",
                    onAction = { viewModel.refreshLinks() }
                )
            }

            if (state.openAlerts.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Rescue,
                        "No open alerts",
                        "Alerts received over Bluetooth or Wi-Fi Direct appear here, together with " +
                            "your own unclosed SOS."
                    )
                }
            } else {
                items(state.openAlerts, key = { it.id }) { alert ->
                    RescueAlertCard(
                        alert = alert,
                        assignmentLabel = state.assignmentFor(alert.id)?.let {
                            "${it.assignedToName} · ${it.status.label}"
                        },
                        canAct = state.canCoordinate,
                        canAssign = state.canAssign,
                        busy = state.busyAlertId == alert.id,
                        onAcknowledge = { viewModel.acknowledge(alert) },
                        onAssign = { assignTarget = alert },
                        onStatus = { status -> viewModel.updateStatus(alert, status) },
                        onNote = { noteTarget = alert }
                    )
                }
            }

            val closed = state.alerts.filter { it.status.isFinal }
            if (closed.isNotEmpty()) {
                item { SectionHeader("Closed") }
                items(closed, key = { it.id }) { alert ->
                    ResqCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .background(SurfaceAlt, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(ResqIcons.Rescue, null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${alert.category.label} · ${alert.senderName}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    TimeUtil.relative(alert.updatedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            StatusPill(alert.status.label, sosStatusColor(alert.status))
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    assignTarget?.let { alert ->
        AssignDialog(
            alert = alert,
            candidates = state.candidates,
            onDismiss = { assignTarget = null },
            onSelect = { candidate ->
                assignTarget = null
                viewModel.assign(alert, candidate)
            }
        )
    }

    noteTarget?.let { alert ->
        NoteDialog(
            alert = alert,
            onDismiss = { noteTarget = null },
            onSave = { note ->
                noteTarget = null
                viewModel.addNote(alert, note)
            }
        )
    }
}

@Composable
private fun RescueAlertCard(
    alert: SosAlertEntity,
    assignmentLabel: String?,
    canAct: Boolean,
    canAssign: Boolean,
    busy: Boolean,
    onAcknowledge: () -> Unit,
    onAssign: () -> Unit,
    onStatus: (SosStatus) -> Unit,
    onNote: () -> Unit
) {
    ResqCard(accent = priorityColor(alert.priority)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .background(priorityColor(alert.priority).copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(ResqIcons.Sos, null, tint = priorityColor(alert.priority), modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    alert.category.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${if (alert.isMine) "You" else alert.senderName} · ${alert.senderRole.label} · " +
                        TimeUtil.relative(alert.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(alert.status.label, sosStatusColor(alert.status))
                Spacer(Modifier.height(4.dp))
                Text(
                    "${alert.priority.label} priority",
                    style = MaterialTheme.typography.labelSmall,
                    color = priorityColor(alert.priority)
                )
            }
        }

        if (alert.description.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                alert.description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        Spacer(Modifier.height(10.dp))
        LabeledRow(
            "Location",
            Formatters.coordinates(alert.latitude, alert.longitude) +
                if (alert.locationIsStale) " (last known)" else ""
        )
        LabeledRow("Accuracy", Formatters.accuracy(alert.locationAccuracyMeters))
        LabeledRow(
            "Transport status",
            deliveryLabel(alert.deliveryStatus),
            deliveryColor(alert.deliveryStatus)
        )
        LabeledRow("Hops", "${alert.hopCount}")
        if (assignmentLabel != null) {
            LabeledRow("Assignment", assignmentLabel, InfoBlue)
        }
        if (!alert.notes.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceAlt,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Note: ${alert.notes}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (!canAct) {
            Text(
                "Read-only for your role. Switch to a rescue role in your profile to respond.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        } else {
            if (alert.status == SosStatus.NEW) {
                SecondaryAction(
                    label = if (busy) "Working…" else "Acknowledge alert",
                    onClick = onAcknowledge,
                    color = WarningAmber,
                    enabled = !busy
                )
                Spacer(Modifier.height(8.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canAssign) {
                    StatusPill(
                        if (busy) "Assigning…" else "Assign",
                        InfoBlue,
                        ResqIcons.Rescue,
                        Modifier.clickable(enabled = !busy) { onAssign() }
                    )
                }
                StatusPill(
                    "Add note",
                    TextSecondary,
                    null,
                    Modifier.clickable(enabled = !busy) { onNote() }
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "Update status",
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(SosStatus.RESCUING, SosStatus.RESCUED, SosStatus.CLOSED).forEach { status ->
                    SelectableChip(
                        label = status.label,
                        selected = alert.status == status,
                        onClick = { onStatus(status) },
                        modifier = Modifier.weight(1f),
                        accent = when (status) {
                            SosStatus.RESCUED -> SafeGreen
                            SosStatus.CLOSED -> TextSecondary
                            else -> MedicalPink
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AssignDialog(
    alert: SosAlertEntity,
    candidates: List<RescueCandidate>,
    onDismiss: () -> Unit,
    onSelect: (RescueCandidate) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceAlt,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Assign rescue", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text(
                    "${alert.category.label} reported by ${alert.senderName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Spacer(Modifier.height(10.dp))
                if (candidates.isEmpty()) {
                    Text(
                        "No volunteer or coordinator device is known yet. A device appears here " +
                            "after it has connected to this phone at least once.",
                        style = MaterialTheme.typography.bodySmall,
                        color = WarningAmber
                    )
                } else {
                    candidates.forEach { candidate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(candidate) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    candidate.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    "${candidate.role.label} · " +
                                        if (candidate.connected) "linked now" else "not linked",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (candidate.connected) SafeGreen else TextMuted
                                )
                            }
                            Icon(
                                ResqIcons.Rescue,
                                contentDescription = null,
                                tint = InfoBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = TextSecondary) }
        }
    )
}

@Composable
private fun NoteDialog(
    alert: SosAlertEntity,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var note by remember(alert.id) { mutableStateOf(alert.notes ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceAlt,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Rescue note", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text(
                    "Saved on this device and sent to the reporting device over the mesh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Spacer(Modifier.height(10.dp))
                ResqTextField(
                    value = note,
                    onValueChange = { note = it.take(300) },
                    label = "Note",
                    singleLine = false,
                    minLines = 3,
                    maxLines = 5
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(note) }, enabled = note.isNotBlank()) {
                Text("Save", color = SafeGreen)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        }
    )
}
