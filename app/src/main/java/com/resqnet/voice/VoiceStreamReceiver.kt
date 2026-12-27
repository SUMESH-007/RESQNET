package com.resqnet.voice

/** Result of checking one incoming voice packet against the stream state. */
data class VoiceReceipt(
    val play: Boolean,
    val startsSession: Boolean = false,
    val droppedFrames: Int = 0,
    val reason: String? = null
)

/**
 * Sequence and session rules for incoming live voice.
 *
 * Each push-to-talk press is a new session, so a later press must not be dropped just because its
 * sequence starts at 0 again. Within one session, repeated or older frames are dropped and gaps are
 * counted as lost frames but still played: ADPCM blocks are independent, so a lost block does not
 * corrupt the next one.
 */
class VoiceStreamReceiver {
    private var currentSession: Int = Int.MIN_VALUE
    private var lastSequence: Int = -1

    @Synchronized
    fun reset() {
        currentSession = Int.MIN_VALUE
        lastSequence = -1
    }

    @Synchronized
    fun onPacket(sessionId: Int, sequence: Int, first: Boolean): VoiceReceipt {
        val newSession = sessionId != currentSession
        val restartedSession = first && sequence == 0
        if (newSession && !restartedSession) {
            return VoiceReceipt(
                play = false,
                droppedFrames = 1,
                reason = "Frame from an unknown session without its first block"
            )
        }
        if (newSession || restartedSession) {
            currentSession = sessionId
            lastSequence = sequence
            return VoiceReceipt(play = true, startsSession = true)
        }
        if (sequence <= lastSequence) {
            return VoiceReceipt(play = false, droppedFrames = 1, reason = "Repeated or older frame")
        }
        val gap = if (lastSequence >= 0) (sequence - lastSequence - 1).coerceAtLeast(0) else 0
        lastSequence = sequence
        return VoiceReceipt(play = true, droppedFrames = gap)
    }
}
