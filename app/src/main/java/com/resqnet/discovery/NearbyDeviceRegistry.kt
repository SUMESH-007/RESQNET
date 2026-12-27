package com.resqnet.discovery

import android.util.Log
import com.resqnet.data.model.TransportType
import com.resqnet.data.repository.PeerRepository
import com.resqnet.mesh.DiscoveredDevice
import com.resqnet.mesh.TransportPeer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the [NearbyDeviceDirectory] fed from the transports and from the local device directory, and
 * publishes a classified list to the UI.
 *
 * The registry owns the single rule "old records are not nearby": the classification lives in the
 * directory, this class only supplies evidence and prunes on a timer.
 *
 * The directory is a plain map, and it is written from several coroutines (scan results, peer
 * changes, the prune timer) while the UI reads a snapshot. Without one lock, two writers could
 * corrupt the map, and a thrown exception could end a collector, after which the Nearby screen kept
 * showing zero devices while Bluetooth went on reporting them. Every access now holds [lock], and a
 * failure is logged instead of ending the pipeline.
 */
@Singleton
class NearbyDeviceRegistry @Inject constructor(
    private val peerRepository: PeerRepository,
    private val scope: CoroutineScope
) {
    private val directory = NearbyDeviceDirectory()
    private val lock = Any()
    private val _devices = MutableStateFlow<List<NearbyDevice>>(emptyList())
    val devices: StateFlow<List<NearbyDevice>> = _devices.asStateFlow()

    private var pruneJob: Job? = null

    fun start() {
        if (pruneJob?.isActive == true) return
        pruneJob = scope.launch {
            while (isActive) {
                delay(PRUNE_INTERVAL_MS)
                runCatching {
                    val snapshot = synchronized(lock) {
                        directory.prune()
                        directory.snapshot()
                    }
                    _devices.value = snapshot
                }.onFailure { Log.w(TAG, "Prune failed: ${it.javaClass.simpleName}") }
            }
        }
        scope.launch {
            val known = runCatching { peerRepository.devicesOnce() }.getOrDefault(emptyList())
            publish {
                known.filterNot { it.isSelf }.forEach { device ->
                    directory.addKnown(
                        deviceId = device.deviceId,
                        displayName = device.displayName,
                        transport = TransportType.entries.firstOrNull { it.name == device.transport },
                        address = device.lastAddress,
                        lastSeenAt = device.lastSeenAt
                    )
                }
            }
        }
    }

    fun stop() {
        pruneJob?.cancel()
        pruneJob = null
    }

    /** Called by "Scan now": previous results stop counting as nearby devices. */
    fun beginDiscoverySession() {
        publish { directory.beginSession() }
    }

    fun onDiscovered(devices: List<DiscoveredDevice>) {
        publish {
            // An empty list is a real result: it clears records that a new scan has replaced, so the
            // list can never keep rows that no radio reports any more.
            directory.onDiscovered(devices)
        }
    }

    /**
     * Peer list from the transports. Every entry here already passed the authenticated handshake,
     * so these records are verified by definition.
     */
    fun onPeers(peers: List<TransportPeer>) {
        publish {
            val active = peers.map { it.peerId }.toSet()
            peers.forEach { peer ->
                directory.onVerifiedPeer(
                    deviceId = peer.peerId,
                    displayName = peer.displayName,
                    transport = peer.transport,
                    address = peer.linkLabel,
                    connectedAt = peer.connectedAt
                )
            }
            directory.snapshot()
                .filter {
                    it.deviceId != null &&
                        it.state == NearbyState.CONNECTED &&
                        it.deviceId !in active
                }
                .forEach { directory.onPeerDisconnected(it.deviceId!!) }
        }
    }

    fun snapshot(): List<NearbyDevice> = synchronized(lock) { directory.snapshot() }

    fun clear() {
        val snapshot = synchronized(lock) {
            directory.clear()
            directory.snapshot()
        }
        _devices.value = snapshot
    }

    /** Runs one directory change and publishes its snapshot under the same lock. */
    private fun publish(block: () -> Unit) {
        val snapshot = try {
            synchronized(lock) {
                block()
                directory.snapshot()
            }
        } catch (e: Exception) {
            // A failed update must not leave the UI on a stale list for the rest of the session.
            Log.w(TAG, "Nearby update failed: ${e.javaClass.simpleName}")
            return
        }
        _devices.value = snapshot
    }

    private companion object {
        const val TAG = "NearbyDeviceRegistry"
        const val PRUNE_INTERVAL_MS = 15_000L
    }
}
