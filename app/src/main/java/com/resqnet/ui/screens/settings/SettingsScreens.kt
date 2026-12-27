package com.resqnet.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.ConfirmDialog
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.ToggleRow
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.permissions.ResqPermissions
import com.resqnet.ui.permissions.rememberPermissionRequest
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notificationsGranted by remember { mutableStateOf(ResqPermissions.canPostNotifications(context)) }
    val requestNotifications = rememberPermissionRequest { granted ->
        notificationsGranted = granted || ResqPermissions.canPostNotifications(context)
        if (notificationsGranted) viewModel.setNotificationsEnabled(true)
    }
    var confirmErase by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var passphrase by remember(state.preferences.networkPassphrase) {
        mutableStateOf(state.preferences.networkPassphrase)
    }
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    ResqPage(
        title = "Settings",
        subtitle = "This device only · nothing is uploaded",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                ResqCard(onClick = onOpenProfile) {
                    SectionHeader("Local profile")
                    Spacer(Modifier.height(6.dp))
                    Text(state.displayName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        "${state.role.label} · stored on this device",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(6.dp))
                    StatusPill("Edit profile and contacts", InfoBlue, ResqIcons.Shield)
                }
            }

            item {
                ResqCard {
                    SectionHeader("Privacy and data")
                    ToggleRow(
                        label = "Attach my location to SOS and status",
                        description = if (state.preferences.shareLocation) {
                            "Coordinates from the device GPS are included in outgoing alerts."
                        } else {
                            "Alerts are sent without coordinates."
                        },
                        checked = state.preferences.shareLocation,
                        onCheckedChange = { viewModel.setShareLocation(it) }
                    )
                    ToggleRow(
                        label = "Relay messages from other devices",
                        description = "Forwards store-and-forward envelopes for other RESQNET phones.",
                        checked = state.preferences.autoForward,
                        onCheckedChange = { viewModel.setAutoForward(it) }
                    )
                    ToggleRow(
                        label = "Notifications",
                        description = if (notificationsGranted) {
                            "Alert banners for incoming SOS, messages, rescue updates and link changes."
                        } else {
                            "Android is blocking notifications. Allow the permission to be alerted " +
                                "while the app is closed."
                        },
                        checked = state.preferences.notificationsEnabled && notificationsGranted,
                        onCheckedChange = { enabled ->
                            when {
                                enabled && !notificationsGranted ->
                                    requestNotifications(ResqPermissions.notificationPermissions())

                                else -> viewModel.setNotificationsEnabled(enabled)
                            }
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    SecondaryAction(
                        label = "Privacy and permissions",
                        onClick = onOpenPrivacy,
                        color = InfoBlue,
                        icon = ResqIcons.Lock
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("Mesh")
                    Spacer(Modifier.height(4.dp))
                    ToggleRow(
                        label = "Keep the mesh running",
                        description = "Runs a foreground service so messages keep flowing when the app is closed.",
                        checked = state.preferences.meshServiceEnabled,
                        onCheckedChange = { viewModel.setMeshServiceEnabled(it) }
                    )
                    LabeledRow(
                        "Current mode",
                        state.mesh.mode.name.replace('_', ' ').lowercase()
                    )
                    LabeledRow("Connected peers", "${state.mesh.connectedDeviceCount}")
                    LabeledRow("Queued envelopes", "${state.mesh.pendingEnvelopes}")
                    Spacer(Modifier.height(12.dp))
                    Text("Hop limit (TTL)", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(3, 5, 8, viewModel.maxTtl()).distinct().forEach { ttl ->
                            SelectableChip(
                                label = "$ttl",
                                selected = state.preferences.defaultTtl == ttl,
                                onClick = { viewModel.setDefaultTtl(ttl) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Higher values reach further through a large mesh but create more radio traffic.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(12.dp))
                    ResqTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = "Mesh network passphrase",
                        supportingText = "Shared secret used to encrypt broadcast content. Every device in the area must use the same value."
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryAction(
                        label = "Save passphrase",
                        onClick = { viewModel.setNetworkPassphrase(passphrase) },
                        color = WarningAmber
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("Change PIN")
                    Spacer(Modifier.height(8.dp))
                    ResqTextField(
                        value = currentPin,
                        onValueChange = { currentPin = it.filter(Char::isDigit).take(8) },
                        label = "Current PIN",
                        keyboardType = KeyboardType.NumberPassword,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Spacer(Modifier.height(8.dp))
                    ResqTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(8) },
                        label = "New PIN",
                        keyboardType = KeyboardType.NumberPassword,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Spacer(Modifier.height(8.dp))
                    ResqTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it.filter(Char::isDigit).take(8) },
                        label = "Confirm new PIN",
                        keyboardType = KeyboardType.NumberPassword,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Spacer(Modifier.height(10.dp))
                    PrimaryAction(
                        label = if (state.busy) "Working…" else "Update PIN",
                        onClick = {
                            viewModel.changePin(currentPin, newPin, confirmPin)
                            currentPin = ""
                            newPin = ""
                            confirmPin = ""
                        },
                        enabled = !state.busy && currentPin.length >= 4 &&
                            newPin.length >= 4 && confirmPin.length >= 4
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("History retention")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Retention only removes settled local records older than the period you " +
                            "choose. Pending SOS alerts, queued messages and archived records are " +
                            "never deleted. Delivery evidence is kept with the messages that remain.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 7, 30, 90).forEach { days ->
                            SelectableChip(
                                label = if (days == 0) "Keep" else "$days d",
                                selected = state.preferences.retentionDays == days,
                                onClick = { viewModel.setRetentionDays(days) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (state.preferences.retentionDays == 0) {
                            "Nothing is removed automatically. Deleting local records is irreversible " +
                                "and cannot be undone from another device."
                        } else {
                            "${state.retentionPlan?.total ?: 0} settled record(s) are older than " +
                                "${state.preferences.retentionDays} days and eligible for deletion."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.preferences.retentionDays == 0) TextMuted else WarningAmber
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryAction(
                        label = "Delete eligible records now",
                        onClick = { confirmDelete = true },
                        enabled = (state.retentionPlan?.total ?: 0) > 0,
                        color = WarningAmber
                    )
                }
            }

            item {
                val crashReport = remember { com.resqnet.core.CrashReporter.lastReport(context) }
                ResqCard {
                    SectionHeader("Diagnostics")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (crashReport == null) {
                            "No crash is recorded on this phone. If the app closes unexpectedly, " +
                                "the full error text is saved here, so it can be sent without a cable."
                        } else {
                            "The last unexpected close was recorded. It is saved in " +
                                "Android/data/${context.packageName}/files/diagnostics/last-crash.txt " +
                                "and can be copied now."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (crashReport == null) TextMuted else WarningAmber
                    )
                    if (crashReport != null) {
                        Spacer(Modifier.height(8.dp))
                        SecondaryAction(
                            label = "Copy crash report",
                            icon = ResqIcons.Chat,
                            onClick = {
                                val clipboard = context.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE
                                ) as? android.content.ClipboardManager
                                runCatching {
                                    clipboard?.setPrimaryClip(
                                        android.content.ClipData.newPlainText("RESQNET crash", crashReport)
                                    )
                                }
                            }
                        )
                    }
                }
            }

            item {
                ResqCard {
                    SectionHeader("About RESQNET")
                    SecondaryAction(
                        label = "About, safety notice and licences",
                        onClick = onOpenAbout,
                        color = TextSecondary,
                        icon = ResqIcons.Shield
                    )
                }
            }

            item {
                ResqCard(accent = EmergencyRed) {
                    SectionHeader("Danger zone")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Signing out keeps your profile and messages. Erasing removes the local profile, " +
                            "its PIN and all preferences from this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(10.dp))
                    SecondaryAction(label = "Sign out", onClick = { viewModel.logout() })
                    Spacer(Modifier.height(8.dp))
                    SecondaryAction(
                        label = "Erase local profile",
                        onClick = { confirmErase = true },
                        color = EmergencyRed
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (confirmErase) {
        ConfirmDialog(
            title = "Erase this profile?",
            message = "Your local profile, PIN and preferences are deleted. Messages already stored " +
                "stay in the app database but the profile cannot be recovered.",
            confirmLabel = "Erase",
            danger = true,
            onConfirm = {
                confirmErase = false
                viewModel.eraseProfile()
            },
            onDismiss = { confirmErase = false }
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete old local records?",
            message = "This permanently removes settled messages and closed alerts older than " +
                "${state.preferences.retentionDays} days, plus their cancellation records. Pending " +
                "SOS alerts, queued messages and archived records are kept. Other devices are not " +
                "affected and this cannot be undone.",
            confirmLabel = "Delete",
            danger = true,
            onConfirm = {
                confirmDelete = false
                viewModel.deleteEligibleNow()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
fun SettingsRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Text(value, style = MaterialTheme.typography.bodySmall, color = SafeGreen)
    }
}
