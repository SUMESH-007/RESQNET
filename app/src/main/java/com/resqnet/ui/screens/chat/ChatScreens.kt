package com.resqnet.ui.screens.chat

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.location.AccuracyBand
import com.resqnet.location.GeoMath
import com.resqnet.location.LocationSource
import com.resqnet.location.LocationTarget
import com.resqnet.location.MapOverlayMath
import com.resqnet.map.offline.MapAvailability
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.CompactNotice
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.MapPreviewMarker
import com.resqnet.ui.components.OfflineMapThumbnail
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.chatDeliveryLabel
import com.resqnet.ui.components.deliveryColor
import com.resqnet.ui.components.freshnessColor
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.permissions.rememberLocationPermissionRequest
import com.resqnet.ui.theme.CardSurface
import com.resqnet.ui.theme.CardOutline
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.OnAccent
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber

@Composable
fun ConversationsScreen(
    viewModel: ConversationsViewModel,
    onBack: (() -> Unit)? = null,
    onOpenChat: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    ResqPage(
        title = "Offline chat",
        subtitle = "Messages are forwarded device to device, no internet required",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val loadError = state.loadError
            if (loadError != null) {
                item {
                    InfoBanner(loadError, BannerTone.DANGER)
                }
            }

            item {
                ResqCard(accent = InfoBlue, onClick = { onOpenChat(ChatConversationRules.BROADCAST_KEY) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .background(InfoBlue.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(ResqIcons.Megaphone, null, tint = InfoBlue, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Broadcast message", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                "Send to every participating device",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        Text("›", style = MaterialTheme.typography.headlineSmall, color = TextMuted)
                    }
                }
            }

            if (state.peers.isNotEmpty()) {
                item {
                    Text(
                        "Connected devices",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                }
                items(state.peers.distinctBy { it.peerId }) { peer ->
                    ResqCard(onClick = { onOpenChat(peer.peerId) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(peer.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Spacer(Modifier.width(8.dp))
                            StatusPill("Direct", SafeGreen)
                            Spacer(Modifier.weight(1f))
                            Text(peer.transport.label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                }
            }

            val offlineKnown = state.knownDevices.filter { device ->
                state.peers.none { it.peerId == device.deviceId }
            }
            if (offlineKnown.isNotEmpty()) {
                item {
                    Text(
                        "Known devices · offline",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                }
                items(offlineKnown, key = { it.deviceId }) { device ->
                    ResqCard(onClick = { onOpenChat(device.deviceId) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .background(SurfaceAlt, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    ResqIcons.Devices,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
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
                                    "${device.role.label} · last seen ${TimeUtil.relative(device.lastSeenAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                            StatusPill("Offline", WarningAmber)
                        }
                    }
                }
            }

            item {
                Text("Conversations", style = MaterialTheme.typography.labelMedium, color = TextMuted)
            }

            if (state.conversations.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Chat,
                        "No conversations yet",
                        "Connect to a nearby RESQNET device, then start a chat. Messages are stored " +
                            "on this device and forwarded through any participant in range."
                    )
                }
            } else {
                items(state.conversations, key = { it.peerId }) { conversation ->
                    ResqCard(onClick = { onOpenChat(conversation.peerId) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .background(
                                        if (conversation.isBroadcast) InfoBlue.copy(alpha = 0.15f)
                                        else SafeGreen.copy(alpha = 0.15f),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (conversation.isBroadcast) ResqIcons.Megaphone else ResqIcons.Chat,
                                    contentDescription = null,
                                    tint = if (conversation.isBroadcast) InfoBlue else SafeGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    conversation.peerName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    conversation.lastBody,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    TimeUtil.clock(conversation.lastAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                                if (conversation.pending > 0) {
                                    Text(
                                        "${conversation.pending} queued",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = WarningAmber
                                    )
                                }
                                if (conversation.failed > 0) {
                                    Text(
                                        "${conversation.failed} failed",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmergencyRed
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onBack: () -> Unit,
    onOpenLocation: (LocationTarget) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Drafts and the attachment sheet survive configuration changes and screen recreation.
    var draft by rememberSaveable { mutableStateOf("") }
    var showAttachmentSheet by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val requestLocationPermission = rememberLocationPermissionRequest { granted ->
        if (granted) viewModel.retryShareLocation()
    }

    // The index is clamped and guarded: a list that shrinks between a state change and the scroll
    // must not throw inside the composition.
    val messages = remember(state.messages) {
        ChatResilienceRules.uniqueMessages(state.messages)
    }

    // The target is clamped to the list that is actually laid out. Cancellation is rethrown so the
    // effect still ends normally when the screen leaves composition or the list changes.
    LaunchedEffect(messages.size) {
        val lastIndex = ChatResilienceRules.scrollTarget(messages.size)
        if (lastIndex >= 0) {
            try {
                listState.animateScrollToItem(lastIndex)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                android.util.Log.w("ChatScreen", "Auto-scroll skipped: ${error.javaClass.simpleName}")
            }
        }
    }

    ResqPage(
        title = state.peerName,
        subtitle = when {
            state.isBroadcast -> "Broadcast to every participating device"
            state.peerConnected -> "Linked · encrypted link active"
            else -> "Not connected · messages will be queued and forwarded"
        },
        onBack = onBack
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            val error = state.error
            if (error != null) {
                Box(Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
                    if (state.retryLoadAvailable) {
                        InfoBanner(
                            text = error,
                            tone = BannerTone.DANGER,
                            actionLabel = "Retry",
                            onAction = { viewModel.retryLoad() }
                        )
                    } else {
                        InfoBanner(
                            text = error,
                            tone = BannerTone.DANGER,
                            actionLabel = "Dismiss",
                            onAction = { viewModel.clearError() }
                        )
                    }
                }
            }

            // A conversation whose peer is neither linked nor in the local directory still opens,
            // but it says so instead of looking like a working chat with a silent recipient.
            if (!state.peerKnown && state.messages.isEmpty()) {
                Box(Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
                    InfoBanner(
                        "This device is not in the local directory right now. Messages you send stay " +
                            "queued on this phone until it returns.",
                        BannerTone.INFO
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        EmptyState(
                            ResqIcons.Chat,
                            "No messages yet",
                            "Type a message below. It is stored locally first, then handed to a peer " +
                                "when one is reachable."
                        )
                    }
                }
                items(messages, key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        myLocation = state.myLocation,
                        peerConnected = state.peerConnected,
                        mapAvailability = state.messageMapAvailability[message.id],
                        onRetry = { viewModel.retry(message.id) },
                        onOpenLocation = onOpenLocation
                    )
                }
                item { Spacer(Modifier.height(6.dp)) }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(SurfaceAlt, RoundedCornerShape(16.dp))
                        .clickable(enabled = !state.sending, onClickLabel = "Attachment") {
                            showAttachmentSheet = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "+",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                }
                Spacer(Modifier.width(8.dp))
                ResqTextField(
                    value = draft,
                    onValueChange = { draft = it.take(2000) },
                    label = "Message",
                    placeholder = "Type an offline message",
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val canSend = draft.isNotBlank() && !state.sending
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .background(
                            if (canSend) SafeGreen else SurfaceAlt,
                            RoundedCornerShape(16.dp)
                        )
                        .clickable(enabled = canSend) {
                            val text = draft
                            draft = ""
                            keyboard?.hide()
                            viewModel.send(text) { }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        ResqIcons.Chat,
                        contentDescription = "Send message",
                        tint = if (canSend) OnAccent else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (state.isBroadcast) "Recipients: all participating devices" else "Recipient: ${state.peerName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    modifier = Modifier.weight(1f)
                )
                if (!state.shareLocation) {
                    Text(
                        "Location sharing off",
                        style = MaterialTheme.typography.labelSmall,
                        color = WarningAmber
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    "Retry queue",
                    style = MaterialTheme.typography.labelMedium,
                    color = InfoBlue,
                    modifier = Modifier
                        .clickable { viewModel.retryAll() }
                        .padding(4.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showAttachmentSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachmentSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.White
        ) {
            AttachmentSheetContent(
                shareLocationEnabled = state.shareLocation,
                onShareLocation = {
                    showAttachmentSheet = false
                    viewModel.openShareLocation(draft)
                }
            )
        }
    }

    val share = state.shareFlow
    if (share.phase != LocationSharePhase.CLOSED) {
        ModalBottomSheet(
            onDismissRequest = {
                if (share.phase != LocationSharePhase.SENDING) viewModel.dismissShareLocation()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.White
        ) {
            ShareLocationSheetContent(
                share = share,
                availability = state.shareMapAvailability,
                permissionGranted = state.locationPermissionGranted,
                locationEnabled = state.locationEnabled,
                onCancel = { viewModel.dismissShareLocation() },
                onRetry = { viewModel.retryShareLocation() },
                onConfirm = {
                    keyboard?.hide()
                    viewModel.confirmShareLocation { draft = "" }
                },
                onGrantPermission = {
                    requestLocationPermission(com.resqnet.permissions.ResqPermissions.locationPermissions())
                }
            )
        }
    }
}

/** Clean attachment menu. Share Location opens the preview flow; it never sends immediately. */
@Composable
private fun AttachmentSheetContent(
    shareLocationEnabled: Boolean,
    onShareLocation: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(bottom = 18.dp)
    ) {
        Text("Add attachment", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Text(
            "Choose what to share in this chat",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted
        )
        Spacer(Modifier.height(12.dp))
        if (!shareLocationEnabled) {
            CompactNotice(
                "Location sharing is turned off in Settings. You can turn it on there first.",
                BannerTone.WARNING
            )
            Spacer(Modifier.height(10.dp))
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, CardOutline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Share Location") { onShareLocation() }
        ) {
            Row(
                Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .background(SafeGreen.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = SafeGreen,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Share Location", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        "Get your position, preview it, then choose to send",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
                Text("›", style = MaterialTheme.typography.headlineSmall, color = TextMuted)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "No other attachment types are available in this build.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

/** STEP 2-4 of the share-location flow: acquiring, preview, sending and failure states. */
@Composable
private fun ShareLocationSheetContent(
    share: LocationShareUi,
    availability: MapAvailability?,
    permissionGranted: Boolean,
    locationEnabled: Boolean,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onConfirm: () -> Unit,
    onGrantPermission: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(bottom = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Share location",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            when (share.phase) {
                LocationSharePhase.ACQUIRING -> StatusPill("Getting location", InfoBlue)
                LocationSharePhase.PREVIEW -> StatusPill("Preview", SafeGreen)
                LocationSharePhase.SENDING -> StatusPill("Sending", InfoBlue)
                LocationSharePhase.FAILED -> StatusPill("Not sent", EmergencyRed)
                LocationSharePhase.CLOSED -> Unit
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            "Nothing is sent until you tap Send Location.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted
        )
        Spacer(Modifier.height(12.dp))

        when (share.phase) {
            LocationSharePhase.ACQUIRING -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(30.dp),
                        strokeWidth = 3.dp,
                        color = InfoBlue
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Getting your location…",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Waiting for a real GPS or network fix (up to 10 seconds). No message is sent yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                LabeledRow(
                    "GPS services",
                    if (locationEnabled) "On" else "Off",
                    if (locationEnabled) TextPrimary else WarningAmber
                )
                LabeledRow(
                    "Location permission",
                    if (permissionGranted) "Granted" else "Not granted",
                    if (permissionGranted) TextPrimary else WarningAmber
                )
                if (share.note.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    LabeledRow("Note", share.note)
                }
                Spacer(Modifier.height(8.dp))
                SecondaryAction(label = "Cancel", onClick = onCancel)
            }

            LocationSharePhase.PREVIEW -> {
                val fix = share.snapshot
                if (fix != null) {
                    OfflineMapThumbnail(
                        availability = availability,
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        marker = MapPreviewMarker.ME,
                        accuracyMeters = fix.accuracyMeters,
                        headingDegrees = fix.headingDegrees,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(168.dp),
                        fallbackTitle = "Offline map not available for this area",
                        fallbackMessage = "You can still share these exact coordinates."
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Your current location",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    if (share.note.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            share.note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Latitude", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                String.format(java.util.Locale.US, "%.6f", fix.latitude),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = FontFamily.Monospace,
                                color = TextPrimary
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Longitude", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                String.format(java.util.Locale.US, "%.6f", fix.longitude),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = FontFamily.Monospace,
                                color = TextPrimary
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val band = GeoMath.accuracyBand(fix.accuracyMeters)
                    LabeledRow(
                        "Accuracy",
                        Formatters.accuracy(fix.accuracyMeters) + " · " + band.label,
                        if (band == AccuracyBand.POOR) WarningAmber else TextPrimary
                    )
                    LabeledRow(
                        "Updated",
                        if (fix.isStale) {
                            "Last known fix · ${TimeUtil.relative(fix.timestamp)}"
                        } else {
                            "Updated: ${TimeUtil.relative(fix.timestamp)}"
                        },
                        if (fix.isStale) WarningAmber else TextPrimary
                    )
                    LabeledRow("Source", MapOverlayMath.sourceLabel(fix.provider))
                    if (fix.isStale) {
                        Spacer(Modifier.height(6.dp))
                        CompactNotice(
                            "This is a last known position, not a current fix. It may not be your current place.",
                            BannerTone.WARNING
                        )
                    }
                    if (band == AccuracyBand.POOR) {
                        Spacer(Modifier.height(6.dp))
                        CompactNotice(
                            "Poor GPS accuracy (${Formatters.accuracy(fix.accuracyMeters)}). " +
                                "Indoors or weak satellite visibility can reduce accuracy.",
                            BannerTone.WARNING
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SecondaryAction(
                            label = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.weight(1f)
                        )
                        PrimaryAction(
                            label = "Send Location",
                            onClick = onConfirm,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    CompactNotice("No position has been acquired yet.", BannerTone.WARNING)
                    Spacer(Modifier.height(10.dp))
                    SecondaryAction(label = "Cancel", onClick = onCancel)
                }
            }

            LocationSharePhase.SENDING -> {
                val fix = share.snapshot
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(30.dp),
                        strokeWidth = 3.dp,
                        color = InfoBlue
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Sending location…", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Saving the location message to the encrypted outbox and handing it to the mesh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    if (fix != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            Formatters.coordinates(fix.latitude, fix.longitude),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = TextSecondary
                        )
                    }
                }
            }

            LocationSharePhase.FAILED -> {
                CompactNotice(
                    share.error ?: "Location could not be prepared. Nothing was sent.",
                    BannerTone.DANGER
                )
                Spacer(Modifier.height(12.dp))
                if (!permissionGranted) {
                    PrimaryAction(
                        label = "Grant location permission",
                        onClick = onGrantPermission,
                        color = InfoBlue
                    )
                    Spacer(Modifier.height(8.dp))
                }
                SecondaryAction(label = "Try again", onClick = onRetry, color = InfoBlue)
                Spacer(Modifier.height(8.dp))
                SecondaryAction(label = "Cancel", onClick = onCancel)
            }

            LocationSharePhase.CLOSED -> Unit
        }
    }
}

private fun MessageEntity.asLocationTarget(): LocationTarget = LocationTarget(
    // Both numbers, or neither: a lone latitude is not a position, and 0.0 is a real coordinate in
    // the Gulf of Guinea. The bubble only shows this card when both values exist.
    latitude = latitude ?: Double.NaN,
    longitude = longitude ?: Double.NaN,
    accuracyMeters = locationAccuracyMeters,
    fixTime = locationTimestamp,
    ownerName = if (isMine) "You" else senderName,
    source = LocationSource.CHAT,
    markedStale = locationIsStale
)

@Composable
private fun MessageBubble(
    message: MessageEntity,
    myLocation: com.resqnet.location.LocationSnapshot?,
    peerConnected: Boolean,
    mapAvailability: MapAvailability?,
    onRetry: () -> Unit,
    onOpenLocation: (LocationTarget) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isMine) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (message.isMine) 16.dp else 4.dp,
                bottomEnd = if (message.isMine) 4.dp else 16.dp
            ),
            color = if (message.isMine) SafeGreen.copy(alpha = 0.16f) else CardSurface,
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            Column(Modifier.padding(12.dp)) {
                if (!message.isMine) {
                    Text(
                        message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        color = InfoBlue
                    )
                }
                val hasLocation = message.latitude != null && message.longitude != null
                if (hasLocation) {
                    val target = message.asLocationTarget()
                    val freshness = target.freshness()
                    val distance = GeoMath.distanceMeters(
                        myLocation?.latitude,
                        myLocation?.longitude,
                        message.latitude,
                        message.longitude
                    )
                    val note = message.body.trim()
                    if (note.isNotEmpty() && note != LocationShareRules.DEFAULT_LOCATION_TEXT) {
                        Text(note, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, SafeGreen.copy(alpha = 0.30f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = "View Location") { onOpenLocation(target) }
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.LocationOn,
                                    contentDescription = null,
                                    tint = SafeGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Shared location",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary
                                    )
                                    Text(
                                        if (message.isMine) {
                                            "Your shared location"
                                        } else {
                                            "From ${message.senderName}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                                StatusPill(freshness.label, freshnessColor(freshness))
                            }
                            if (mapAvailability?.canShowMap == true) {
                                Spacer(Modifier.height(8.dp))
                                OfflineMapThumbnail(
                                    availability = mapAvailability,
                                    latitude = message.latitude,
                                    longitude = message.longitude,
                                    marker = MapPreviewMarker.SHARED,
                                    accuracyMeters = message.locationAccuracyMeters,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(132.dp),
                                    showAccuracyCircle = true
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                Formatters.coordinates(message.latitude, message.longitude),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = FontFamily.Monospace,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                buildString {
                                    append("Accuracy ")
                                    append(Formatters.accuracy(message.locationAccuracyMeters))
                                    append(" · Shared at ")
                                    append(TimeUtil.clock(message.createdAt))
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (message.locationIsStale) WarningAmber else TextSecondary
                            )
                            if (mapAvailability != null && !mapAvailability.canShowMap) {
                                Text(
                                    "No offline map for this area · coordinates only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            if (target.isPlaceable) {
                                Text(
                                    if (distance != null) {
                                        "${GeoMath.formatDistance(distance)} away · straight line"
                                    } else {
                                        "Distance not available: no GPS fix on this phone"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (distance != null) TextSecondary else TextMuted
                                )
                            }
                            if (message.locationIsStale) {
                                Text(
                                    "Last known fix from the sender, not their current position.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WarningAmber
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "View Location",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = InfoBlue,
                                    modifier = Modifier.weight(1f)
                                )
                                Text("›", style = MaterialTheme.typography.titleMedium, color = InfoBlue)
                            }
                        }
                    }
                } else {
                    Text(message.body, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        TimeUtil.clock(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        chatDeliveryLabel(message.status, peerConnected) +
                            if (message.hopCount > 0) " · ${message.hopCount} hop(s)" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = deliveryColor(message.status)
                    )
                    if (message.status == DeliveryStatus.FAILED ||
                        (message.status == DeliveryStatus.QUEUED && peerConnected)
                    ) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Retry",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmergencyRed,
                            modifier = Modifier
                                .clickable { onRetry() }
                                .padding(2.dp)
                        )
                    }
                }
                if (message.status == DeliveryStatus.FAILED &&
                    !message.failureReason.isNullOrBlank()
                ) {
                    Text(
                        message.failureReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = EmergencyRed
                    )
                }
            }
        }
    }
}
