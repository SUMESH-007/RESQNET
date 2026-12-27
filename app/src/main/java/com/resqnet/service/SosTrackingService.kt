package com.resqnet.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.resqnet.data.repository.SosRepository
import com.resqnet.location.SosTrackingManager
import com.resqnet.location.SosTrackingState
import com.resqnet.notifications.RescueNotifier
import com.resqnet.permissions.ResqPermissions
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps SOS location tracking alive while the app is in the background.
 *
 * The service only holds the process in the foreground and shows a visible notification with the
 * tracking state. The tracking loop itself lives in [SosTrackingManager]. The service stops itself
 * when no SOS is being tracked, and Android's own background limits are respected: it is started
 * from the foreground when an SOS is raised or when the app resumes with an open SOS.
 */
@AndroidEntryPoint
class SosTrackingService : Service() {

    @Inject
    lateinit var tracker: SosTrackingManager

    @Inject
    lateinit var notifier: RescueNotifier

    @Inject
    lateinit var sosRepository: SosRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var stateJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        notifier.ensureChannels()
        startForegroundSafely(SosTrackingState())
        scope.launch {
            runCatching { tracker.resumeIfActive() }
            stateJob = scope.launch {
                tracker.state.collect { state ->
                    val alert = state.alertId?.let { id ->
                        runCatching { sosRepository.getById(id) }.getOrNull()
                    }
                    runCatching {
                        ServiceCompat.startForeground(
                            this@SosTrackingService,
                            TRACKING_NOTIFICATION_ID,
                            notifier.sosTrackingNotification(alert, state),
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                            } else {
                                0
                            }
                        )
                    }.onFailure { Log.w(TAG, "Tracking notification update failed: ${it.javaClass.simpleName}") }
                    if (!state.tracking) {
                        ServiceCompat.stopForeground(this@SosTrackingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scope.launch { runCatching { tracker.resumeIfActive() } }
        return START_STICKY
    }

    override fun onDestroy() {
        stateJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely(state: SosTrackingState) {
        val notification = runCatching { notifier.sosTrackingNotification(null, state) }.getOrNull() ?: return
        runCatching {
            ServiceCompat.startForeground(
                this,
                TRACKING_NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    0
                }
            )
        }.onFailure {
            // A missing location permission forbids a location-type foreground service on some
            // builds. The tracking loop still marks GPS as lost; do not crash the app.
            Log.w(TAG, "Tracking foreground start failed: ${it.javaClass.simpleName}")
            runCatching { stopSelf() }
        }
    }

    companion object {
        private const val TAG = "SosTrackingService"
        const val TRACKING_NOTIFICATION_ID = 1002

        /** Starts the foreground tracking service. Needs the location permission to be allowed. */
        fun start(context: Context) {
            if (!ResqPermissions.hasLocationPermission(context)) return
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, SosTrackingService::class.java)
                )
            }.onFailure { Log.w(TAG, "Tracking service could not start: ${it.javaClass.simpleName}") }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, SosTrackingService::class.java)) }
        }
    }
}
