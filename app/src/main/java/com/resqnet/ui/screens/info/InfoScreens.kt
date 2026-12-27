package com.resqnet.ui.screens.info

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.TimeUtil
import com.resqnet.permissions.ResqPermissions
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.permissions.rememberPermissionRequest
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber

@Composable
fun NotificationsScreen(viewModel: NotificationsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notificationsGranted = ResqPermissions.canPostNotifications(context)
    val requestNotifications = rememberPermissionRequest { }

    ResqPage(
        title = "Alerts",
        subtitle = "SOS and broadcast notices received over the mesh",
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
                        if (state.meshRunning) "Mesh running" else "Mesh stopped",
                        if (state.meshRunning) SafeGreen else EmergencyRed
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill("${state.connectedPeers} peer(s)", InfoBlue, ResqIcons.Mesh)
                }
            }

            if (!notificationsGranted) {
                item {
                    InfoBanner(
                        "Notification permission is not granted, so alerts are only visible while " +
                            "the app is open.",
                        BannerTone.WARNING,
                        actionLabel = "Allow",
                        onAction = { requestNotifications(ResqPermissions.notificationPermissions()) }
                    )
                }
            }

            item {
                ResqCard(accent = EmergencyRed) {
                    SectionHeader("SOS emergency alert settings")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "A new incoming SOS shows a red notification, plays a short bundled alert " +
                            "sound and vibrates with a short-pause-long-pause-short pattern. It works " +
                            "offline through the mesh. RESQNET plays its own alert tone, so the " +
                            "channel stays silent to prevent a double sound.\n\n" +
                            "For the strongest alert, allow Notifications for RESQNET and keep the " +
                            "\"SOS emergency alerts\" channel at Urgent (high importance) with " +
                            "banners and lock-screen visibility allowed. If the channel is turned " +
                            "off, the phone is muted, Do Not Disturb is on, or notifications are " +
                            "restricted, Android blocks the alert and RESQNET respects that. When " +
                            "you are inside the app, a full-screen red alert is still shown.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryAction(
                        label = "Open notification settings",
                        onClick = { openNotificationSettings(context) },
                        color = InfoBlue
                    )
                }
            }

            item {
                InfoBanner(
                    "RESQNET has no server. Notices arrive only from devices in radio range and " +
                        "from relays they carry.",
                    BannerTone.INFO
                )
            }

            item { SectionHeader("Received", actionLabel = "${state.items.size}") }

            if (state.items.isEmpty()) {
                item {
                    EmptyState(
                        ResqIcons.Bell,
                        "Nothing received yet",
                        "Incoming SOS alerts and emergency broadcasts show up here, newest first."
                    )
                }
            } else {
                items(state.items, key = { it.id }) { item ->
                    val accent = when (item.kind) {
                        NoticeKind.SOS -> EmergencyRed
                        NoticeKind.BROADCAST -> WarningAmber
                    }
                    ResqCard(accent = accent) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .background(accent.copy(alpha = 0.15f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (item.kind == NoticeKind.SOS) ResqIcons.Sos else ResqIcons.Megaphone,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${item.senderName} · ${TimeUtil.relative(item.timestamp)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                            if (item.kind == NoticeKind.SOS) {
                                StatusPill("SOS", EmergencyRed)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(item.body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

private fun openNotificationSettings(context: Context) {
    runCatching {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + context.packageName)
            )
        }
        context.startActivity(intent)
    }
}

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val permissions = ResqPermissions.allRequestablePermissions()
    val requestPermissions = rememberPermissionRequest { }

    ResqPage(
        title = "Privacy and permissions",
        subtitle = "What RESQNET uses and what it never does",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ResqCard {
                    SectionHeader("Three facts")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "1. No account, no server, no analytics. Your profile, messages and keys " +
                            "live in this app's private storage.\n\n" +
                            "2. Links are authenticated with ECDSA P-256 keys held in the Android " +
                            "Keystore and encrypted with AES-256-GCM using a per-session ECDH key.\n\n" +
                            "3. Broadcast content is additionally encrypted with a group key derived " +
                            "from the mesh passphrase, because relays must be able to forward what " +
                            "they cannot read.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("What is shared")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "• Your display name and self-declared role are sent to devices you link with.\n" +
                            "• SOS alerts and safety statuses contain your description, category and, " +
                            "if you allow it, GPS coordinates with their accuracy and timestamp.\n" +
                            "• Chat text is visible to every relay device in plaintext form while it " +
                            "is queued on that device. RESQNET does not promise end-to-end secrecy " +
                            "against relays.\n" +
                            "• Emergency contact details are encrypted at rest and never transmitted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            item { SectionHeader("Permissions") }

            items(permissions, key = { it }) { permission ->
                val granted = ResqPermissions.granted(context, permission)
                ResqCard(accent = if (granted) SafeGreen else TextMuted) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                ResqPermissions.label(permission),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                ResqPermissions.rationale(permission),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            if (granted) "Granted" else "Not granted",
                            if (granted) SafeGreen else WarningAmber
                        )
                    }
                }
            }

            item {
                androidx.compose.material3.OutlinedButton(
                    onClick = { requestPermissions(permissions) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Review permissions", color = SafeGreen)
                }
            }

            item {
                InfoBanner(
                    "Android may hide permissions you denied twice. Open system settings → Apps → " +
                        "RESQNET → Permissions to change them.",
                    BannerTone.INFO
                )
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    ResqPage(
        title = "About RESQNET",
        subtitle = "Communication Without Boundaries",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ResqCard {
                    SectionHeader("What this app is")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "RESQNET is an offline-first emergency communication tool. Phones link " +
                            "directly over Bluetooth RFCOMM and Wi-Fi Direct, form a store-and-forward " +
                            "mesh, and relay SOS alerts, safety statuses, broadcasts and chat messages " +
                            "without any internet connection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Version 1.0 · local build · no account required",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                }
            }

            item {
                ResqCard(accent = EmergencyRed) {
                    SectionHeader("Safety notice")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "RESQNET is not an emergency service and is not affiliated with any " +
                            "government or rescue authority. It cannot call for help. If any network " +
                            "is available, call your local emergency number first. Delivery depends " +
                            "on devices being in range, powered and running the app, so never rely on " +
                            "RESQNET as your only way to raise an alarm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("How delivery works")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "An envelope is stored in the outbox before transmission and retried while it " +
                            "is valid. Each relay decrements the TTL and records itself in the path. " +
                            "Duplicates are dropped by a persistent cache. The sender's copy is shown " +
                            "as \"Delivered\" only after the receiving device returns a signed " +
                            "acknowledgement; \"Handed to peer\" means only that one neighbour took it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("Built with")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Kotlin, Jetpack Compose, Hilt, Room, Coroutines, Android Keystore, " +
                            "osmdroid (OpenStreetMap tiles). OpenStreetMap data is © OpenStreetMap " +
                            "contributors, licensed under ODbL.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
