package com.resqnet.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.app.NotificationManager
import android.util.Log
import com.resqnet.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays the bundled emergency alert sound and the emergency vibration pattern.
 *
 * The sound is a short synthetic tone in `res/raw` (no network, no copyrighted siren). One
 * MediaPlayer instance is kept and released before a new tone starts, so repeated alerts never
 * overlap. Silent mode, vibrate-only mode, Do Not Disturb and missing vibration hardware are
 * respected through [SosAlertRules]; the phone's system settings are never bypassed.
 */
@Singleton
class SosAlertFeedback @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val audioLock = Any()
    private var player: MediaPlayer? = null

    /** New incoming SOS: distinct vibration pattern + short emergency tone. */
    fun playIncomingSosAlert() {
        val ringer = ringerState()
        val dnd = isDndActive()
        if (SosAlertRules.shouldVibrate(ringer, hasVibrator(), dnd)) {
            vibrate(SosAlertRules.EMERGENCY_VIBRATION_TIMINGS)
        }
        if (SosAlertRules.shouldPlaySound(ringer, dnd)) {
            playSound(R.raw.sos_alert, SosAlertRules.ALERT_SOUND_VOLUME)
        }
    }

    /** Sender confirmation: short vibration and a soft two-note acknowledgement. */
    fun playSentConfirmation() {
        val ringer = ringerState()
        val dnd = isDndActive()
        if (SosAlertRules.shouldVibrate(ringer, hasVibrator(), dnd)) {
            vibrate(SosAlertRules.CONFIRM_VIBRATION_TIMINGS)
        }
        if (SosAlertRules.shouldPlaySound(ringer, dnd)) {
            playSound(R.raw.sos_sent, SosAlertRules.CONFIRM_SOUND_VOLUME)
        }
    }

    /** Stops any playing alert and releases the player. Safe to call at any time. */
    fun release() {
        synchronized(audioLock) { stopLocked() }
    }

    private fun playSound(resourceId: Int, volume: Float) {
        synchronized(audioLock) {
            runCatching {
                stopLocked()
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val created = MediaPlayer.create(
                    context,
                    resourceId,
                    attributes,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )
                if (created == null) {
                    Log.w(TAG, "Alert sound could not be prepared")
                    return
                }
                created.setVolume(volume, volume)
                created.setOnCompletionListener { finished ->
                    synchronized(audioLock) {
                        if (player === finished) {
                            runCatching { finished.release() }
                            player = null
                        }
                    }
                }
                created.setOnErrorListener { failed, what, extra ->
                    synchronized(audioLock) {
                        if (player === failed) {
                            runCatching { failed.release() }
                            player = null
                        }
                    }
                    Log.w(TAG, "Alert sound playback failed ($what/$extra)")
                    true
                }
                player = created
                created.start()
            }.onFailure { error ->
                stopLocked()
                Log.w(TAG, "Alert sound failed: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun stopLocked() {
        val current = player
        player = null
        if (current != null) {
            runCatching { if (current.isPlaying) current.stop() }
            runCatching { current.release() }
        }
    }

    private fun vibrate(timings: LongArray) {
        val device = vibrator() ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                device.vibrate(
                    VibrationEffect.createWaveform(timings, SosAlertRules.VIBRATION_REPEAT)
                )
            } else {
                @Suppress("DEPRECATION")
                device.vibrate(timings, SosAlertRules.VIBRATION_REPEAT)
            }
        }.onFailure { error ->
            Log.w(TAG, "Vibration failed: ${error.javaClass.simpleName}")
        }
    }

    private fun vibrator(): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun hasVibrator(): Boolean = runCatching { vibrator()?.hasVibrator() == true }.getOrDefault(false)

    private fun ringerState(): SosRingerState = runCatching {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> SosRingerState.SILENT
            AudioManager.RINGER_MODE_VIBRATE -> SosRingerState.VIBRATE
            else -> SosRingerState.NORMAL
        }
    }.getOrDefault(SosRingerState.NORMAL)

    private fun isDndActive(): Boolean = runCatching {
        val manager = context.getSystemService(NotificationManager::class.java)
        val filter = manager?.currentInterruptionFilter
        filter != null && filter != NotificationManager.INTERRUPTION_FILTER_ALL
    }.getOrDefault(false)

    private companion object {
        const val TAG = "SosAlertFeedback"
    }
}
