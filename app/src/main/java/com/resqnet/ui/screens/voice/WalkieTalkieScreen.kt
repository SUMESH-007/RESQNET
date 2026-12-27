package com.resqnet.ui.screens.voice

import android.Manifest
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.ToggleRow
import com.resqnet.ui.permissions.rememberPermissionRequest
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.OnAccent
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber

/**
 * Push-to-talk screen.
 *
 * The microphone button is a press-and-hold control: audio flows only while a finger is on it. Every
 * status shown here comes from the session manager, which checks the real link and the real
 * microphone, so "Ready" is never shown without a live connection.
 */
@Composable
fun WalkieTalkieScreen(
    viewModel: WalkieTalkieViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val requestPermission = rememberPermissionRequest { granted ->
        if (granted) viewModel.refreshPermission()
    }

    // Leaving the screen or the app closes the microphone at once.
    DisposableEffect(Unit) {
        onDispose { viewModel.onScreenLeft() }
    }

    ResqPage(
        title = "Walkie-talkie",
        subtitle = "Live voice, one hop, no internet",
        onBack = onBack
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            if (!state.permissionGranted) {
                InfoBanner(
                    text = "The microphone permission is needed before you can talk. Voice is sent " +
                        "only while you hold the button.",
                    tone = BannerTone.WARNING,
                    actionLabel = "Allow",
                    onAction = { requestPermission(listOf(Manifest.permission.RECORD_AUDIO)) }
                )
                Spacer(Modifier.height(10.dp))
            }

            val error = state.error
            if (error != null) {
                InfoBanner(text = error, tone = BannerTone.DANGER)
                Spacer(Modifier.height(10.dp))
            }

            val statusColor = statusColor(state.transmitting, state.receiving, state.peerConnected)
            ResqCard(accent = statusColor) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Channel ${state.channel}",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            "Half-duplex · one talker at a time",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    StatusPill(
                        label = statusLabel(state.transmitting, state.receiving, state.peerConnected),
                        color = statusColor
                    )
                }
                Spacer(Modifier.height(10.dp))
                LabeledRow(
                    "Peer",
                    state.selectedPeerName ?: "None selected",
                    if (state.peerConnected) SafeGreen else WarningAmber
                )
                LabeledRow(
                    "Link",
                    when {
                        state.selectedPeerId == null -> "Select a connected device"
                        state.peerConnected -> state.transportName?.let { "Connected · $it" } ?: "Connected"
                        else -> "Not connected · voice cannot be queued"
                    },
                    if (state.peerConnected) SafeGreen else TextMuted
                )
                LabeledRow("Frames sent", "${state.packetsSent}")
                LabeledRow("Frames received", "${state.packetsReceived}")
                if (state.droppedFrames > 0) {
                    LabeledRow("Frames dropped", "${state.droppedFrames}", WarningAmber)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Audio level",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Spacer(Modifier.height(5.dp))
                LevelBar(
                    level = when {
                        state.transmitting -> state.level
                        state.receiving -> state.remoteLevel
                        else -> 0f
                    },
                    color = if (state.transmitting) EmergencyRed else if (state.receiving) InfoBlue else TextMuted
                )
            }

            Spacer(Modifier.height(10.dp))
            ResqCard {
                ToggleRow(
                    label = "Loudspeaker",
                    description = if (state.speakerOn) {
                        "Received voice plays through the loudspeaker on the media volume. " +
                            "Use the phone's volume buttons to change loudness."
                    } else {
                        "Received voice plays through the earpiece on the call volume. " +
                            "Choose Loudspeaker for hands-free use."
                    },
                    checked = state.speakerOn,
                    onCheckedChange = viewModel::setSpeakerEnabled
                )
            }

            Spacer(Modifier.height(12.dp))

            Text("Talk to", style = MaterialTheme.typography.labelMedium, color = TextMuted)
            Spacer(Modifier.height(6.dp))
            if (peers.isEmpty()) {
                EmptyState(
                    ResqIcons.Devices,
                    "No device connected",
                    "Voice needs a live link. Open Nearby devices, connect to a RESQNET phone and " +
                        "come back here."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    peers.distinctBy { it.peerId }.forEach { peer ->
                        SelectableChip(
                            label = "${peer.displayName} · ${peer.transport.label}",
                            selected = peer.peerId == state.selectedPeerId,
                            onClick = { viewModel.selectPeer(peer) },
                            accent = InfoBlue
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            val enabled = state.peerConnected && state.permissionGranted && !state.receiving
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(190.dp)
                        .background(
                            statusColor.copy(alpha = 0.10f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .size(148.dp)
                            .pointerInput(enabled) {
                                if (!enabled) return@pointerInput
                                detectTapGestures(
                                    onPress = {
                                        viewModel.press()
                                        try {
                                            tryAwaitRelease()
                                        } finally {
                                            viewModel.release()
                                        }
                                    }
                                )
                            },
                        shape = CircleShape,
                        color = when {
                            state.transmitting -> EmergencyRed
                            enabled -> SafeGreen
                            else -> SurfaceAlt
                        },
                        border = BorderStroke(1.dp, TextMuted.copy(alpha = 0.15f))
                    ) {
                        Column(
                            Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                if (state.transmitting) "TALKING" else "PTT",
                                style = MaterialTheme.typography.headlineSmall,
                                color = if (state.transmitting || enabled) OnAccent else TextMuted,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (state.transmitting) "Release to stop" else "Hold to talk",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.transmitting || enabled) OnAccent.copy(alpha = 0.9f)
                                else TextMuted
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    !state.permissionGranted -> "Microphone permission denied."
                    state.selectedPeerId == null -> "Select a connected device to start."
                    !state.peerConnected -> "Connection lost. Reconnect in Nearby devices."
                    state.receiving -> "Receiving voice from ${state.selectedPeerName}."
                    state.transmitting -> "Transmitting. Release the button to listen."
                    else -> "Ready. Hold the button and speak."
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(18.dp))

            Text("Channels", style = MaterialTheme.typography.labelMedium, color = TextMuted)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("CH 1", "CH 2", "CH 3").forEach { channel ->
                    SelectableChip(
                        label = channel,
                        selected = state.channel == channel,
                        onClick = { viewModel.selectChannel(channel) },
                        accent = SafeGreen
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            ResqCard {
                Text(
                    "How voice is protected",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Voice travels on the existing authenticated link between the two phones, " +
                        "sealed with the session keys. It is not recorded, not stored in the " +
                        "encrypted database and never uploaded. Voice is live only: it cannot be " +
                        "relayed through another phone or queued for later delivery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LevelBar(level: Float, color: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(SurfaceAlt, RoundedCornerShape(50))
    ) {
        Box(
            Modifier
                .fillMaxWidth(level.coerceIn(0f, 1f))
                .height(8.dp)
                .background(color, RoundedCornerShape(50))
        )
    }
}

private fun statusColor(transmitting: Boolean, receiving: Boolean, connected: Boolean): Color = when {
    transmitting -> EmergencyRed
    receiving -> InfoBlue
    connected -> SafeGreen
    // No link means no voice: the screen must not show a reassuring green state.
    else -> TextMuted
}

private fun statusLabel(transmitting: Boolean, receiving: Boolean, connected: Boolean): String = when {
    transmitting -> "Transmitting"
    receiving -> "Receiving"
    connected -> "Ready"
    else -> "Disconnected"
}
