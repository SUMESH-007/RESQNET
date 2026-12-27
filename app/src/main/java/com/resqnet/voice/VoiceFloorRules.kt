package com.resqnet.voice

/** Who currently holds the channel. Half-duplex: only one device talks at a time. */
enum class VoiceFloor {
    /** Nobody is talking on this channel. */
    IDLE,

    /** This device holds the floor and is transmitting. */
    MINE,

    /** The selected peer is transmitting. */
    THEIRS
}

/**
 * Floor control for a half-duplex channel.
 *
 * There is no central base station, so the rule is time based and local: a device may take the
 * channel only when it has not heard the peer for [TAIL_MS]. Taking the floor while the peer is
 * still talking would overlap two voices, so that press is refused with an explanation instead of
 * being silently dropped.
 *
 * The class is pure: no Android, no audio, no clock. The caller passes the current time, so the
 * rules are unit tested.
 */
class VoiceFloorController(
    private val tailMs: Long = TAIL_MS
) {
    var floor: VoiceFloor = VoiceFloor.IDLE
        private set

    private var lastRemoteAudioAt: Long = 0L
    private var lastLocalAudioAt: Long = 0L

    /** True only after this device has heard the peer at least once on this channel. */
    private var heardRemote = false

    fun canPress(now: Long): Boolean {
        if (floor == VoiceFloor.THEIRS) return false
        // A channel that was never used is free; the tail only applies after real audio arrived.
        if (!heardRemote) return true
        return now - lastRemoteAudioAt >= tailMs
    }

    /** @return true when this device now holds the floor. */
    fun onPress(now: Long): Boolean {
        if (!canPress(now)) return false
        floor = VoiceFloor.MINE
        lastLocalAudioAt = now
        return true
    }

    fun onRelease() {
        if (floor == VoiceFloor.MINE) floor = VoiceFloor.IDLE
    }

    /** Called for every valid frame that was received from the peer. */
    fun onRemoteAudio(now: Long) {
        lastRemoteAudioAt = now
        heardRemote = true
        // A peer that starts talking ends a local transmission: overlapping audio is never useful.
        floor = VoiceFloor.THEIRS
    }

    /** Called for every frame this device sent, so the UI can show the channel as busy. */
    fun onLocalAudio(now: Long) {
        lastLocalAudioAt = now
        if (floor == VoiceFloor.IDLE) floor = VoiceFloor.MINE
    }

    /** Expires the "peer is talking" state after the tail time without audio. */
    fun tick(now: Long) {
        if (floor == VoiceFloor.THEIRS && now - lastRemoteAudioAt >= tailMs) {
            floor = VoiceFloor.IDLE
        }
    }

    fun reset() {
        floor = VoiceFloor.IDLE
        lastRemoteAudioAt = 0L
        lastLocalAudioAt = 0L
        heardRemote = false
    }

    companion object {
        /** How long after the last received frame the channel still counts as busy. */
        const val TAIL_MS = 1_200L
    }
}
