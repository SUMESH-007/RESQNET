package com.resqnet.ui.screens.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.core.TimeUtil
import com.resqnet.data.model.UserRole
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SectionHeader
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.utilities.ProfilePhotoStore

@Composable
fun ProfileScreen(viewModel: ProfileViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var displayName by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(UserRole.CITIZEN) }
    var contactName by remember { mutableStateOf("") }
    var contactPhone by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.user?.userId) {
        state.user?.let { user ->
            displayName = user.displayName
            role = user.role
            contactName = user.emergencyContactName ?: ""
            contactPhone = user.emergencyContactPhone ?: ""
            photoPath = user.photoPath
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) photoPath = ProfilePhotoStore.copyToInternal(context, uri)
    }

    ResqPage(
        title = "Profile",
        subtitle = "Local identity used by every outgoing envelope",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val bitmap = remember(photoPath) { ProfilePhotoStore.load(photoPath) }
                    Box(
                        Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(SurfaceAlt)
                            .clickable {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (bitmap != null) {
                            Image(
                                bitmap.asImageBitmap(),
                                contentDescription = "Profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text("Photo", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.user?.displayName ?: "No profile",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        Text(
                            state.user?.role?.label ?: "Register to start",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        Spacer(Modifier.height(4.dp))
                        StatusPill("Tap the photo to change", TextSecondary)
                    }
                }
            }

            item {
                ResqCard {
                    SectionHeader("Device identity")
                    Spacer(Modifier.height(6.dp))
                    LabeledRow("Device id", state.user?.userId?.take(18)?.plus("…") ?: "—")
                    LabeledRow("Created", state.user?.createdAt?.let { TimeUtil.dateTime(it) } ?: "—")
                    LabeledRow("Updated", state.user?.updatedAt?.let { TimeUtil.dateTime(it) } ?: "—")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "This id is derived from the ECDSA key in the Android Keystore. It is the " +
                            "identity other devices pin on first contact.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }

            item {
                ResqCard {
                    SectionHeader("Edit details")
                    Spacer(Modifier.height(8.dp))
                    ResqTextField(
                        value = displayName,
                        onValueChange = { displayName = it.take(40) },
                        label = "Display name"
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Role", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UserRole.entries.forEach { option ->
                            SelectableChip(
                                label = option.label,
                                selected = role == option,
                                onClick = { role = option },
                                modifier = Modifier.weight(1f),
                                accent = if (option == UserRole.CITIZEN) SafeGreen else com.resqnet.ui.theme.WarningAmber
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(role.description, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(Modifier.height(12.dp))
                    ResqTextField(
                        value = contactName,
                        onValueChange = { contactName = it.take(60) },
                        label = "Emergency contact name"
                    )
                    Spacer(Modifier.height(10.dp))
                    ResqTextField(
                        value = contactPhone,
                        onValueChange = { contactPhone = it.take(20) },
                        label = "Emergency contact phone",
                        keyboardType = KeyboardType.Phone
                    )
                    Spacer(Modifier.height(6.dp))
                    Surface(shape = RoundedCornerShape(12.dp), color = SurfaceAlt) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Contact details are encrypted with a Keystore key before they are stored " +
                                    "and are never transmitted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Text("🔒", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    PrimaryAction(
                        label = if (state.saving) "Saving…" else "Save profile",
                        onClick = {
                            viewModel.save(displayName, role, contactName, contactPhone, photoPath)
                        },
                        enabled = !state.saving && displayName.trim().length >= 2,
                        icon = ResqIcons.Shield
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Changing your role only changes what this app lets you do locally. It grants " +
                            "no authority and is visible to peers as a self-declared role.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
