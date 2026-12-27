package com.resqnet.ui.navigation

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.resqnet.location.LocationTarget
import com.resqnet.permissions.ResqPermissions
import com.resqnet.service.MeshService
import com.resqnet.ui.components.BundledMapBanner
import com.resqnet.ui.components.SosAlertHostViewModel
import com.resqnet.ui.components.SosEmergencyOverlay
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.screens.auth.LoginScreen
import com.resqnet.ui.screens.auth.OnboardingScreen
import com.resqnet.ui.screens.auth.RegisterScreen
import com.resqnet.ui.screens.auth.SessionViewModel
import com.resqnet.ui.screens.auth.SplashScreen
import com.resqnet.ui.screens.broadcast.BroadcastScreen
import com.resqnet.ui.screens.chat.ChatConversationRules
import com.resqnet.ui.screens.chat.ChatScreen
import com.resqnet.ui.screens.chat.ConversationsScreen
import com.resqnet.ui.screens.home.HomeScreen
import com.resqnet.ui.screens.info.AboutScreen
import com.resqnet.ui.screens.info.NotificationsScreen
import com.resqnet.ui.screens.info.PrivacyScreen
import com.resqnet.ui.screens.location.LocationDetailScreen
import com.resqnet.ui.screens.rescue.RescueScreen
import com.resqnet.ui.screens.safety.SafetyScreen
import com.resqnet.ui.screens.map.BundledMapViewModel
import com.resqnet.ui.screens.map.MapScreen
import com.resqnet.ui.screens.network.BluetoothScreen
import com.resqnet.ui.screens.network.DevicesScreen
import com.resqnet.ui.screens.network.MeshStatusScreen
import com.resqnet.ui.screens.network.WifiDirectScreen
import com.resqnet.ui.screens.profile.ProfileScreen
import com.resqnet.ui.screens.settings.SettingsScreen
import com.resqnet.ui.screens.sos.SosAlertDetailScreen
import com.resqnet.ui.screens.sos.SosCategoriesScreen
import com.resqnet.ui.screens.sos.SosHistoryScreen
import com.resqnet.ui.screens.sos.SosScreen
import com.resqnet.ui.screens.voice.WalkieTalkieScreen
import com.resqnet.ui.screens.voice.WalkieTalkieViewModel
import com.resqnet.ui.theme.CardSurface
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted

/**
 * Root gate: splash → onboarding → registration → login → main shell.
 * The mesh foreground service is started only once a profile is unlocked and the radio permissions
 * exist, so the app never shows a permanent notification before it can do anything.
 */
@Composable
fun ResqRoot() {
    val sessionViewModel: SessionViewModel = hiltViewModel()
    val session by sessionViewModel.session.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var splashFinished by remember { mutableStateOf(false) }
    var showRegister by remember { mutableStateOf(false) }

    // Progress and result of the bundled Coimbatore offline map setup, shown over any screen.
    val bundledViewModel: BundledMapViewModel = hiltViewModel()
    val bundled by bundledViewModel.state.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        when {
            !splashFinished -> SplashScreen(onFinished = { splashFinished = true })

            session.isLoggedIn -> {
                // The mesh must start whenever this device is allowed to use the radios, not only once
                // at login: permissions can be granted later (from this screen or in Android settings)
                // and the service can be stopped by the system. Every return to the foreground re-checks.
                var resumeTick by remember { mutableIntStateOf(0) }
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) resumeTick++
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                LaunchedEffect(session.user?.userId, resumeTick) {
                    if (ResqPermissions.missingMeshPermissions(context).isEmpty()) {
                        MeshService.startIfPermitted(context)
                    }
                }
                MainShell()
            }

            !session.isRegistered -> {
                if (showRegister) {
                    RegisterScreen(viewModel = sessionViewModel, onBack = { showRegister = false })
                } else {
                    OnboardingScreen(onGetStarted = { showRegister = true })
                }
            }

            else -> LoginScreen(viewModel = sessionViewModel)
        }

        if (bundled.isWorking || bundled.message != null) {
            BundledMapBanner(
                state = bundled,
                onRetry = bundledViewModel::retry,
                onDismiss = bundledViewModel::dismissMessage,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

@Composable
fun MainShell() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Four essential destinations only. Bluetooth and Wi-Fi Direct live inside Nearby devices,
    // SOS history is reached from SOS, and profile/settings sit behind the Home header.
    val openSosAlertId by PendingNavigation.openSosAlertId.collectAsStateWithLifecycle()
    LaunchedEffect(openSosAlertId) {
        val alertId = openSosAlertId ?: return@LaunchedEffect
        PendingNavigation.consumeOpenSos()
        navController.navigate(Routes.sosAlert(alertId))
    }

    val sosHostViewModel: SosAlertHostViewModel = hiltViewModel()
    val pendingSosAlerts by sosHostViewModel.alerts.collectAsStateWithLifecycle()

    val tabs = remember {
        listOf(
            Tab(Routes.HOME, "Home", ResqIcons.Shield),
            Tab(Routes.DEVICES, "Nearby", ResqIcons.Devices),
            Tab(Routes.CHATS, "Chat", ResqIcons.Chat),
            Tab(Routes.SOS, "SOS", ResqIcons.Sos)
        )
    }

    Box(Modifier.fillMaxSize()) {
        ResqNavHost(navController = navController)

        val currentAlert = pendingSosAlerts.firstOrNull()
        if (currentAlert != null) {
            SosEmergencyOverlay(
                alert = currentAlert,
                onViewEmergency = {
                    sosHostViewModel.dismiss(currentAlert.id)
                    navController.navigate(Routes.sosAlert(currentAlert.id))
                },
                onDismiss = { sosHostViewModel.dismiss(currentAlert.id) }
            )
        }

        if (currentRoute in tabs.map { it.route }) {
            Surface(
                color = CardSurface,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        Column(
                            modifier = Modifier
                                .clickable {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) SafeGreen else TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) SafeGreen else TextMuted
                            )
                            Spacer(Modifier.height(2.dp))
                            Box(
                                Modifier
                                    .size(width = 16.dp, height = 2.dp)
                                    .background(
                                        if (selected) SafeGreen else androidx.compose.ui.graphics.Color.Transparent
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ResqNavHost(navController: NavHostController) {
    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                viewModel = hiltViewModel(),
                onNavigate = { route -> navController.navigate(route) }
            )
        }

        composable(Routes.CHATS) {
            ConversationsScreen(
                viewModel = hiltViewModel(),
                onOpenChat = { peerId -> navController.navigate(Routes.chat(peerId)) }
            )
        }

        // The argument has a default and a declared type, so a restored or malformed route opens the
        // broadcast channel instead of failing to match any destination.
        composable(
            route = Routes.CHAT,
            arguments = listOf(
                navArgument("peerId") {
                    type = NavType.StringType
                    defaultValue = ChatConversationRules.BROADCAST_KEY
                }
            )
        ) {
            ChatScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onOpenLocation = { target -> navController.navigate(Routes.location(target)) }
            )
        }

        composable(Routes.DEVICES) {
            DevicesScreen(
                viewModel = hiltViewModel(),
                onNavigate = { route -> navController.navigate(route) }
            )
        }

        composable(Routes.BLUETOOTH) {
            BluetoothScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.WIFI_DIRECT) {
            WifiDirectScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.MESH) {
            MeshStatusScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.RESCUE) {
            RescueScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SAFETY) {
            SafetyScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.BROADCAST) {
            BroadcastScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.WALKIE_TALKIE) {
            WalkieTalkieScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SOS) {
            SosScreen(
                viewModel = hiltViewModel(),
                onOpenCategories = { navController.navigate(Routes.SOS_CATEGORIES) },
                onOpenHistory = { navController.navigate(Routes.SOS_HISTORY) },
                onOpenMap = { navController.navigate(Routes.MAP) }
            )
        }

        composable(Routes.SOS_CATEGORIES) {
            SosCategoriesScreen(
                onBack = { navController.popBackStack() },
                onComposeSos = { navController.popBackStack() }
            )
        }

        composable(Routes.SOS_HISTORY) {
            SosHistoryScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onOpenLocation = { target -> navController.navigate(Routes.location(target)) }
            )
        }

        composable(
            route = Routes.SOS_ALERT,
            arguments = listOf(
                navArgument("alertId") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) {
            SosAlertDetailScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onOpenLocation = { target -> navController.navigate(Routes.location(target)) }
            )
        }

        composable(Routes.MAP) {
            MapScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onOpenOfflineMaps = { navController.navigate(Routes.OFFLINE_MAPS) },
                onOpenLocation = { target -> navController.navigate(Routes.location(target)) }
            )
        }

        composable(Routes.OFFLINE_MAPS) {
            com.resqnet.ui.screens.map.OfflineMapsScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.LOCATION,
            arguments = listOf(
                navArgument(LocationTarget.ARG_LATITUDE) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(LocationTarget.ARG_LONGITUDE) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(LocationTarget.ARG_ACCURACY) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(LocationTarget.ARG_FIX_TIME) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(LocationTarget.ARG_OWNER) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(LocationTarget.ARG_SOURCE) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(LocationTarget.ARG_STALE) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(LocationTarget.ARG_EMERGENCY_ID) { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) {
            LocationDetailScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onOpenOfflineMaps = { navController.navigate(Routes.OFFLINE_MAPS) },
                onOpenMap = { navController.navigate(Routes.MAP) }
            )
        }

        composable(Routes.NOTIFICATIONS) {
            NotificationsScreen(viewModel = hiltViewModel(), onBack = { navController.popBackStack() })
        }

        composable(Routes.PROFILE) {
            ProfileScreen(viewModel = hiltViewModel(), onBack = { navController.popBackStack() })
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onOpenProfile = { navController.navigate(Routes.PROFILE) },
                onOpenPrivacy = { navController.navigate(Routes.PRIVACY) },
                onOpenAbout = { navController.navigate(Routes.ABOUT) }
            )
        }

        composable(Routes.PRIVACY) {
            PrivacyScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
    }
}
