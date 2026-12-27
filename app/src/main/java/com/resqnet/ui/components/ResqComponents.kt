package com.resqnet.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.resqnet.data.model.BroadcastCategory
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MeshMode
import com.resqnet.data.model.Priority
import com.resqnet.data.model.SafetyStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import com.resqnet.data.model.TransportType
import com.resqnet.data.model.UserRole
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.MedicalPink
import com.resqnet.ui.theme.OnAccent
import com.resqnet.ui.theme.CardOutline
import com.resqnet.ui.theme.CardSurface
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.TransportBluetooth
import com.resqnet.ui.theme.TransportWifi
import com.resqnet.ui.theme.WarningAmber

@Composable
fun ResqBackdrop(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color.White, Color.White, Color(0xFFFAFBFC))
                )
            ),
        content = content
    )
}

@Composable
fun ResqPage(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    ResqBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(SurfaceAlt, CircleShape)
                            // The glyph alone is not announced, so the control carries a label and
                            // keeps a 44dp touch target.
                            .clickable(onClickLabel = "Back") { onBack() }
                            .semantics { contentDescription = "Back" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("‹", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                actions()
            }
            // Every full-screen page ends above the system navigation bar. Edge-to-edge drawing
            // would otherwise let bottom actions sit under the gesture pill or the 3-button bar.
            Box(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                content = content
            )
        }
    }
}

@Composable
fun ResqCard(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = RoundedCornerShape(20.dp),
        color = CardSurface,
        border = BorderStroke(
            1.dp,
            accent?.copy(alpha = 0.55f) ?: CardOutline.copy(alpha = 0.7f)
        )
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = InfoBlue,
                modifier = Modifier.clickable { onAction() }
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    color: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(5.dp))
            } else {
                Box(
                    Modifier
                        .size(7.dp)
                        .background(color, CircleShape)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

@Composable
fun MetricTile(
    label: String,
    value: String,
    accent: Color = SafeGreen,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, CardOutline.copy(alpha = 0.65f))
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        }
    }
}

@Composable
fun ActionTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        modifier = modifier.clickable(enabled = enabled) { onClick() },
        shape = RoundedCornerShape(18.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, CardOutline.copy(alpha = 0.65f))
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .background(accent.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) TextPrimary else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(52.dp)
                .background(SurfaceAlt, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}

enum class BannerTone { INFO, WARNING, DANGER, SUCCESS }

@Composable
fun InfoBanner(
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
        shape = RoundedCornerShape(16.dp),
        color = color.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(color, CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction, colors = ButtonDefaults.textButtonColors(contentColor = color)) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun LabeledRow(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, color = valueColor)
    }
}

@Composable
fun PrimaryAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = SafeGreen,
    icon: ImageVector? = null,
    contentColor: Color = OnAccent
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp),
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = contentColor,
            disabledContainerColor = color.copy(alpha = 0.25f),
            disabledContentColor = TextMuted
        )
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SecondaryAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = TextSecondary,
    icon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, CardOutline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
fun ToggleRow(
    label: String,
    description: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String = "Confirm",
    dismissLabel: String = "Cancel",
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (danger) EmergencyRed else SafeGreen)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismissLabel, color = TextSecondary) }
        }
    )
}

@Composable
fun TransportBadge(transport: TransportType, modifier: Modifier = Modifier) {
    val (label, color, icon) = when (transport) {
        TransportType.BLUETOOTH -> Triple("Bluetooth", TransportBluetooth, ResqIcons.Bluetooth)
        TransportType.WIFI_DIRECT -> Triple("Wi-Fi Direct", TransportWifi, ResqIcons.WifiDirect)
    }
    StatusPill(label, color, icon, modifier)
}

@Composable
fun MeshModePill(mode: MeshMode, modifier: Modifier = Modifier) {
    val (label, color) = when (mode) {
        MeshMode.OPERATIONAL -> "Mesh operational" to SafeGreen
        MeshMode.SEARCHING -> "Searching" to WarningAmber
        MeshMode.READY -> "Ready · no peers" to InfoBlue
        MeshMode.PERMISSION_REQUIRED -> "Permissions needed" to EmergencyRed
        MeshMode.DEGRADED -> "Radio unavailable" to EmergencyRed
        MeshMode.STOPPED -> "Mesh stopped" to TextMuted
    }
    StatusPill(label, color, ResqIcons.Mesh, modifier)
}

fun priorityColor(priority: Priority): Color = when (priority) {
    Priority.CRITICAL -> EmergencyRed
    Priority.HIGH -> WarningAmber
    Priority.MEDIUM -> InfoBlue
    Priority.LOW -> TextSecondary
}

fun sosStatusColor(status: SosStatus): Color = when (status) {
    SosStatus.NEW -> EmergencyRed
    SosStatus.ACKNOWLEDGED -> WarningAmber
    SosStatus.RESCUE_ASSIGNED -> InfoBlue
    SosStatus.RESCUING -> MedicalPink
    SosStatus.RESCUED -> SafeGreen
    SosStatus.CLOSED -> TextSecondary
    SosStatus.CANCELLED -> TextMuted
}

fun safetyColor(status: SafetyStatus): Color = when (status) {
    SafetyStatus.SAFE -> SafeGreen
    SafetyStatus.NEED_HELP -> WarningAmber
    SafetyStatus.INJURED -> MedicalPink
    SafetyStatus.TRAPPED -> EmergencyRed
    SafetyStatus.MISSING -> EmergencyRed
}

fun deliveryColor(status: DeliveryStatus): Color = when (status) {
    DeliveryStatus.DELIVERED -> SafeGreen
    DeliveryStatus.RECEIVED -> InfoBlue
    DeliveryStatus.SENT, DeliveryStatus.FORWARDED -> WarningAmber
    DeliveryStatus.QUEUED -> TextMuted
    DeliveryStatus.FAILED -> EmergencyRed
}

/**
 * SOS delivery wording for the reporter.
 *
 * "Delivered" is only ever used for [DeliveryStatus.DELIVERED], which the mesh sets after an
 * authenticated acknowledgement arrives. Handing the envelope to a peer is "Sent", and anything
 * still waiting in the outbox is "Pending".
 */
fun sosDeliveryLabel(status: DeliveryStatus): String = when (status) {
    DeliveryStatus.QUEUED -> "Pending in the outbox"
    DeliveryStatus.SENT -> "Sent · awaiting acknowledgement"
    DeliveryStatus.FORWARDED -> "Relayed by a peer"
    DeliveryStatus.DELIVERED -> "Delivered · acknowledged"
    DeliveryStatus.RECEIVED -> "Received"
    DeliveryStatus.FAILED -> "Failed · not delivered"
}

fun sosDeliveryColor(status: DeliveryStatus): Color = when (status) {
    DeliveryStatus.DELIVERED -> SafeGreen
    DeliveryStatus.SENT, DeliveryStatus.FORWARDED -> InfoBlue
    DeliveryStatus.QUEUED -> WarningAmber
    DeliveryStatus.FAILED -> EmergencyRed
    DeliveryStatus.RECEIVED -> SafeGreen
}

fun deliveryLabel(status: DeliveryStatus): String = when (status) {
    DeliveryStatus.QUEUED -> "Queued"
    DeliveryStatus.SENT -> "Handed to peer"
    DeliveryStatus.FORWARDED -> "Relayed"
    DeliveryStatus.DELIVERED -> "Delivered"
    DeliveryStatus.RECEIVED -> "Received"
    DeliveryStatus.FAILED -> "Failed"
}

/**
 * Chat delivery wording that names the real next step. "Waiting for connection" is used when no
 * peer is linked; "Delivered" is only used after the receiver's signed acknowledgement.
 */
fun chatDeliveryLabel(status: DeliveryStatus, peerConnected: Boolean): String = when (status) {
    DeliveryStatus.QUEUED -> if (peerConnected) "Queued · sending" else "Waiting for connection"
    DeliveryStatus.SENT -> "Sent — awaiting acknowledgement"
    DeliveryStatus.FORWARDED -> "Relayed — awaiting acknowledgement"
    DeliveryStatus.DELIVERED -> "Delivered — acknowledged"
    DeliveryStatus.RECEIVED -> "Received"
    DeliveryStatus.FAILED -> "Failed · not delivered"
}

fun roleLabel(role: UserRole): String = role.label

fun sosCategoryColor(category: SosCategory): Color = priorityColor(category.priority)

fun broadcastCategoryColor(category: BroadcastCategory): Color = priorityColor(category.priority)

fun transportStatusLabel(status: com.resqnet.data.model.TransportStatus): String = when (status) {
    com.resqnet.data.model.TransportStatus.UNSUPPORTED -> "Unsupported"
    com.resqnet.data.model.TransportStatus.DISABLED -> "Disabled"
    com.resqnet.data.model.TransportStatus.PERMISSION_REQUIRED -> "Permission needed"
    com.resqnet.data.model.TransportStatus.IDLE -> "Ready"
    com.resqnet.data.model.TransportStatus.SCANNING -> "Scanning"
    com.resqnet.data.model.TransportStatus.CONNECTING -> "Connecting"
    com.resqnet.data.model.TransportStatus.CONNECTED -> "Connected"
    com.resqnet.data.model.TransportStatus.ERROR -> "Error"
}

fun transportStatusColor(status: com.resqnet.data.model.TransportStatus): Color = when (status) {
    com.resqnet.data.model.TransportStatus.CONNECTED -> SafeGreen
    com.resqnet.data.model.TransportStatus.SCANNING,
    com.resqnet.data.model.TransportStatus.CONNECTING -> WarningAmber
    com.resqnet.data.model.TransportStatus.PERMISSION_REQUIRED,
    com.resqnet.data.model.TransportStatus.ERROR -> EmergencyRed
    com.resqnet.data.model.TransportStatus.DISABLED,
    com.resqnet.data.model.TransportStatus.UNSUPPORTED -> TextMuted
    com.resqnet.data.model.TransportStatus.IDLE -> InfoBlue
}
