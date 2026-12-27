package com.resqnet.mesh

import com.resqnet.data.model.MeshMode

data class MeshCounters(
    val forwarded: Int = 0,
    val received: Int = 0,
    val sent: Int = 0,
    val lastActivityAt: Long = 0L
)

data class MeshState(
    val running: Boolean = false,
    val mode: MeshMode = MeshMode.STOPPED,
    val transports: List<TransportState> = emptyList(),
    val peers: List<TransportPeer> = emptyList(),
    val pendingEnvelopes: Int = 0,
    val counters: MeshCounters = MeshCounters()
) {
    val connectedDeviceCount: Int get() = peers.map { it.peerId }.distinct().size

    val bluetoothState: TransportState?
        get() = transports.firstOrNull { it.type == com.resqnet.data.model.TransportType.BLUETOOTH }

    val wifiState: TransportState?
        get() = transports.firstOrNull { it.type == com.resqnet.data.model.TransportType.WIFI_DIRECT }

    val hasAnyActiveLink: Boolean get() = peers.isNotEmpty()

    val meshOperational: Boolean get() = running && peers.isNotEmpty()

    /** A radio scan is running now, so a "Searching" label is true. */
    val anyRadioScanning: Boolean get() = MeshModeRules.isScanning(transports)
}
