package com.resqnet.ui.screens.auth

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resqnet.data.model.UserRole
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.PrimaryAction
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqTextField
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.SelectableChip
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.SurfaceAlt
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber
import com.resqnet.utilities.ProfilePhotoStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(1100)
        onFinished()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(
                com.resqnet.ui.theme.AppBackground,
                com.resqnet.ui.theme.CardSurface
            ))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = androidx.compose.ui.res.painterResource(com.resqnet.R.drawable.ic_resqnet_logo),
                contentDescription = null,
                modifier = Modifier.size(132.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                "RESQNET",
                style = MaterialTheme.typography.displayMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Communication Without Boundaries",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted
            )
            Spacer(Modifier.height(30.dp))
            CircularProgressIndicator(color = SafeGreen, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        }
        Text(
            "OFFLINE MESH · v1.0",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 40.dp)
        )
    }
}

private data class OnboardingPage(
    val title: String,
    val body: String,
    val accent: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

@Composable
fun OnboardingScreen(onGetStarted: () -> Unit) {
    val pages = remember {
        listOf(
            OnboardingPage(
                "When networks fail,\nRESQNET keeps talking",
                "Mobile towers, internet and Wi-Fi routers may be down after a disaster. " +
                    "RESQNET connects nearby Android phones directly, phone to phone.",
                SafeGreen,
                ResqIcons.Mesh
            ),
            OnboardingPage(
                "SOS that travels\nhop by hop",
                "Press SOS once. Your alert is stored on your phone, handed to every nearby " +
                    "RESQNET device and relayed across the mesh until someone responds.",
                EmergencyRed,
                ResqIcons.Sos
            ),
            OnboardingPage(
                "Private by design",
                "Every link is authenticated with Android Keystore keys and encrypted with " +
                    "AES-GCM. Nothing is uploaded: no account, no cloud, no internet required.",
                InfoBlue,
                ResqIcons.Lock
            )
        )
    }
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(com.resqnet.ui.theme.AppBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = androidx.compose.ui.res.painterResource(com.resqnet.R.drawable.ic_resqnet_logo),
                contentDescription = null,
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text("RESQNET", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.weight(1f))
            Text(
                "${pagerState.currentPage + 1}/${pages.size}",
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
        }

        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { index ->
            val page = pages[index]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 30.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .background(page.accent.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(page.icon, contentDescription = null, tint = page.accent, modifier = Modifier.size(40.dp))
                }
                Spacer(Modifier.height(26.dp))
                Text(
                    page.title,
                    style = MaterialTheme.typography.displayMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(14.dp))
                Text(page.body, style = MaterialTheme.typography.bodyLarge, color = TextSecondary)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            pages.indices.forEach { index ->
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(width = if (index == pagerState.currentPage) 22.dp else 7.dp, height = 7.dp)
                        .background(
                            if (index == pagerState.currentPage) SafeGreen else SurfaceAlt,
                            CircleShape
                        )
                )
            }
        }

        if (pagerState.currentPage == pages.lastIndex) {
            PrimaryAction(label = "Create local profile", onClick = onGetStarted, icon = ResqIcons.Shield)
        } else {
            PrimaryAction(
                label = "Continue",
                onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } }
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "No internet or account is needed. Your profile stays on this device.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun RegisterScreen(
    viewModel: SessionViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var displayName by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(UserRole.CITIZEN) }
    var contactName by remember { mutableStateOf("") }
    var contactPhone by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) photoPath = ProfilePhotoStore.copyToInternal(context, uri)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(com.resqnet.ui.theme.AppBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(22.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "‹",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
                modifier = Modifier
                    .size(36.dp)
                    .clickable { onBack() }
            )
            Spacer(Modifier.width(8.dp))
            Text("Create local profile", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Stored only on this device. This is not a verified government or rescue-authority account.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted
        )
        Spacer(Modifier.height(18.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            val bitmap = remember(photoPath) { ProfilePhotoStore.load(photoPath) }
            Box(
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(SurfaceAlt)
                    .clickable {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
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
            Column {
                Text("Optional photo", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text("Tap to choose from the gallery", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }

        Spacer(Modifier.height(16.dp))
        ResqTextField(
            value = displayName,
            onValueChange = { displayName = it.take(40) },
            label = "Display name"
        )
        Spacer(Modifier.height(12.dp))

        Text("Your role", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            UserRole.entries.forEach { option ->
                SelectableChip(
                    label = option.label,
                    selected = role == option,
                    onClick = { role = option },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(role.description, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Spacer(Modifier.height(14.dp))

        ResqTextField(
            value = contactName,
            onValueChange = { contactName = it.take(60) },
            label = "Emergency contact name (optional)"
        )
        Spacer(Modifier.height(10.dp))
        ResqTextField(
            value = contactPhone,
            onValueChange = { contactPhone = it.take(20) },
            label = "Emergency contact phone (optional)",
            keyboardType = KeyboardType.Phone
        )
        Spacer(Modifier.height(10.dp))
        ResqTextField(
            value = pin,
            onValueChange = { input -> pin = input.filter { it.isDigit() }.take(8) },
            label = "4-8 digit PIN",
            keyboardType = KeyboardType.NumberPassword,
            visualTransformation = PasswordVisualTransformation()
        )
        Spacer(Modifier.height(10.dp))
        ResqTextField(
            value = confirmPin,
            onValueChange = { input -> confirmPin = input.filter { it.isDigit() }.take(8) },
            label = "Confirm PIN",
            keyboardType = KeyboardType.NumberPassword,
            visualTransformation = PasswordVisualTransformation()
        )

        Spacer(Modifier.height(16.dp))
        if (uiState.error != null) {
            InfoBanner(uiState.error!!, com.resqnet.ui.components.BannerTone.DANGER)
            Spacer(Modifier.height(10.dp))
        }
        PrimaryAction(
            label = if (uiState.busy) "Creating profile…" else "Create profile",
            onClick = {
                viewModel.register(
                    displayName = displayName,
                    role = role,
                    contactName = contactName,
                    contactPhone = contactPhone,
                    pin = pin,
                    confirmPin = confirmPin,
                    photoPath = photoPath
                )
            },
            enabled = !uiState.busy && displayName.trim().length >= 2 && pin.length >= 4
        )
        Spacer(Modifier.height(10.dp))
        InfoBanner(
            "Emergency contact data is encrypted on this device and never leaves it.",
            com.resqnet.ui.components.BannerTone.INFO
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
fun LoginScreen(viewModel: SessionViewModel) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf("") }

    LaunchedEffect(uiState.error) {
        if (uiState.error != null) pin = ""
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(com.resqnet.ui.theme.AppBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = androidx.compose.ui.res.painterResource(com.resqnet.R.drawable.ic_resqnet_logo),
            contentDescription = null,
            modifier = Modifier.size(76.dp)
        )
        Spacer(Modifier.height(18.dp))
        Text("Welcome back", style = MaterialTheme.typography.displayMedium, color = TextPrimary)
        Text(
            session.user?.displayName?.let { "Local profile for $it" } ?: "Local RESQNET profile",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Spacer(Modifier.height(28.dp))

        ResqCard {
            Text("Enter your PIN", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(10.dp))
            ResqTextField(
                value = pin,
                onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8) },
                label = "PIN",
                keyboardType = KeyboardType.NumberPassword,
                visualTransformation = PasswordVisualTransformation()
            )
            Spacer(Modifier.height(14.dp))
            if (uiState.error != null) {
                InfoBanner(uiState.error!!, com.resqnet.ui.components.BannerTone.DANGER)
                Spacer(Modifier.height(10.dp))
            }
            PrimaryAction(
                label = "Unlock RESQNET",
                onClick = { viewModel.login(pin) },
                enabled = pin.length >= 4 && !uiState.busy,
                icon = ResqIcons.Lock
            )
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "This PIN protects the local profile on this phone. It is not an official identity " +
                "check and it does not contact any server.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted
        )
        Spacer(Modifier.height(14.dp))
        StatusRow(role = session.user?.role ?: UserRole.CITIZEN)
    }
}

@Composable
private fun StatusRow(role: UserRole) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceAlt,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ResqIcons.Shield, contentDescription = null, tint = SafeGreen, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Role on this device: ${role.label}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}
