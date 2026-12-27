package com.resqnet.mesh

import com.resqnet.data.model.MeshMode
import com.resqnet.data.model.TransportStatus

/**
 * The single rule that turns radio states into the mesh status shown on every screen.
 *
 * `SEARCHING` means a scan or a link attempt is running *now*. A finished scan must never leave the
 * UI on "Searching", so "ready but idle" has its own state.
 */
object MeshModeRules {

    fun compute(
        isRunning: Boolean,
        transports: List<TransportState>,
        peerCount: Int
    ): MeshMode = when {
        !isRunning -> MeshMode.STOPPED
        peerCount > 0 -> MeshMode.OPERATIONAL
        transports.isEmpty() -> MeshMode.READY
        transports.all { it.status == TransportStatus.PERMISSION_REQUIRED } ->
            MeshMode.PERMISSION_REQUIRED

        transports.all {
            it.status == TransportStatus.UNSUPPORTED || it.status == TransportStatus.DISABLED
        } -> MeshMode.DEGRADED

        transports.any {
            it.status == TransportStatus.SCANNING || it.status == TransportStatus.CONNECTING
        } -> MeshMode.SEARCHING

        else -> MeshMode.READY
    }

    /** A radio scan or link attempt is in progress right now. */
    fun isScanning(transports: List<TransportState>): Boolean =
        transports.any { it.status == TransportStatus.SCANNING }
}
