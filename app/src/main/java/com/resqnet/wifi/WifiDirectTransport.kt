package com.resqnet.wifi

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.resqnet.core.MeshConstants
import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import com.resqnet.data.repository.PeerRepository
import com.resqnet.mesh.DiscoveredDevice
import com.resqnet.mesh.LocalProfileHolder
import com.resqnet.mesh.MeshTransport
import com.resqnet.mesh.PeerLink
import com.resqnet.mesh.TransportEvent
import com.resqnet.mesh.TransportPeer
import com.resqnet.mesh.TransportState
import com.resqnet.permissions.ResqPermissions
import com.resqnet.security.DeviceIdentity
import com.resqnet.security.SecureSessionInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Explicit Wi-Fi Direct lifecycle. `WifiP2pManager` accepts one operation at a time and answers
 * `BUSY` for any overlapping request, so the phase is tracked here instead of guessed from the last
 * callback.
 */
enum class P2pPhase {
    IDLE,
    INITIALIZING,
    DISCOVERING,
    PEERS_FOUND,
    CONNECTING,
    GROUP_FORMED,
    APPLICATION_HANDSHAKE,
    CONNECTED,
    DISCONNECTED,
    ERROR
}

/**
 * Wi-Fi Direct transport.
 *
 * Uses [WifiP2pManager] only to form the group; message exchange happens over a plain TCP socket on
 * [MeshConstants.WIFI_DIRECT_PORT]. The group owner listens, every other member dials the group
 * owner address. The socket is then wrapped in the same authenticated [PeerLink] used by Bluetooth,
 * so both transports share one security model.
 */
@Singleton
class WifiDirectTransport @Inject constructor(
    @ApplicationContext private val context: Context,
    private val identity: DeviceIdentity,
    private val profileHolder: LocalProfileHolder,
    private val peerRepository: PeerRepository,
    private val scope: CoroutineScope
) : MeshTransport {

    override val type: TransportType = TransportType.WIFI_DIRECT

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

    /**
     * Wi-Fi Direct is a feature of the Wi-Fi radio. When the user switches Wi-Fi off the framework
     * answers every request with a generic failure, which used to be shown as "busy or unavailable".
     * The radio state is checked first so the real reason is shown instead.
     */
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var channel: WifiP2pManager.Channel? = null

    private val _status = MutableStateFlow(
        TransportState(
            type = type,
            status = if (manager == null) TransportStatus.UNSUPPORTED else TransportStatus.IDLE,
            detail = if (manager == null) "This device does not support Wi-Fi Direct" else "Not started",
            supported = manager != null
        )
    )
    override val status: StateFlow<TransportState> = _status.asStateFlow()

    private val _peers = MutableStateFlow<List<TransportPeer>>(emptyList())
    override val peers: StateFlow<List<TransportPeer>> = _peers.asStateFlow()

    private val _discovered = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    override val discovered: StateFlow<List<DiscoveredDevice>> = _discovered.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(replay = 0, extraBufferCapacity = 64)
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()

    private val links = ConcurrentHashMap<String, PeerLink>()

    /** Sockets still in the handshake. Closed on stop/group teardown so no peer registers late. */
    private val pendingSockets = ConcurrentHashMap.newKeySet<Socket>()

    /** Addresses with a group invitation in progress, so a double tap cannot start two groups. */
    private val connecting = ConcurrentHashMap.newKeySet<String>()
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var receiverRegistered = false
    private var p2pEnabled = false
    private var discoveryJob: Job? = null

    private val _phase = MutableStateFlow(P2pPhase.IDLE)

    /** The real framework state, so the UI can show what is actually running. */
    val phase: StateFlow<P2pPhase> = _phase.asStateFlow()

    @Volatile
    private var running = false

    @Volatile
    private var isGroupOwner = false

    @Volatile
    private var groupOwnerAddress: String? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(
                        WifiP2pManager.EXTRA_WIFI_STATE,
                        WifiP2pManager.WIFI_P2P_STATE_DISABLED
                    )
                    p2pEnabled = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    if (!p2pEnabled) {
                        discoveryJob?.cancel()
                        closeAllLinks("Wi-Fi Direct was disabled")
                        _phase.value = P2pPhase.DISCONNECTED
                        setStatus(TransportStatus.DISABLED, "Wi-Fi Direct is turned off")
                    } else {
                        if (_phase.value == P2pPhase.DISCONNECTED) _phase.value = P2pPhase.IDLE
                        setStatus(TransportStatus.IDLE, "Wi-Fi Direct ready")
                    }
                }

                WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                    val wifiState = intent.getIntExtra(
                        WifiManager.EXTRA_WIFI_STATE,
                        WifiManager.WIFI_STATE_UNKNOWN
                    )
                    when (wifiState) {
                        WifiManager.WIFI_STATE_ENABLED -> if (running) {
                            // Wi-Fi is back: open a fresh channel, otherwise every later request
                            // fails until the whole app is restarted.
                            scope.launch { recoverChannel() }
                        }

                        WifiManager.WIFI_STATE_DISABLED -> {
                            discoveryJob?.cancel()
                            discoveryJob = null
                            closeAllLinks("Wi-Fi was turned off")
                            stopGroupServer()
                            _discovered.value = emptyList()
                            _phase.value = P2pPhase.DISCONNECTED
                            setStatus(TransportStatus.DISABLED, WifiDirectRules.WIFI_OFF_DETAIL)
                        }

                        else -> Unit
                    }
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val networkInfo = intent.parcelableNetworkInfo()
                    if (networkInfo?.isConnected == true) {
                        requestConnectionInfo()
                    } else {
                        closeAllLinks("Wi-Fi Direct group disconnected")
                        stopGroupServer()
                        isGroupOwner = false
                        groupOwnerAddress = null
                        // The group is gone, so the peers reported inside it are no longer nearby.
                        _discovered.value = emptyList()
                        _events.tryEmit(TransportEvent.DiscoveryChanged(type))
                        _phase.value = P2pPhase.IDLE
                        setStatus(TransportStatus.IDLE, "Wi-Fi Direct group closed")
                    }
                }

                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> Unit
            }
        }
    }

    override suspend fun start() {
        val manager = manager ?: run {
            setStatus(TransportStatus.UNSUPPORTED, WifiDirectRules.UNSUPPORTED_DETAIL)
            return
        }
        if (!ResqPermissions.hasWifiDirectPermissions(context)) {
            setStatus(TransportStatus.PERMISSION_REQUIRED, "Wi-Fi Direct permissions are required")
            return
        }
        registerReceiver()
        running = true
        if (!wifiEnabled()) {
            // The Wi-Fi radio is off, so Wi-Fi Direct cannot work. The receiver stays registered so
            // turning Wi-Fi back on recovers without a restart.
            _phase.value = P2pPhase.DISCONNECTED
            setStatus(TransportStatus.DISABLED, WifiDirectRules.WIFI_OFF_DETAIL)
            return
        }
        if (channel == null) {
            _phase.value = P2pPhase.INITIALIZING
            channel = openChannel(manager)
        }
        if (channel == null) {
            _phase.value = P2pPhase.ERROR
            setStatus(TransportStatus.ERROR, "Could not initialise Wi-Fi Direct")
            return
        }
        if (_phase.value == P2pPhase.ERROR || _phase.value == P2pPhase.DISCONNECTED) {
            _phase.value = P2pPhase.IDLE
        }
        setStatus(TransportStatus.IDLE, "Wi-Fi Direct ready")
    }

    /**
     * A channel can be lost when Wi-Fi is toggled or the framework restarts. Without a new channel
     * every later call fails with BUSY or ERROR until the app is restarted.
     */
    private fun openChannel(manager: WifiP2pManager): WifiP2pManager.Channel? = runCatching {
        manager.initialize(context, Looper.getMainLooper(), WifiP2pManager.ChannelListener {
            channel = null
            _phase.value = P2pPhase.ERROR
            setStatus(TransportStatus.ERROR, "Wi-Fi Direct channel was lost · recovering")
            if (running) scope.launch(Dispatchers.Main) { recoverChannel() }
        })
    }.getOrNull()

    private suspend fun recoverChannel() {
        delay(CHANNEL_RECOVERY_DELAY_MS)
        val manager = manager ?: return
        if (!ResqPermissions.hasWifiDirectPermissions(context)) return
        if (!wifiEnabled()) {
            _phase.value = P2pPhase.DISCONNECTED
            setStatus(TransportStatus.DISABLED, WifiDirectRules.WIFI_OFF_DETAIL)
            return
        }
        // The old channel cannot be closed through the public API; it is dropped and replaced by a
        // fresh one, which is what every later framework call needs.
        channel = openChannel(manager)
        val recovered = channel != null
        _phase.value = if (recovered) P2pPhase.IDLE else P2pPhase.ERROR
        setStatus(
            if (recovered) TransportStatus.IDLE else TransportStatus.ERROR,
            if (recovered) "Wi-Fi Direct recovered · ready" else "Wi-Fi Direct could not recover. Turn Wi-Fi off and on, then press Search again."
        )
    }

    override suspend fun stop() {
        running = false
        discoveryJob?.cancel()
        discoveryJob = null
        closeAllLinks("Mesh stopped")
        stopGroupServer()
        isGroupOwner = false
        groupOwnerAddress = null
        unregisterReceiver()
        val manager = manager
        val channel = channel
        if (manager != null && channel != null) {
            runCatching { manager.removeGroup(channel, null) }
        }
        _phase.value = P2pPhase.IDLE
        setStatus(TransportStatus.IDLE, "Stopped")
    }

    // Guarded by hasWifiDirectPermissions below; lint cannot see through the helper.
    @SuppressLint("MissingPermission")
    override suspend fun startDiscovery(): Boolean = withContext(Dispatchers.Main) {
        // A scan must not run on a stopped transport: without the channel, the group server and the
        // event collector a found peer could be listed but never become a link.
        if (!running) start()
        val manager = manager ?: return@withContext false
        if (!ResqPermissions.hasWifiDirectPermissions(context)) {
            _phase.value = P2pPhase.ERROR
            setStatus(TransportStatus.PERMISSION_REQUIRED, "Wi-Fi Direct permissions are required")
            return@withContext false
        }
        registerReceiver()
        if (!wifiEnabled()) {
            // The honest reason is the switched-off radio, not a generic framework error.
            _phase.value = P2pPhase.DISCONNECTED
            setStatus(TransportStatus.DISABLED, WifiDirectRules.WIFI_OFF_DETAIL)
            return@withContext false
        }
        if (channel == null) start()
        val channel = channel ?: run {
            _phase.value = P2pPhase.ERROR
            setStatus(TransportStatus.ERROR, "Could not initialise Wi-Fi Direct")
            return@withContext false
        }
        // Only one framework operation may run. A second discoverPeers while one is active is the
        // usual cause of "Wi-Fi Direct is busy", so an overlapping request is answered here.
        when (_phase.value) {
            P2pPhase.DISCOVERING -> {
                setStatus(TransportStatus.SCANNING, "Wi-Fi Direct search already running")
                return@withContext true
            }

            P2pPhase.CONNECTING, P2pPhase.GROUP_FORMED, P2pPhase.APPLICATION_HANDSHAKE -> {
                setStatus(
                    TransportStatus.CONNECTING,
                    "A Wi-Fi Direct connection is in progress. Wait for it to finish, then search again."
                )
                return@withContext false
            }

            else -> Unit
        }
        beginDiscovery(manager, channel)
    }

    private suspend fun beginDiscovery(
        manager: WifiP2pManager,
        channel: WifiP2pManager.Channel
    ): Boolean = withContext(Dispatchers.Main) {
        discoveryJob?.cancel()
        discoveryJob = null
        _discovered.value = emptyList()
        _events.tryEmit(TransportEvent.DiscoveryChanged(type))
        _phase.value = P2pPhase.DISCOVERING
        setStatus(TransportStatus.SCANNING, "Searching for Wi-Fi Direct peers")

        // Do not cancel a search that is not running: stopPeerDiscovery is asynchronous and the
        // discoverPeers call issued right after it is refused with BUSY. Try the search first and
        // only clear the framework state when the framework really answers BUSY.
        var reason = requestDiscovery(manager, channel)
        if (reason != DISCOVERY_STARTED && WifiDirectRules.shouldRetry(reason)) {
            delay(BUSY_RETRY_DELAY_MS)
            if (!wifiEnabled()) {
                _phase.value = P2pPhase.DISCONNECTED
                setStatus(TransportStatus.DISABLED, WifiDirectRules.WIFI_OFF_DETAIL)
                return@withContext false
            }
            stopDiscoveryInternal(manager, channel)
            delay(STOP_SETTLE_DELAY_MS)
            reason = requestDiscovery(manager, channel)
        }
        if (reason != DISCOVERY_STARTED) {
            val wifiOn = wifiEnabled()
            _phase.value = P2pPhase.ERROR
            setStatus(
                if (!wifiOn) TransportStatus.DISABLED
                else if (reason == WifiDirectRules.REASON_UNSUPPORTED) TransportStatus.UNSUPPORTED
                else TransportStatus.ERROR,
                WifiDirectRules.failureDetail(wifiOn, reason)
            )
            return@withContext false
        }

        // A scan has a real end: the framework reports peers by broadcast, not by a final callback.
        discoveryJob = scope.launch {
            delay(DISCOVERY_WINDOW_MS)
            withContext(Dispatchers.Main) {
                if (_phase.value == P2pPhase.DISCOVERING) {
                    stopDiscoveryInternal(manager, channel)
                    _phase.value = P2pPhase.PEERS_FOUND
                    setStatus(
                        TransportStatus.IDLE,
                        WifiDirectRules.finishedDetail(_discovered.value.size)
                    )
                }
            }
        }
        true
    }

    // The caller checks hasWifiDirectPermissions; the check is repeated here because this helper is
    // the only place that touches the framework, so a future caller cannot skip it.
    // Returns [DISCOVERY_STARTED] on success and the raw framework reason on failure.
    @SuppressLint("MissingPermission")
    private suspend fun requestDiscovery(
        manager: WifiP2pManager,
        channel: WifiP2pManager.Channel
    ): Int = suspendCancellableCoroutine { continuation ->
        if (!ResqPermissions.hasWifiDirectPermissions(context)) {
            if (continuation.isActive) continuation.resume(WifiDirectRules.REASON_ERROR)
            return@suspendCancellableCoroutine
        }
        runCatching {
            manager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    if (continuation.isActive) continuation.resume(DISCOVERY_STARTED)
                }

                override fun onFailure(reason: Int) {
                    Log.w(TAG, "discoverPeers failed: ${reasonText(reason)} ($reason)")
                    if (continuation.isActive) continuation.resume(reason)
                }
            })
        }.onFailure {
            if (continuation.isActive) continuation.resume(WifiDirectRules.REASON_ERROR)
        }
    }

    /** stopPeerDiscovery is a no-op on some builds; it must never throw into the caller. */
    private fun stopDiscoveryInternal(manager: WifiP2pManager, channel: WifiP2pManager.Channel) {
        runCatching { manager.stopPeerDiscovery(channel, null) }
    }

    @SuppressLint("MissingPermission")
    override suspend fun connect(device: DiscoveredDevice): Boolean = withContext(Dispatchers.Main) {
        val manager = manager ?: return@withContext false
        val channel = channel ?: return@withContext false
        if (!ResqPermissions.hasWifiDirectPermissions(context)) {
            setStatus(TransportStatus.PERMISSION_REQUIRED, "Wi-Fi Direct permissions are required")
            return@withContext false
        }
        if (!wifiEnabled()) {
            _phase.value = P2pPhase.DISCONNECTED
            setStatus(TransportStatus.DISABLED, WifiDirectRules.WIFI_OFF_DETAIL)
            return@withContext false
        }
        val address = device.address ?: return@withContext false
        if (!device.connectable) {
            setStatus(TransportStatus.ERROR, device.detail ?: "This device cannot join a RESQNET mesh")
            return@withContext false
        }
        // A search and a group invitation cannot overlap: the framework answers BUSY to the second
        // request. End the search first instead of failing.
        when (_phase.value) {
            P2pPhase.DISCOVERING -> {
                discoveryJob?.cancel()
                discoveryJob = null
                stopDiscoveryInternal(manager, channel)
                _phase.value = P2pPhase.IDLE
            }

            P2pPhase.CONNECTING, P2pPhase.GROUP_FORMED, P2pPhase.APPLICATION_HANDSHAKE -> {
                setStatus(
                    TransportStatus.CONNECTING,
                    "Another Wi-Fi Direct connection is still in progress. Wait for it to finish."
                )
                return@withContext false
            }

            else -> Unit
        }
        if (!connecting.add(address)) {
            setStatus(TransportStatus.CONNECTING, "Already connecting to ${device.name}")
            return@withContext false
        }
        _phase.value = P2pPhase.CONNECTING
        try {
            setStatus(TransportStatus.CONNECTING, "Forming a group with ${device.name}")
            var invited = invite(manager, channel, address)
            if (!invited) {
                // Cancel a half-started invitation, wait, and try once more: this is the usual
                // BUSY recovery for a group attempt that overlapped an earlier one.
                runCatching { manager.cancelConnect(channel, null) }
                delay(BUSY_RETRY_DELAY_MS)
                runCatching { manager.removeGroup(channel, null) }
                delay(BUSY_RETRY_DELAY_MS)
                invited = invite(manager, channel, address)
            }
            if (!invited) {
                _phase.value = P2pPhase.ERROR
                return@withContext false
            }

            // WifiP2pManager.connect() only reports that the invitation was accepted. A peer counts
            // as connected when the group formed *and* the authenticated handshake produced a link.
            _phase.value = P2pPhase.APPLICATION_HANDSHAKE
            val linked = withTimeoutOrNull(GROUP_LINK_TIMEOUT_MS) {
                peers.first { it.isNotEmpty() }
            } != null
            if (!linked) {
                _phase.value = P2pPhase.ERROR
                setStatus(
                    TransportStatus.ERROR,
                    "No RESQNET link was established with ${device.name}. Keep both phones close " +
                        "and make sure RESQNET is open on the other device."
                )
                // A group without an application link is useless; release it so the next attempt
                // is not refused as "busy".
                runCatching { manager.removeGroup(channel, null) }
            }
            linked
        } finally {
            connecting.remove(address)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun invite(
        manager: WifiP2pManager,
        channel: WifiP2pManager.Channel,
        address: String
    ): Boolean = suspendCancellableCoroutine { continuation ->
        val config = WifiP2pConfig().apply {
            deviceAddress = address
            groupOwnerIntent = 0
        }
        runCatching {
            manager.connect(channel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    if (continuation.isActive) continuation.resume(true)
                }

                override fun onFailure(reason: Int) {
                    setStatus(TransportStatus.ERROR, "Group formation failed: ${reasonText(reason)}")
                    if (continuation.isActive) continuation.resume(false)
                }
            })
        }.onFailure {
            setStatus(TransportStatus.ERROR, "Group formation failed")
            if (continuation.isActive) continuation.resume(false)
        }
    }

    override suspend fun disconnect(peerId: String) {
        links.remove(peerId)?.close()
        _peers.update { list -> list.filterNot { it.peerId == peerId } }
    }

    override suspend fun send(peerId: String, payload: ByteArray): Boolean =
        links[peerId]?.send(payload) ?: false

    override suspend fun sendVoice(peerId: String, bytes: ByteArray): Boolean =
        links[peerId]?.sendVoice(bytes) ?: false

    override fun isRunning(): Boolean = running

    fun pingPeers() {
        links.values.forEach { it.ping() }
    }

    fun currentGroupInfo(): String = when {
        !isGroupOwner && groupOwnerAddress != null -> "Client of $groupOwnerAddress"
        isGroupOwner -> "Group owner · listening on port ${MeshConstants.WIFI_DIRECT_PORT}"
        else -> "No active group"
    }

    // ------------------------------------------------------------------ internals

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        if (!ResqPermissions.hasWifiDirectPermissions(context)) return
        val manager = manager ?: return
        val channel = channel ?: return
        runCatching {
            manager.requestPeers(channel) { peerList ->
                val devices = peerList?.deviceList.orEmpty().map { device ->
                    DiscoveredDevice(
                        id = device.deviceAddress ?: device.deviceName,
                        name = device.deviceName?.takeIf { it.isNotBlank() } ?: "Wi-Fi Direct device",
                        address = device.deviceAddress,
                        transport = type,
                        isConnected = device.status == WifiP2pDevice.CONNECTED ||
                            _peers.value.any { it.linkLabel == device.deviceAddress },
                        detail = deviceStatusLabel(device.status)
                    )
                }
                _discovered.value = devices
                _events.tryEmit(TransportEvent.DiscoveryChanged(type))
            }
        }
    }

    private fun requestConnectionInfo() {
        val manager = manager ?: return
        val channel = channel ?: return
        runCatching {
            manager.requestConnectionInfo(channel) { info ->
                onConnectionInfo(info)
            }
        }
    }

    private fun onConnectionInfo(info: WifiP2pInfo?) {
        if (info == null || !info.groupFormed) {
            _phase.value = P2pPhase.IDLE
            setStatus(TransportStatus.IDLE, "Wi-Fi Direct group not formed")
            return
        }
        _phase.value = P2pPhase.GROUP_FORMED
        isGroupOwner = info.isGroupOwner
        val ownerAddress = info.groupOwnerAddress?.hostAddress
        if (isGroupOwner) {
            startGroupServer()
            // Owning the group is not a peer connection: wait for a client to complete the
            // authenticated handshake before the transport reports CONNECTED.
            _phase.value = P2pPhase.APPLICATION_HANDSHAKE
            setStatus(
                TransportStatus.CONNECTING,
                "Group owner · waiting for a RESQNET link on port ${MeshConstants.WIFI_DIRECT_PORT}"
            )
        } else {
            groupOwnerAddress = ownerAddress
            if (ownerAddress == null) {
                setStatus(TransportStatus.ERROR, "Group owner address is unavailable")
                return
            }
            _phase.value = P2pPhase.APPLICATION_HANDSHAKE
            setStatus(TransportStatus.CONNECTING, "Connecting to group owner $ownerAddress")
            scope.launch(Dispatchers.IO) { connectToGroupOwner(ownerAddress) }
        }
    }

    private fun startGroupServer() {
        if (serverSocket != null) return
        acceptJob = scope.launch(Dispatchers.IO) {
            val server = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(MeshConstants.WIFI_DIRECT_PORT))
                }
            }.getOrNull()
            if (server == null) {
                _phase.value = P2pPhase.ERROR
                setStatus(TransportStatus.ERROR, "TCP port ${MeshConstants.WIFI_DIRECT_PORT} is unavailable")
                return@launch
            }
            serverSocket = server
            while (isActive && running) {
                val client = try {
                    server.accept()
                } catch (e: IOException) {
                    break
                }
                launch { establishLink(client, asInitiator = false, label = client.inetAddress?.hostAddress ?: "client") }
            }
        }
    }

    private fun stopGroupServer() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun connectToGroupOwner(host: String) {
        val socket = Socket()
        // Track the socket before connect() so a stop during the TCP connect closes it and
        // unblocks the call instead of leaving an old connection to complete after a restart.
        pendingSockets.add(socket)
        val connected = runCatching {
            socket.connect(
                InetSocketAddress(host, MeshConstants.WIFI_DIRECT_PORT),
                MeshConstants.SOCKET_CONNECT_TIMEOUT_MS
            )
            true
        }.getOrDefault(false)
        if (!connected) {
            pendingSockets.remove(socket)
            runCatching { socket.close() }
            if (running) {
                _phase.value = P2pPhase.ERROR
                setStatus(TransportStatus.ERROR, "Could not reach the group owner at $host")
                _events.tryEmit(TransportEvent.LinkFailed(type, "TCP connection to $host failed"))
            }
            return
        }
        if (!running) {
            pendingSockets.remove(socket)
            runCatching { socket.close() }
            return
        }
        establishLink(socket, asInitiator = true, label = host)
        if (running && _peers.value.isNotEmpty()) {
            setStatus(TransportStatus.CONNECTED, "Connected via $host")
        }
    }

    private suspend fun establishLink(socket: Socket, asInitiator: Boolean, label: String) =
        withContext(Dispatchers.IO) {
            var link: PeerLink? = null
            pendingSockets.add(socket)
            try {
                val created = PeerLink(
                    transport = type,
                    linkLabel = label,
                    inputStream = socket.getInputStream(),
                    outputStream = socket.getOutputStream(),
                    identity = identity,
                    localProfile = { profileHolder.current() },
                    pinVerifier = { deviceId, publicKey -> peerRepository.isPinnedKeyValid(deviceId, publicKey) },
                    onPayload = { peerLink, bytes ->
                        peerLink.peerId?.let { peerId -> _events.tryEmit(TransportEvent.Payload(peerId, type, bytes)) }
                    },
                    onClosed = { peerLink, reason -> unregister(peerLink, reason) },
                    onVoice = { peerLink, bytes ->
                        peerLink.peerId?.let { peerId ->
                            _events.tryEmit(TransportEvent.Voice(peerId, type, bytes))
                        }
                    },
                    abortTransport = { runCatching { socket.close() } }
                )
                link = created
                runCatching { socket.soTimeout = (HANDSHAKE_TIMEOUT + 5_000L).toInt() }

                val watchdog = scope.launch {
                    delay(MeshConstants.HANDSHAKE_TIMEOUT_MS)
                    if (created.info == null) runCatching { socket.close() }
                }
                val info = try {
                    created.handshake(asInitiator)
                } finally {
                    watchdog.cancel()
                }
                if (info == null) {
                    created.close()
                    return@withContext
                }
                // A stop or group teardown may have happened during the handshake. Never register
                // a peer on a stopped transport; that races with the next start/reconnect.
                if (!running) {
                    created.close()
                    return@withContext
                }
                runCatching { socket.soTimeout = 0 }
                registerPeer(created, info, label)
                pendingSockets.remove(socket)
                created.readLoop()
            } catch (e: Exception) {
                Log.w(TAG, "Wi-Fi Direct link ended: ${e.javaClass.simpleName}")
            } finally {
                pendingSockets.remove(socket)
                runCatching { link?.close() }
                runCatching { socket.close() }
            }
        }

    private fun registerPeer(link: PeerLink, info: SecureSessionInfo, label: String) {
        // A simultaneous inbound link can race with an outbound one; keep the newest socket and
        // close the older one so a peer never holds two half-open connections.
        links.put(info.peerDeviceId, link)?.let { replaced ->
            if (replaced !== link) runCatching { replaced.close() }
        }
        val now = System.currentTimeMillis()
        val peer = TransportPeer(
            peerId = info.peerDeviceId,
            displayName = info.peerDisplayName,
            role = info.peerRole,
            transport = type,
            linkLabel = label,
            publicKey = info.peerPublicKey,
            connectedAt = now,
            lastSeenAt = now
        )
        _peers.update { list -> list.filterNot { it.peerId == peer.peerId } + peer }
        _phase.value = P2pPhase.CONNECTED
        setStatus(TransportStatus.CONNECTED, "${_peers.value.size} Wi-Fi Direct link(s)")
        _events.tryEmit(TransportEvent.PeerConnected(peer))
    }

    private fun unregister(link: PeerLink, reason: String) {
        val peerId = link.peerId ?: return
        // Ignore a late close from a link that a newer connection already replaced.
        if (!links.remove(peerId, link)) return
        _peers.update { list -> list.filterNot { it.peerId == peerId } }
        _events.tryEmit(TransportEvent.PeerDisconnected(peerId, type, reason))
        if (running && _peers.value.isEmpty()) {
            _phase.value = P2pPhase.DISCONNECTED
            setStatus(TransportStatus.IDLE, "No Wi-Fi Direct links")
        }
    }

    private fun closePendingSockets() {
        val pending = pendingSockets.toList()
        pendingSockets.clear()
        pending.forEach { runCatching { it.close() } }
    }

    private fun closeAllLinks(reason: String) {
        closePendingSockets()
        val current = links.values.toList()
        links.clear()
        current.forEach { it.close() }
        _peers.value = emptyList()
        current.forEach { link ->
            link.peerId?.let { _events.tryEmit(TransportEvent.PeerDisconnected(it, type, reason)) }
        }
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        runCatching {
            // These are framework broadcasts (sent with uid -1), so Android 13+ silently drops
            // them for a NOT_EXPORTED receiver: peer lists, group changes and the group owner
            // address never arrived and Wi-Fi Direct could never complete a link. The actions are
            // protected system broadcasts; every payload is still checked by the handshake.
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }
    }

    private fun unregisterReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(receiver) }
        receiverRegistered = false
    }

    private fun setStatus(status: TransportStatus, detail: String? = null) {
        _status.value = TransportState(
            type = type,
            status = status,
            detail = detail,
            supported = manager != null
        )
    }

    private fun Intent.parcelableNetworkInfo(): NetworkInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
        }

    private fun deviceStatusLabel(status: Int): String = when (status) {
        WifiP2pDevice.AVAILABLE -> "Available"
        WifiP2pDevice.INVITED -> "Invited"
        WifiP2pDevice.CONNECTED -> "Connected"
        WifiP2pDevice.FAILED -> "Failed"
        WifiP2pDevice.UNAVAILABLE -> "Unavailable"
        else -> "Unknown"
    }

    private fun reasonText(reason: Int): String = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unsupported"
        WifiP2pManager.BUSY -> "Wi-Fi Direct is busy"
        WifiP2pManager.ERROR -> "internal error"
        else -> "reason $reason"
    }

    private fun wifiEnabled(): Boolean =
        runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)

    private companion object {
        const val TAG = "WifiDirectTransport"
        const val HANDSHAKE_TIMEOUT = MeshConstants.HANDSHAKE_TIMEOUT_MS

        /** Not a framework reason code: the search request was accepted. */
        const val DISCOVERY_STARTED = -1

        /** Time given to the framework to close a stopped search before the retry. */
        const val STOP_SETTLE_DELAY_MS = 500L

        /** How long a formed group may take before the link is reported as failed. */
        const val GROUP_LINK_TIMEOUT_MS = 45_000L

        /** One Wi-Fi Direct search window; the framework reports peers by broadcast meanwhile. */
        const val DISCOVERY_WINDOW_MS = 30_000L

        /** Time given to the framework to release the previous operation before a retry. */
        const val BUSY_RETRY_DELAY_MS = 1_200L

        const val CHANNEL_RECOVERY_DELAY_MS = 1_500L
    }
}
