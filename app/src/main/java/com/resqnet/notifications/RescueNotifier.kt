package com.resqnet.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.resqnet.MainActivity
import com.resqnet.R
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.permissions.ResqPermissions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RescueNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: UserPreferences,
    private val alertLedger: SosAlertLedger,
    private val alertFeedback: SosAlertFeedback
) {
    private val _pendingInAppAlerts = MutableStateFlow<List<SosAlertEntity>>(emptyList())

    /** Newly accepted SOS alerts waiting to be shown as a red in-app alert. */
    val pendingInAppAlerts: StateFlow<List<SosAlertEntity>> = _pendingInAppAlerts.asStateFlow()

    fun dismissInAppAlert(alertId: String) {
        _pendingInAppAlerts.update { alerts -> alerts.filterNot { it.id == alertId } }
    }
    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val meshChannel = NotificationChannel(
            CHANNEL_MESH,
            context.getString(R.string.mesh_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.mesh_channel_desc)
            setShowBadge(false)
        }

        val sosChannel = NotificationChannel(
            CHANNEL_SOS,
            context.getString(R.string.sos_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.sos_channel_desc)
            enableVibration(true)
        }

        // New SOS alerts use their own channel. The app plays the bundled alert sound and the
        // emergency vibration pattern itself, so this channel keeps sound/vibration off to avoid
        // double playback. High importance still gives a heads-up alert and lock-screen content.
        val emergencyChannel = NotificationChannel(
            CHANNEL_SOS_EMERGENCY,
            context.getString(R.string.sos_emergency_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.sos_emergency_channel_desc)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }

        val messageChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            context.getString(R.string.messages_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.messages_channel_desc)
        }

        val trackingChannel = NotificationChannel(
            CHANNEL_TRACKING,
            context.getString(R.string.sos_tracking_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.sos_tracking_channel_desc)
            setShowBadge(false)
        }

        manager.createNotificationChannel(meshChannel)
        manager.createNotificationChannel(sosChannel)
        manager.createNotificationChannel(emergencyChannel)
        manager.createNotificationChannel(messageChannel)
        manager.createNotificationChannel(trackingChannel)
    }

    /**
     * Every optional alert is gated by the in-app switch *and* the runtime permission. The
     * foreground-service notification is not gated: Android requires it while the mesh runs.
     */
    private suspend fun canAlert(): Boolean =
        prefs.current().notificationsEnabled && ResqPermissions.canPostNotifications(context)

    /**
     * Visible notification of the ongoing SOS location tracking foreground service.
     * It never alerts: the emergency itself already did. It states the last update and whether
     * the GPS signal is available, so the user always knows tracking is running.
     */
    fun sosTrackingNotification(
        alert: SosAlertEntity?,
        state: com.resqnet.location.SosTrackingState
    ): Notification {
        val category = alert?.category?.label
        val title = if (category != null) "SOS active: $category — location tracking"
        else "SOS location tracking"
        val lastUpdate = state.lastSuccessfulUpdateAt?.let { at ->
            "Last update ${com.resqnet.core.TimeUtil.relative(at)}"
        } ?: "Waiting for a location fix"
        val text = if (state.gpsLost) state.statusText else "$lastUpdate · ${state.statusText}"
        return NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_stat_sos)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(mainIntent())
            .build()
    }

    fun meshForegroundNotification(connectedPeers: Int, modeLabel: String, pending: Int): Notification {
        val content = when {
            connectedPeers > 0 -> "$connectedPeers device(s) connected · $pending queued"
            else -> "Searching for nearby devices · $pending queued"
        }
        return NotificationCompat.Builder(context, CHANNEL_MESH)
            .setSmallIcon(R.drawable.ic_stat_mesh)
            .setContentTitle(context.getString(R.string.mesh_running_title))
            .setContentText(content)
            .setSubText(modeLabel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(mainIntent())
            .build()
    }

    /**
     * Emergency alert for a newly accepted SOS.
     *
     * The alert id is claimed once in the persistent ledger, so duplicate mesh forwarding,
     * retransmission, screen recreation, an activity restart or reloading old rows from the
     * database never replay vibration, sound or notification. The in-app red alert is published
     * even when Android notification permission is denied; the system notification, vibration
     * and bundled sound respect the app notification switch, notification permission, ringer
     * mode and Do Not Disturb.
     */
    suspend fun notifyIncomingSos(alert: SosAlertEntity) {
        ensureChannels()
        if (!SosAlertRules.shouldAlertNewIncoming(alert.id) { alertLedger.claim(it) }) return

        _pendingInAppAlerts.update { current -> (current + alert).takeLast(MAX_PENDING_IN_APP) }

        val preferences = runCatching { prefs.current() }.getOrNull()
        if (preferences?.notificationsEnabled != true) return
        if (!ResqPermissions.canPostNotifications(context)) return
        if (!runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }
                .getOrDefault(false)
        ) return
        // A channel switched off in Android settings is a system restriction: keep the in-app
        // alert, but do not play sound or vibration behind the user's back.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val emergencyChannel = context.getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(CHANNEL_SOS_EMERGENCY)
            if (emergencyChannel?.importance == NotificationManager.IMPORTANCE_NONE) return
        }

        val content = SosAlertRules.content(alert)
        alertFeedback.playIncomingSosAlert()
        notifySafely(sosAlertNotificationId(alert.id), buildSosAlertNotification(alert, content))
    }

    private fun buildSosAlertNotification(
        alert: SosAlertEntity,
        content: SosAlertContent
    ): Notification {
        val pending = sosPendingIntent(alert.id)
        val extras = Bundle().apply {
            putString(EXTRA_SOS_ALERT_ID, alert.id)
            putString(EXTRA_SOS_SENDER, content.sender)
            putLong(EXTRA_SOS_RECEIVED_AT, content.receivedAt)
        }
        return NotificationCompat.Builder(context, CHANNEL_SOS_EMERGENCY)
            .setSmallIcon(R.drawable.ic_stat_sos)
            .setContentTitle(content.title)
            .setContentText(content.shortText())
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.bigText()))
            .setColor(Color.rgb(229, 57, 53))
            .setColorized(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .addAction(R.drawable.ic_stat_sos, context.getString(R.string.sos_view_emergency), pending)
            .addExtras(extras)
            .build()
    }

    private fun sosPendingIntent(alertId: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_SOS_ALERT_ID, alertId)
        }
        return PendingIntent.getActivity(
            context,
            alertId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    suspend fun notifySosAcknowledged(alert: SosAlertEntity, byName: String) {
        if (!canAlert()) return
        notifySafely(
            (alert.id + "ack").hashCode(),
            NotificationCompat.Builder(context, CHANNEL_SOS)
                .setSmallIcon(R.drawable.ic_stat_sos)
                .setContentTitle("SOS acknowledged")
                .setContentText("$byName received your ${alert.category.label.lowercase()} alert")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(mainIntent())
                .build()
        )
    }

    suspend fun notifyBroadcast(broadcast: BroadcastEntity) {
        if (!canAlert()) return
        notifySafely(
            broadcast.id.hashCode(),
            NotificationCompat.Builder(context, CHANNEL_SOS)
                .setSmallIcon(R.drawable.ic_stat_sos)
                .setContentTitle(broadcast.category.label)
                .setContentText(broadcast.content.take(120))
                .setStyle(NotificationCompat.BigTextStyle().bigText(broadcast.content))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(mainIntent())
                .build()
        )
    }

    suspend fun notifyIncomingMessage(senderName: String, body: String, conversationId: String) {
        if (!canAlert()) return
        notifySafely(
            conversationId.hashCode(),
            NotificationCompat.Builder(context, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_stat_mesh)
                .setContentTitle("Message from $senderName")
                .setContentText(body.take(120))
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(mainIntent())
                .build()
        )
    }

    /** Acknowledgement, assignment, status change or rescue note arriving from another device. */
    suspend fun notifyRescueUpdate(key: Int, title: String, text: String, urgent: Boolean) {
        if (!canAlert()) return
        notifySafely(
            key,
            NotificationCompat.Builder(context, if (urgent) CHANNEL_SOS else CHANNEL_MESSAGES)
                .setSmallIcon(if (urgent) R.drawable.ic_stat_sos else R.drawable.ic_stat_mesh)
                .setContentTitle(title)
                .setContentText(text.take(160))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(mainIntent())
                .build()
        )
    }

    /** Silent, low-importance notice so link changes never interrupt the user. */
    suspend fun notifyConnectionChange(peerName: String, connected: Boolean) {
        if (!canAlert()) return
        notifySafely(
            (CONNECTION_NOTIFICATION_ID + peerName.hashCode()),
            NotificationCompat.Builder(context, CHANNEL_MESH)
                .setSmallIcon(R.drawable.ic_stat_mesh)
                .setContentTitle(if (connected) "Device linked" else "Device disconnected")
                .setContentText(
                    if (connected) "$peerName joined the mesh. Queued messages will be sent."
                    else "$peerName left the mesh. Messages stay queued for the next peer."
                )
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(mainIntent())
                .build()
        )
    }

    fun cancel(id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }

    private fun notifySafely(id: Int, notification: Notification) {
        // Explicit check, not just the helper: NotificationManagerCompat throws when the runtime
        // permission is missing on Android 13+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    private fun mainIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_MESH = "resqnet_mesh"
        const val CHANNEL_SOS = "resqnet_sos"
        const val CHANNEL_SOS_EMERGENCY = "resqnet_sos_emergency"
        const val CHANNEL_MESSAGES = "resqnet_messages"
        const val CHANNEL_TRACKING = "resqnet_sos_tracking"
        const val FOREGROUND_ID = 1001
        const val CONNECTION_NOTIFICATION_ID = 2000
        const val SOS_NOTIFICATION_ID_BASE = 5000
        const val EXTRA_SOS_ALERT_ID = "resqnet.sos.alert_id"
        const val EXTRA_SOS_SENDER = "resqnet.sos.sender"
        const val EXTRA_SOS_RECEIVED_AT = "resqnet.sos.received_at"
        private const val MAX_PENDING_IN_APP = 5

        fun sosAlertNotificationId(alertId: String): Int =
            SOS_NOTIFICATION_ID_BASE + (alertId.hashCode() and 0x0FFF)

        fun foregroundNotificationId(): Int = FOREGROUND_ID
    }
}
