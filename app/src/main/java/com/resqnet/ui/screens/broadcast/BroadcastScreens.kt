package com.resqnet.ui.screens.broadcast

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.model.BroadcastCategory
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.broadcastCategoryColor
import com.resqnet.ui.components.deliveryColor
import com.resqnet.ui.components.deliveryLabel
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber

@Composable
fun BroadcastScreen(viewModel: BroadcastViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    ResqPage(
        title = "Emergency broadcast",
        subtitle = "One message to every device in the mesh",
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
                    "Broadcasts are signed with your device key, relayed by every RESQNET device " +
                        "in range and expire automatically. Anyone can send one; the app does not " +
                        "verify that you are an official authority.",
                    BannerTone.WARNING
                )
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
                    SectionHeader("New broadcast")
                    Spacer(Modifier.height(8.dp))
                    Text("Category", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BroadcastCategory.entries.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { category ->
                                    SelectableChip(
                                        label = category.label,
                                        selected = state.category == category,
                                        onClick = { viewModel.selectCategory(category) },
                                        modifier = Modifier.weight(1f),
                                        accent = broadcastCategoryColor(category)
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    state.category?.let { category ->
                        Spacer(Modifier.height(6.dp))
                        Text(category.hint, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    }
                    Spacer(Modifier.height(12.dp))
                    ResqTextField(
                        value = state.content,
                        onValueChange = { viewModel.updateContent(it) },
                        label = "Message",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5,
                        placeholder = "What should people in the area know?"
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Valid for", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 3, 6).forEach { hours ->
                            SelectableChip(
                                label = "$hours h",
                                selected = state.validForHours == hours,
                                onClick = { viewModel.setValidForHours(hours) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    PrimaryAction(
                        label = if (state.publishing) "Publishing…" else "Broadcast to the mesh",
                        onClick = { viewModel.publish() },
                        enabled = !state.publishing && state.category != null && state.content.isNotBlank(),
                        color = WarningAmber,
                        icon = ResqIcons.Megaphone
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (state.connectedPeers > 0) {
                            "${state.connectedPeers} device(s) linked now; the rest receive it when they connect."
                        } else {
                            "No device is linked right now. The broadcast is stored and sent automatically."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }

            item { SectionHeader("Broadcasts on this device", actionLabel = "${state.broadcasts.size}") }

            if (state.broadcasts.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Megaphone,
                        "No broadcasts yet",
                        "Broadcast warnings you send and those relayed by other devices appear here."
                    )
                }
            } else {
                items(state.broadcasts, key = { it.id }) { broadcast ->
                    BroadcastCard(broadcast, onRetry = { viewModel.retry(broadcast) })
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun BroadcastCard(broadcast: BroadcastEntity, onRetry: () -> Unit) {
    val accent = broadcastCategoryColor(broadcast.category)
    val expired = broadcast.expiresAt <= System.currentTimeMillis()
    ResqCard(accent = if (expired) TextMuted else accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(accent.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(ResqIcons.Megaphone, null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    broadcast.category.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${if (broadcast.isMine) "You" else broadcast.senderName} · " +
                        TimeUtil.relative(broadcast.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            StatusPill(
                if (expired) "Expired" else broadcast.priority.label,
                if (expired) TextMuted else accent
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(broadcast.content, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Spacer(Modifier.height(8.dp))
        LabeledRow("Expires", TimeUtil.dateTime(broadcast.expiresAt), if (expired) EmergencyRed else TextSecondary)
        LabeledRow(
            "Delivery",
            deliveryLabel(broadcast.deliveryStatus),
            deliveryColor(broadcast.deliveryStatus)
        )
        if (broadcast.hopCount > 0) {
            LabeledRow("Relayed over", "${broadcast.hopCount} hop(s)", InfoBlue)
        }
        if (broadcast.isMine && !expired && broadcast.deliveryStatus != DeliveryStatus.DELIVERED) {
            Spacer(Modifier.height(8.dp))
            SecondaryAction(
                label = if (broadcast.deliveryStatus == DeliveryStatus.FAILED) {
                    "Retry failed delivery"
                } else {
                    "Retry delivery"
                },
                onClick = onRetry,
                color = InfoBlue
            )
        }
    }
}
