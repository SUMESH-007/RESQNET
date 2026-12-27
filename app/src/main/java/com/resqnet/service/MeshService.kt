package com.resqnet.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.resqnet.data.repository.UserRepository
import com.resqnet.data.repository.LocalDataMaintenance
import com.resqnet.data.repository.RetentionRepository
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.notifications.RescueNotifier
import com.resqnet.permissions.ResqPermissions
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Hosts [MeshNetworkManager] in a foreground service so the mesh keeps forwarding messages while
 * the UI is not visible. Android still restricts background listening on some OEM builds; that
 * limitation is documented in DEVELOPMENT_STATUS.md.
 */
@AndroidEntryPoint
class MeshService : Service() {

    @Inject
    lateinit var mesh: MeshNetworkManager

    @Inject
    lateinit var notifier: RescueNotifier

    @Inject
    lateinit var userRepository: UserRepository

    @Inject
    lateinit var maintenance: LocalDataMaintenance

    @Inject
    lateinit var retention: RetentionRepository

    @Inject
    lateinit var sosTracking: com.resqnet.location.SosTrackingManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var stateJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        notifier.ensureChannels()
        startForegroundSafely()

        scope.launch {
            val session = userRepository.session.first()
            if (!session.isRegistered) {
                stopSelf()
                return@launch
            }
            // Non-destructive startup maintenance: re-encrypt legacy plaintext rows, then apply the
            // user's retention setting (a no-op unless they explicitly chose a period).
            runCatching { maintenance.ensureEncryptedContent() }
            runCatching { retention.apply() }
            // Process recovery: if an SOS raised on this device is still open, resume its location
            // tracking and foreground notification without waiting for the user to open a screen.
            runCatching {
                sosTracking.resumeIfActive()
                if (sosTracking.state.value.tracking) {
                    com.resqnet.service.SosTrackingService.start(this@MeshService)
                }
            }
            mesh.start()
            stateJob = scope.launch {
                mesh.state.collect { state ->
                    val modeLabel = when (state.mode) {
                        com.resqnet.data.model.MeshMode.OPERATIONAL -> "Mesh operational"
                        com.resqnet.data.model.MeshMode.SEARCHING -> "Searching for devices"
                        com.resqnet.data.model.MeshMode.READY -> "Ready · no peer connected"
                        com.resqnet.data.model.MeshMode.PERMISSION_REQUIRED -> "Permissions required"
                        com.resqnet.data.model.MeshMode.DEGRADED -> "Radio unavailable"
                        com.resqnet.data.model.MeshMode.STOPPED -> "Mesh stopped"
                    }
                    runCatching {
                        ServiceCompat.startForeground(
                            this@MeshService,
                            RescueNotifier.foregroundNotificationId(),
                            notifier.meshForegroundNotification(
                                connectedPeers = state.connectedDeviceCount,
                                modeLabel = modeLabel,
                                pending = state.pendingEnvelopes
                            ),
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                            } else {
                                0
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        stateJob?.cancel()
        // The service scope is cancelled at the end of this method, so the shutdown must not be a
        // coroutine on it: it would be cancelled before it could close the sockets and receivers.
        runBlocking {
            withTimeoutOrNull(SHUTDOWN_TIMEOUT_MS) { runCatching { mesh.stop() } }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely() {
        val notification = notifier.meshForegroundNotification(
            connectedPeers = 0,
            modeLabel = "Starting mesh",
            pending = 0
        )
        runCatching {
            ServiceCompat.startForeground(
                this,
                RescueNotifier.foregroundNotificationId(),
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                } else {
                    0
                }
            )
        }.onFailure { Log.w(TAG, "Foreground start failed: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val TAG = "MeshService"
        private const val SHUTDOWN_TIMEOUT_MS = 3_000L

        fun startIntent(context: Context): Intent = Intent(context, MeshService::class.java)

        fun stopIntent(context: Context): Intent = Intent(context, MeshService::class.java)

        fun startIfPermitted(context: Context) {
            if (ResqPermissions.missingMeshPermissions(context).isNotEmpty()) return
            runCatching {
                // startForegroundService only exists from API 26; minSdk is 24.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(startIntent(context))
                } else {
                    context.startService(startIntent(context))
                }
            }
        }
    }
}
