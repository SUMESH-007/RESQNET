package com.resqnet.bluetooth

/**
 * Decides whether a device Android reported over Bluetooth Classic can join a RESQNET mesh.
 *
 * RESQNET needs its own RFCOMM service on the remote device. Bluetooth Classic cannot advertise a
 * service before a connection attempt, so this filter removes only devices whose Bluetooth class or
 * name makes a RESQNET peer impossible (headsets, speakers, car kits, keyboards, mice, controllers,
 * cameras, wearables, toys, health devices) and flags iPhones/iPads, whose platform exposes no
 * RFCOMM service that RESQNET could use.
 *
 * Everything else stays listed as a *candidate* and is only trusted after the authenticated
 * handshake in [com.resqnet.mesh.PeerLink] succeeds. An open socket is never treated as proof that
 * a device is a RESQNET peer.
 */
object BluetoothPeerFilter {

    enum class Verdict {
        /** A phone or computer; may run RESQNET, which the handshake has to confirm. */
        PEER_CANDIDATE,

        /** iOS: Bluetooth Classic RFCOMM is not available to third-party apps on that platform. */
        UNSUPPORTED_PLATFORM,

        /** Can never be a RESQNET peer (audio, input, imaging, wearable, toy, health). */
        NOT_A_PEER_DEVICE
    }

    // android.bluetooth.BluetoothClass.Device.Major values, kept as plain Ints so the decision can be
    // unit-tested without Android.
    const val MAJOR_MISC = 0x0000
    const val MAJOR_COMPUTER = 0x0100
    const val MAJOR_PHONE = 0x0200
    const val MAJOR_NETWORKING = 0x0300
    const val MAJOR_AUDIO_VIDEO = 0x0400
    const val MAJOR_PERIPHERAL = 0x0500
    const val MAJOR_IMAGING = 0x0600
    const val MAJOR_WEARABLE = 0x0700
    const val MAJOR_TOY = 0x0800
    const val MAJOR_HEALTH = 0x0900

    private val UNUSABLE_MAJOR_CLASSES = setOf(
        MAJOR_AUDIO_VIDEO,
        MAJOR_PERIPHERAL,
        MAJOR_IMAGING,
        MAJOR_WEARABLE,
        MAJOR_TOY,
        MAJOR_HEALTH
    )

    private val IOS_NAME_HINTS = listOf("iphone", "ipad", "ipod", "apple")

    /**
     * Many bonded accessories report major class MISC (0) instead of their real class, so an earbud
     * could pass the class test. These name hints close that gap; a phone name never contains them.
     */
    private val ACCESSORY_NAME_HINTS = listOf(
        "buds", "earbud", "airpod", "headset", "head phone", "headphone", "earphone",
        "speaker", "soundbar", "sound bar", "beats", "jabra", "bose", "jbl", "soundcore",
        "sennheiser", "wh-1000", "wf-1000", "wh-ch", "freebuds", "carkit", "car kit",
        "handsfree", "hands-free", "gamepad", "controller", "keyboard", "mouse",
        "smartwatch", "smart band", "fitness band", "mi band", "amazfit", "garmin", "fitbit"
    )

    /** BluetoothClass.getMajorDeviceClass() without depending on the Android framework. */
    fun majorClass(deviceClass: Int): Int = deviceClass and 0x1F00

    fun looksLikeIos(name: String?): Boolean {
        val lowered = name?.lowercase() ?: return false
        return IOS_NAME_HINTS.any { lowered.contains(it) }
    }

    fun looksLikeAccessory(name: String?): Boolean {
        val lowered = name?.lowercase() ?: return false
        return ACCESSORY_NAME_HINTS.any { lowered.contains(it) }
    }

    fun verdict(name: String?, deviceClass: Int): Verdict {
        if (majorClass(deviceClass) in UNUSABLE_MAJOR_CLASSES) return Verdict.NOT_A_PEER_DEVICE
        if (looksLikeIos(name)) return Verdict.UNSUPPORTED_PLATFORM
        // Only used when the class says nothing useful. A phone or computer that reports its real
        // class is never rejected by its name.
        if (majorClass(deviceClass) !in setOf(MAJOR_PHONE, MAJOR_COMPUTER) && looksLikeAccessory(name)) {
            return Verdict.NOT_A_PEER_DEVICE
        }
        return Verdict.PEER_CANDIDATE
    }

    /** Only a candidate may be offered a Connect action. */
    fun canConnect(verdict: Verdict): Boolean = verdict == Verdict.PEER_CANDIDATE

    /** A device that may run RESQNET, so it belongs in the candidate and paired lists. */
    fun isCandidate(name: String?, deviceClass: Int): Boolean =
        canConnect(verdict(name, deviceClass))

    /** Short, honest explanation shown under the device name. */
    fun describe(verdict: Verdict, paired: Boolean): String = when (verdict) {
        Verdict.PEER_CANDIDATE ->
            if (paired) "Paired · Connect to authenticate the link"
            else "Not paired · pair it in Android settings first"

        Verdict.UNSUPPORTED_PLATFORM -> "iOS device · RESQNET needs Android on both phones"

        Verdict.NOT_A_PEER_DEVICE -> "Headset, speaker or other device · cannot join RESQNET"
    }
}
