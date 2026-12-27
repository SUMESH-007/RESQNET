package com.resqnet.ui.screens.home

import com.resqnet.data.model.TransportStatus
import com.resqnet.mesh.MeshState
import com.resqnet.mesh.TransportState

/** One-line mesh status for the Home banner, derived only from measured radio and peer state. */
data class HomeMeshBanner(val text: String, val warning: Boolean)

/**
 * Home must never claim that the mesh is ready when no peer is connected or when a radio failed.
 * The banner names each radio and its real state, because "ready" is not "connected".
 */
object HomeMeshStatus {

    fun banner(mesh: MeshState): HomeMeshBanner {
        val bluetooth = radioWord(mesh.bluetoothState)
        val wifi = radioWord(mesh.wifiState)
        val peers = mesh.connectedDeviceCount

        if (peers > 0) {
            return HomeMeshBanner(
                "MESH LINKED · $peers device(s) connected · Bluetooth: $bluetooth · " +
                    "Wi-Fi Direct: $wifi. Messages go phone to phone and need no internet.",
                warning = false
            )
        }
        if (mesh.pendingEnvelopes > 0) {
            return HomeMeshBanner(
                "QUEUED · ${mesh.pendingEnvelopes} message(s) wait for a nearby RESQNET phone · " +
                    "Bluetooth: $bluetooth · Wi-Fi Direct: $wifi",
                warning = true
            )
        }
        if (mesh.running && !anyRadioUsable(mesh)) {
            return HomeMeshBanner(
                "NO RADIO AVAILABLE · Bluetooth: $bluetooth · Wi-Fi Direct: $wifi. " +
                    "Turn on Bluetooth or Wi-Fi, then open Nearby devices.",
                warning = true
            )
        }
        return HomeMeshBanner(
            "NO PEERS CONNECTED · Bluetooth: $bluetooth · Wi-Fi Direct: $wifi. " +
                "Open Nearby devices and press Scan now. No internet is needed.",
            warning = anyRadioFailed(mesh)
        )
    }

    private fun anyRadioUsable(mesh: MeshState): Boolean =
        mesh.transports.any {
            it.status == TransportStatus.IDLE ||
                it.status == TransportStatus.SCANNING ||
                it.status == TransportStatus.CONNECTING ||
                it.status == TransportStatus.CONNECTED
        }

    private fun anyRadioFailed(mesh: MeshState): Boolean = mesh.transports.any {
        it.status == TransportStatus.ERROR ||
            it.status == TransportStatus.DISABLED ||
            it.status == TransportStatus.PERMISSION_REQUIRED ||
            it.status == TransportStatus.UNSUPPORTED
    }

    /** Plain word for a radio state; never says "ready" for a radio that is off or broken. */
    fun radioWord(state: TransportState?): String {
        if (state == null) return "starting"
        return when (state.status) {
            TransportStatus.UNSUPPORTED -> "not supported"
            TransportStatus.DISABLED -> "off"
            TransportStatus.PERMISSION_REQUIRED -> "permission needed"
            TransportStatus.IDLE -> "ready"
            TransportStatus.SCANNING -> "searching"
            TransportStatus.CONNECTING -> "connecting"
            TransportStatus.CONNECTED -> "connected"
            TransportStatus.ERROR -> "error"
        }
    }
}
