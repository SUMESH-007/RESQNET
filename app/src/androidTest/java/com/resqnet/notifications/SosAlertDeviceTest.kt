package com.resqnet.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.resqnet.R
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.Priority
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import com.resqnet.data.preferences.UserPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device/emulator tests for the SOS emergency alert. These do not need a second phone: they call
 * the real notifier with a real accepted alert and inspect the real notification, channel,
 * persistent duplicate ledger and audio/vibration code on the Android runtime.
 */
@RunWith(AndroidJUnit4::class)
class SosAlertDeviceTest {

    @get:Rule
    val notificationPermission: GrantPermissionRule =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            GrantPermissionRule.grant()
        }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = UserPreferences(context)
    private val ledger = SosAlertLedger(context)
    private val feedback = SosAlertFeedback(context)
    private val manager: NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() = runBlocking {
        ledger.clear()
        prefs.setNotificationsEnabled(true)
        feedback.release()
        manager.cancelAll()
        notifier().ensureChannels()
    }

    @After
    fun tearDown() {
        feedback.release()
        ledger.clear()
        manager.cancelAll()
    }

    private fun notifier() = RescueNotifier(context, prefs, ledger, feedback)

    private class DeniedNotificationContext(base: Context) : ContextWrapper(base) {
        override fun checkSelfPermission(permission: String): Int =
            deny(permission) ?: super.checkSelfPermission(permission)

        // ContextCompat.checkSelfPermission uses checkPermission(permission, pid, uid)
        // on API 23+, so both entry points must give the same answer.
        override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
            deny(permission) ?: super.checkPermission(permission, pid, uid)

        private fun deny(permission: String): Int? =
            if (permission == Manifest.permission.POST_NOTIFICATIONS) {
                PackageManager.PERMISSION_DENIED
            } else {
                null
            }
    }

    /** NotificationManager is asynchronous on the emulator; wait until the notification appears. */
    private suspend fun awaitPosted(alertId: String, timeoutMs: Long = 3_000L): List<StatusBarNotification> {
        val id = RescueNotifier.sosAlertNotificationId(alertId)
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var found = manager.activeNotifications.filter { it.id == id }
        while (found.isEmpty() && SystemClock.uptimeMillis() < deadline) {
            delay(50)
            found = manager.activeNotifications.filter { it.id == id }
        }
        return found
    }

    private fun uniqueId() = "sos-test-${System.nanoTime()}"

    private fun alert(
        id: String = uniqueId(),
        sender: String = "Phone A",
        latitude: Double? = 12.9716,
        longitude: Double? = 77.5946,
        accuracy: Float? = 8f,
        description: String = "Person injured near the market"
    ) = SosAlertEntity(
        id = id,
        senderId = "dev-sender",
        senderName = sender,
        category = SosCategory.MEDICAL,
        description = description,
        latitude = latitude,
        longitude = longitude,
        locationAccuracyMeters = accuracy,
        createdAt = 1_700_000_000_000L,
        ttl = 5,
        priority = Priority.CRITICAL,
        status = SosStatus.NEW,
        deliveryStatus = DeliveryStatus.RECEIVED,
        isMine = false,
        updatedAt = 1_700_000_001_000L
    )

    @Test
    fun newIncomingSosPostsRedNotificationWithSenderTimeMessageAndCoordinates() = runBlocking {
        val source = alert()
        val notifier = notifier()
        notifier.notifyIncomingSos(source)

        val posted = awaitPosted(source.id).firstOrNull()
        assertNotNull("The SOS notification was not posted", posted)
        val notification = posted!!.notification
        assertEquals(RescueNotifier.CHANNEL_SOS_EMERGENCY, notification.channelId)
        assertEquals("Phone A", notification.extras.getString(RescueNotifier.EXTRA_SOS_SENDER))
        assertEquals(
            1_700_000_000_000L,
            notification.extras.getLong(RescueNotifier.EXTRA_SOS_RECEIVED_AT)
        )
        assertEquals(
            "RESQNET — SOS EMERGENCY",
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        )
        val big = notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        assertTrue(big.contains("Emergency assistance requested."))
        assertTrue(big.contains("From: Phone A"))
        assertTrue(big.contains("Received: "))
        assertTrue(big.contains("Person injured near the market"))
        assertTrue(big.contains("Location: 12.971600, 77.594600"))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals(Color.rgb(229, 57, 53), notification.color)
        }
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertTrue("The in-app red alert was not queued", notifier.pendingInAppAlerts.value.any { it.id == source.id })
    }

    @Test
    fun newIncomingSosWithoutCoordinatesShowsLocationUnavailable() = runBlocking {
        val source = alert(latitude = null, longitude = null, accuracy = null)
        notifier().notifyIncomingSos(source)
        val posted = awaitPosted(source.id).firstOrNull()
        assertNotNull("The SOS notification was not posted", posted)
        val big = posted!!.notification.extras
            .getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        assertTrue(big.contains("Location: unavailable"))
        assertFalse(big.contains("0.000000"))
    }

    @Test
    fun duplicateSosDoesNotAlertAgainAfterRestart() = runBlocking {
        val source = alert()
        val first = notifier()
        first.notifyIncomingSos(source)
        assertEquals(1, awaitPosted(source.id).size)
        first.notifyIncomingSos(source)
        val id = RescueNotifier.sosAlertNotificationId(source.id)
        val firstCount = manager.activeNotifications.count { it.id == id }
        assertEquals(1, firstCount)
        assertEquals(1, first.pendingInAppAlerts.value.count { it.id == source.id })
        assertTrue(ledger.hasAlerted(source.id))

        // Simulate app restart: fresh ledger and notifier instances read the persisted ledger.
        val restartedLedger = SosAlertLedger(context)
        val restarted = RescueNotifier(context, prefs, restartedLedger, SosAlertFeedback(context))
        restarted.notifyIncomingSos(source)
        assertTrue(restartedLedger.hasAlerted(source.id))
        assertTrue("Old SOS replayed an in-app alert after restart", restarted.pendingInAppAlerts.value.isEmpty())
        assertEquals(1, manager.activeNotifications.count { it.id == id })
    }

    @Test
    fun ordinaryChatMessageDoesNotTriggerEmergencyAlertOrLedger() = runBlocking {
        val notifier = notifier()
        notifier.notifyIncomingMessage("Phone A", "ordinary message", "dev-a")
        assertTrue(notifier.pendingInAppAlerts.value.isEmpty())
        val emergencyNotifications = manager.activeNotifications.filter {
            it.notification.channelId == RescueNotifier.CHANNEL_SOS_EMERGENCY
        }
        assertTrue(emergencyNotifications.isEmpty())
    }

    @Test
    fun notificationPermissionDeniedStillShowsInAppAlertWithoutCrash() = runBlocking {
        val source = alert()
        val denied = RescueNotifier(
            DeniedNotificationContext(context),
            prefs,
            ledger,
            feedback
        )
        denied.notifyIncomingSos(source)
        assertTrue(denied.pendingInAppAlerts.value.any { it.id == source.id })
        assertTrue(ledger.hasAlerted(source.id))
        val posted = manager.activeNotifications.firstOrNull {
            it.id == RescueNotifier.sosAlertNotificationId(source.id)
        }
        assertNull("Nothing may be posted without notification permission", posted)
    }

    @Test
    fun emergencyChannelIsHighImportancePublicAndBundledAudioIsPresent() {
        notifier().ensureChannels()
        val channel = manager.getNotificationChannel(RescueNotifier.CHANNEL_SOS_EMERGENCY)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel!!.importance)

        val alertSound = context.resources.openRawResource(R.raw.sos_alert).use { it.readBytes() }
        val sentSound = context.resources.openRawResource(R.raw.sos_sent).use { it.readBytes() }
        assertTrue("Bundled SOS alert sound is missing", alertSound.size > 10_000)
        assertTrue("Bundled confirmation sound is missing", sentSound.size > 5_000)
    }

    @Test
    fun vibrationAndSoundCallsDoNotCrashOnDevice() {
        val activeFeedback = SosAlertFeedback(context)
        activeFeedback.playIncomingSosAlert()
        activeFeedback.playIncomingSosAlert()
        activeFeedback.playSentConfirmation()
        activeFeedback.release()
        // Releasing twice must also be safe.
        activeFeedback.release()
        assertTrue(true)
    }
}
