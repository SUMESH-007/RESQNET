package com.resqnet.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bluetooth Classic RFCOMM transport.
 *
 * Each device listens on a fixed service UUID and can also dial peers it discovered. A link is only
 * published as a peer after the authenticated handshake in [PeerLink] succeeds; a Bluetooth socket
 * being open is never treated as a "connected RESQNET device" by itself.
 */
@Singleton
class BluetoothTransport @Inject constructor(
    @ApplicationContext private val context: Context,
    private val identity: DeviceIdentity,
    private val profileHolder: LocalProfileHolder,
    private val peerRepository: PeerRepository,
    private val scope: CoroutineScope
) : MeshTransport {

    override val type: TransportType = TransportType.BLUETOOTH

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _status = MutableStateFlow(
        TransportState(
            type = type,
            status = if (adapter == null) TransportStatus.UNSUPPORTED else TransportStatus.IDLE,
            detail = if (adapter == null) "This device has no Bluetooth adapter" else "Not started",
            supported = adapter != null
        )
    )
    override val status: StateFlow<TransportState> = _status.asStateFlow()

    private val _peers = MutableStateFlow<List<TransportPeer>>(emptyList())
    override val peers: StateFlow<List<TransportPeer>> = _peers.asStateFlow()

    private val _discovered = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    override val discovered: StateFlow<List<DiscoveredDevice>> = _discovered.asStateFlow()

    /**
     * Bonded devices. The OS remembers them forever, so they are kept apart from scan results: a
     * bonded phone 100 m away must never be shown as a nearby device.
     */
    private val _paired = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    override val paired: StateFlow<List<DiscoveredDevice>> = _paired.asStateFlow()

    private var discoveryExpiryJob: Job? = null

    /** A scan window is open. Repeated taps must not ask the adapter for a second scan. */
    @Volatile
    private var discovering = false
    private var scanWindowJob: Job? = null

    private val _events = MutableSharedFlow<TransportEvent>(
        replay = 0,
        extraBufferCapacity = 64
    )
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()

    private val links = ConcurrentHashMap<String, PeerLink>()

    /** Sockets still in the handshake. Closed on stop so a late handshake cannot register a peer. */
    private val pendingSockets = ConcurrentHashMap.newKeySet<BluetoothSocket>()

    /** Addresses with an RFCOMM connect in progress, so a double tap cannot open two sockets. */
    private val connecting = ConcurrentHashMap.newKeySet<String>()
    private var serverSocket: BluetoothServerSocket? = null
    private var acceptJob: Job? = null
    private var receiverRegistered = false

    @Volatile
    private var running = false

    private val discoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    // Devices that can never be RESQNET peers are dropped here rather than shown
                    // with a Connect action that is guaranteed to fail.
                    intent.parcelableDevice()?.toDiscovered()?.let { mergeDiscovered(it) }
                }

                BluetoothAdapter.ACTION_DISCOVERY_STARTED ->
                    setStatus(TransportStatus.SCANNING, "Scanning for nearby Bluetooth devices")

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    discovering = false
                    scanWindowJob?.cancel()
                    scanWindowJob = null
                    if (running && links.isEmpty()) {
                        setStatus(TransportStatus.IDLE, scanFinishedDetail())
                    }
                    // Scan results are evidence about "now"; they expire so a phone that walked
                    // away is removed from the discovered list without a new scan.
                    scheduleDiscoveryExpiry()
                }

                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                        closeAllLinks("Bluetooth was turned off")
                        setStatus(TransportStatus.DISABLED, "Bluetooth is turned off")
                    }
                    if (state == BluetoothAdapter.STATE_ON && running) {
                        // The radio came back: reopen the listening socket, otherwise this phone can
                        // start links but can never accept one until the app is restarted.
                        this@BluetoothTransport.adapter?.let { live ->
                            startServer(live)
                            if (links.isEmpty()) {
                                setStatus(TransportStatus.IDLE, "Bluetooth is on · no link yet")
                            }
                        }
                    }
                }
            }
        }
    }

    override suspend fun start() {
        val adapter = adapter ?: run {
            setStatus(TransportStatus.UNSUPPORTED, "This device has no Bluetooth adapter")
            return
        }
        if (!ResqPermissions.hasBluetoothPermissions(context)) {
            setStatus(TransportStatus.PERMISSION_REQUIRED, "Bluetooth permissions are required")
            return
        }
        if (!isEnabled(adapter)) {
            setStatus(TransportStatus.DISABLED, "Bluetooth is turned off")
            return
        }
        registerReceiver()
        running = true
        startServer(adapter)
        setStatus(TransportStatus.IDLE, "Ready · ${_peers.value.size} link(s)")
    }

    override suspend fun stop() {
        running = false
        discovering = false
        scanWindowJob?.cancel()
        scanWindowJob = null
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        closeAllLinks("Mesh stopped")
        unregisterReceiver()
        _peers.value = emptyList()
        setStatus(TransportStatus.IDLE, "Stopped")
    }

    // Guarded by hasBluetoothPermissions below; lint cannot see through the helper.
    @SuppressLint("MissingPermission")
    override suspend fun startDiscovery(): Boolean = withContext(Dispatchers.IO) {
        val adapter = adapter ?: return@withContext false
        if (!ResqPermissions.hasBluetoothPermissions(context)) {
            setStatus(TransportStatus.PERMISSION_REQUIRED, "Bluetooth permissions are required")
            return@withContext false
        }
        if (!isEnabled(adapter)) {
            setStatus(TransportStatus.DISABLED, "Bluetooth is turned off")
            return@withContext false
        }
        // A scan must never run on a stopped transport: without the listening socket and the event
        // collector a found phone could be listed but never become a link.
        if (!running) start()
        if (!running) return@withContext false
        registerReceiver()

        // One scan at a time. A second startDiscovery() is refused by the framework and would be
        // reported to the user as a failure even though a scan is already running.
        if (discovering) {
            setStatus(TransportStatus.SCANNING, "Scanning for nearby Bluetooth devices")
            return@withContext true
        }
        if (connecting.isNotEmpty()) {
            setStatus(TransportStatus.CONNECTING, "Finish the current connection before scanning")
            return@withContext false
        }

        val bonded = runCatching {
            adapter.bondedDevices.orEmpty().mapNotNull { device ->
                runCatching { device.toDiscovered(bonded = true) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        // Only devices that can run RESQNET belong in this list. A bonded iPhone or a pair of
        // earbuds is not a phone that RESQNET can link to, so listing it only misleads the user.
        _paired.value = bonded.filter { it.connectable }.sortedBy { it.name.lowercase() }

        // A new scan invalidates earlier results: nothing from a previous session may stay listed
        // as "discovered" (connected links keep their own row).
        _discovered.update { existing -> existing.filter { it.isConnected } }
        _events.tryEmit(TransportEvent.DiscoveryChanged(type))

        setStatus(TransportStatus.SCANNING, "Scanning for nearby Bluetooth devices")
        // Cancel a scan left running by an earlier session so this request really starts a new one.
        runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
        var started = runCatching { adapter.startDiscovery() }.getOrDefault(false)
        if (!started) {
            // The stack may need a moment after cancelDiscovery(); retry once instead of leaving
            // the user with a silent failure.
            delay(SCAN_RESTART_DELAY_MS)
            started = runCatching { adapter.startDiscovery() }.getOrDefault(false)
        }
        if (!started) {
            discovering = false
            setStatus(TransportStatus.IDLE, "Bluetooth scan could not start · press Scan now again")
            return@withContext false
        }
        discovering = true
        // A scan window has a real end. Bluetooth discovery never runs longer than ~12 s, so the
        // status must not stay on "Scanning" for ever when the adapter sends no finish event.
        scanWindowJob?.cancel()
        scanWindowJob = scope.launch {
            delay(SCAN_WINDOW_MS)
            runCatching { adapter.cancelDiscovery() }
            if (discovering) {
                discovering = false
                if (running && links.isEmpty()) {
                    setStatus(TransportStatus.IDLE, scanFinishedDetail())
                }
                scheduleDiscoveryExpiry()
            }
        }
        true
    }

    @SuppressLint("MissingPermission")
    override suspend fun connect(device: DiscoveredDevice): Boolean = withContext(Dispatchers.IO) {
        val adapter = adapter ?: return@withContext false
        if (!ResqPermissions.hasBluetoothPermissions(context)) {
            setStatus(TransportStatus.PERMISSION_REQUIRED, "Bluetooth permissions are required")
            return@withContext false
        }
        if (!isEnabled(adapter)) {
            setStatus(TransportStatus.DISABLED, "Bluetooth is turned off")
            return@withContext false
        }
        if (!device.connectable) {
            setStatus(TransportStatus.ERROR, device.detail ?: "This device cannot join a RESQNET mesh")
            return@withContext false
        }
        val address = device.address ?: return@withContext false
        if (links.values.any { it.linkLabel == address }) {
            setStatus(TransportStatus.CONNECTED, "Already linked to ${device.name}")
            return@withContext true
        }
        if (!connecting.add(address)) {
            setStatus(TransportStatus.CONNECTING, "Already connecting to ${device.name}")
            return@withContext false
        }
        try {
            return@withContext connectAndRegister(adapter, device, address)
        } finally {
            connecting.remove(address)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectAndRegister(
        adapter: BluetoothAdapter,
        device: DiscoveredDevice,
        address: String
    ): Boolean = withContext(Dispatchers.IO) {
        val remote = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            ?: return@withContext false

        setStatus(TransportStatus.CONNECTING, "Connecting to ${device.name}")
        runCatching { adapter.cancelDiscovery() }
        discovering = false

        // Classic RFCOMM needs an authenticated link. Connecting to an unpaired phone fails at
        // socket level with the same "no service answered" error as a closed app, so pair first.
        if (bondState(remote) == BluetoothDevice.BOND_NONE) {
            setStatus(TransportStatus.CONNECTING, "Pairing with ${device.name}…")
            if (!ensureBonded(remote)) {
                setStatus(
                    TransportStatus.ERROR,
                    "Could not pair with ${device.name}. Accept the pairing request on both phones " +
                        "and try again."
                )
                return@withContext false
            }
            setStatus(TransportStatus.CONNECTING, "Paired · opening the RESQNET service on ${device.name}")
        }

        val socket = openSocket(remote)
        if (socket == null) {
            setStatus(
                TransportStatus.ERROR,
                "No RESQNET service answered from ${device.name}. Open RESQNET on that phone " +
                    "(Android only), keep both devices paired and in range."
            )
            _events.tryEmit(TransportEvent.LinkFailed(type, "RFCOMM connection to $address failed"))
            return@withContext false
        }
        if (!running) {
            runCatching { socket.close() }
            return@withContext false
        }

        pendingSockets.add(socket)
        var keepOpen = false
        var success = false
        try {
            runCatching {
                val link = createLink(socket, label = address)
                val watchdog = scope.launch {
                    delay(MeshConstants.HANDSHAKE_TIMEOUT_MS)
                    if (link.info == null) runCatching { socket.close() }
                }
                val info = try {
                    link.handshake(asInitiator = true)
                } finally {
                    watchdog.cancel()
                }
                if (info == null) {
                    link.close()
                    if (running) {
                        setStatus(
                            TransportStatus.ERROR,
                            "${device.name} answered but rejected the RESQNET handshake. " +
                                "Both phones must use the same network passphrase in Settings."
                        )
                    }
                    return@runCatching
                }
                // The transport may have been stopped while the handshake was in flight. Never
                // publish a peer on a stopped transport; that would race with the next start.
                if (!running) {
                    link.close()
                    return@runCatching
                }
                registerPeer(link, info, address)
                keepOpen = true
                scope.launch(Dispatchers.IO) { link.readLoop() }
                success = true
            }.onFailure {
                Log.w(TAG, "Connect failed: ${it.javaClass.simpleName}")
                if (running) setStatus(TransportStatus.ERROR, "Bluetooth connection failed")
            }
        } finally {
            pendingSockets.remove(socket)
            if (!keepOpen) runCatching { socket.close() }
        }

        success
    }

    override suspend fun disconnect(peerId: String) {
        links.remove(peerId)?.close()
        _peers.update { list -> list.filterNot { it.peerId == peerId } }
        if (running) setStatus(TransportStatus.IDLE, "Ready")
    }

    override suspend fun send(peerId: String, payload: ByteArray): Boolean =
        links[peerId]?.send(payload) ?: false

    override suspend fun sendVoice(peerId: String, bytes: ByteArray): Boolean =
        links[peerId]?.sendVoice(bytes) ?: false

    override fun isRunning(): Boolean = running

    fun pingPeers() {
        links.values.forEach { it.ping() }
    }

    // ------------------------------------------------------------------ internals

    @SuppressLint("MissingPermission")
    private fun startServer(adapter: BluetoothAdapter) {
        if (serverSocket != null) return
        acceptJob = scope.launch(Dispatchers.IO) {
            val server = runCatching {
                adapter.listenUsingRfcommWithServiceRecord(MeshConstants.SERVICE_NAME, MeshConstants.RFCOMM_UUID)
            }.getOrNull()
            if (server == null) {
                setStatus(TransportStatus.ERROR, "Could not open the Bluetooth service")
                return@launch
            }
            serverSocket = server
            while (isActive && running) {
                val client = try {
                    server.accept()
                } catch (e: IOException) {
                    // The listen socket died (radio off, stack reset). Forget it so the next adapter
                    // ON event can open a new one; otherwise this phone could never be found again.
                    serverSocket = null
                    break
                }
                launch { handleAcceptedSocket(client) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun handleAcceptedSocket(socket: BluetoothSocket) = withContext(Dispatchers.IO) {
        var link: PeerLink? = null
        pendingSockets.add(socket)
        try {
            val label = runCatching { socket.remoteDevice?.address }.getOrNull() ?: "unknown"
            val created = createLink(socket, label)
            link = created
            val watchdog = scope.launch {
                delay(MeshConstants.HANDSHAKE_TIMEOUT_MS)
                if (created.info == null) runCatching { socket.close() }
            }
            val info = try {
                created.handshake(asInitiator = false)
            } finally {
                watchdog.cancel()
            }
            if (info == null) {
                created.close()
                return@withContext
            }
            if (!running) {
                created.close()
                return@withContext
            }
            registerPeer(created, info, label)
            created.readLoop()
        } catch (e: Exception) {
            Log.w(TAG, "Inbound Bluetooth link ended: ${e.javaClass.simpleName}")
        } finally {
            pendingSockets.remove(socket)
            runCatching { link?.close() }
            runCatching { socket.close() }
        }
    }

    private fun createLink(socket: BluetoothSocket, label: String): PeerLink = PeerLink(
        transport = type,
        linkLabel = label,
        inputStream = socket.inputStream,
        outputStream = socket.outputStream,
        identity = identity,
        localProfile = { profileHolder.current() },
        pinVerifier = { deviceId, publicKey -> peerRepository.isPinnedKeyValid(deviceId, publicKey) },
        onPayload = { peerLink, bytes ->
            peerLink.peerId?.let { peerId -> _events.tryEmit(TransportEvent.Payload(peerId, type, bytes)) }
        },
        onClosed = { peerLink, reason -> unregister(peerLink, reason) },
        onVoice = { peerLink, bytes ->
            peerLink.peerId?.let { peerId -> _events.tryEmit(TransportEvent.Voice(peerId, type, bytes)) }
        },
        abortTransport = { runCatching { socket.close() } }
    )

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
        markDiscoveredLink(label, connected = true)
        setStatus(TransportStatus.CONNECTED, "${_peers.value.size} Bluetooth link(s) active")
        _events.tryEmit(TransportEvent.PeerConnected(peer))
    }

    private fun unregister(link: PeerLink, reason: String) {
        val peerId = link.peerId ?: return
        // A late close from a link that a newer connection already replaced must not remove the
        // replacement from the peer list.
        if (!links.remove(peerId, link)) return
        _peers.update { list -> list.filterNot { it.peerId == peerId } }
        markDiscoveredLink(link.linkLabel, connected = false)
        _events.tryEmit(TransportEvent.PeerDisconnected(peerId, type, reason))
        if (running && _peers.value.isEmpty()) {
            setStatus(TransportStatus.IDLE, "No Bluetooth links")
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
        _discovered.update { list -> list.map { it.copy(isConnected = false) } }
        current.forEach { link ->
            link.peerId?.let { _events.tryEmit(TransportEvent.PeerDisconnected(it, type, reason)) }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openSocket(device: BluetoothDevice): BluetoothSocket? =
        connectSocket { device.createRfcommSocketToServiceRecord(MeshConstants.RFCOMM_UUID) }
            ?: connectSocket {
                device.createInsecureRfcommSocketToServiceRecord(MeshConstants.RFCOMM_UUID)
            }

    /**
     * Opens one RFCOMM socket with a hard deadline.
     *
     * BluetoothSocket.connect() is a blocking call that cannot be cancelled, so a watchdog closes
     * the socket when the deadline passes; connect() then throws and the attempt fails instead of
     * hanging the caller forever with the UI stuck on "Connecting…".
     */
    @SuppressLint("MissingPermission")
    private suspend fun connectSocket(create: () -> BluetoothSocket): BluetoothSocket? {
        val socket = runCatching(create).getOrNull() ?: return null
        val watchdog = scope.launch {
            delay(MeshConstants.SOCKET_CONNECT_TIMEOUT_MS.toLong())
            runCatching { socket.close() }
        }
        val connected = runCatching {
            withContext(Dispatchers.IO) { socket.connect() }
        }.isSuccess
        watchdog.cancel()
        if (connected) return socket
        runCatching { socket.close() }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun isEnabled(adapter: BluetoothAdapter): Boolean =
        runCatching { adapter.isEnabled }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    private fun bondState(device: BluetoothDevice): Int =
        runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)

    /**
     * Starts bonding and waits for the result. createBond() returns true when the request was
     * accepted, not when the phone is paired, so the bond state is polled until the deadline.
     */
    @SuppressLint("MissingPermission")
    private suspend fun ensureBonded(device: BluetoothDevice): Boolean {
        if (bondState(device) == BluetoothDevice.BOND_BONDED) return true
        val requested = runCatching { device.createBond() }.getOrDefault(false)
        if (!requested) return false
        val deadline = System.currentTimeMillis() + BOND_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            when (bondState(device)) {
                BluetoothDevice.BOND_BONDED -> return true
                BluetoothDevice.BOND_NONE -> Unit
                else -> Unit
            }
            delay(BOND_POLL_INTERVAL_MS)
        }
        return bondState(device) == BluetoothDevice.BOND_BONDED
    }

    /**
     * Every device the adapter reports becomes one record, so the number of records always matches
     * the number of devices the scan found. An unsupported device is kept, but it is marked
     * "not connectable" and no Connect action is offered for it.
     */
    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.toDiscovered(bonded: Boolean = false): DiscoveredDevice? {
        val address = address ?: return null
        val name = runCatching { name }.getOrNull()?.takeIf { it.isNotBlank() }
        val deviceClass = runCatching { bluetoothClass?.deviceClass ?: 0 }.getOrDefault(0)
        val verdict = BluetoothPeerFilter.verdict(name, deviceClass)
        val paired = bonded ||
            runCatching { bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        val connected = _peers.value.any { it.linkLabel == address }
        return DiscoveredDevice(
            id = address,
            name = name ?: when (verdict) {
                BluetoothPeerFilter.Verdict.UNSUPPORTED_PLATFORM -> "iOS device"
                BluetoothPeerFilter.Verdict.NOT_A_PEER_DEVICE -> "Bluetooth accessory"
                BluetoothPeerFilter.Verdict.PEER_CANDIDATE -> "Bluetooth device"
            },
            address = address,
            transport = TransportType.BLUETOOTH,
            isConnected = connected,
            connectable = BluetoothPeerFilter.canConnect(verdict),
            detail = if (connected) "Connected to RESQNET"
            else BluetoothPeerFilter.describe(verdict, paired)
        )
    }

    /**
     * Honest end-of-scan text: the total number of devices the scan found and how many of them can
     * run RESQNET. A headset is a discovered device, but it is not a RESQNET peer.
     */
    private fun scanFinishedDetail(): String {
        val found = _discovered.value
        return when (found.size) {
            0 -> "Scan finished · no device found"
            1 -> {
                val candidates = found.count { it.connectable }
                "Scan finished · 1 device found · $candidates may run RESQNET"
            }

            else -> {
                val candidates = found.count { it.connectable }
                "Scan finished · ${found.size} devices found · $candidates may run RESQNET"
            }
        }
    }

    /** Keeps the discovered list in step with the real link state. */
    private fun markDiscoveredLink(address: String, connected: Boolean) {
        _discovered.update { list ->
            list.map { device ->
                if (device.address == address) device.copy(isConnected = connected) else device
            }
        }
    }

    private fun scheduleDiscoveryExpiry() {
        discoveryExpiryJob?.cancel()
        discoveryExpiryJob = scope.launch {
            delay(DISCOVERY_RESULT_TTL_MS)
            val expired = _discovered.value.filterNot { it.isConnected }
            if (expired.isEmpty()) return@launch
            _discovered.update { list -> list.filter { it.isConnected } }
            _events.tryEmit(TransportEvent.DiscoveryChanged(type))
            if (running && links.isEmpty()) {
                setStatus(TransportStatus.IDLE, "Scan results expired · press Search to scan again")
            }
        }
    }

    private fun mergeDiscovered(device: DiscoveredDevice) {
        _discovered.update { list ->
            (list.filterNot { it.id == device.id } + device).sortedBy { it.name.lowercase() }
        }
        _events.tryEmit(TransportEvent.DiscoveryChanged(type))
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        runCatching {
            // ACTION_FOUND, ACTION_DISCOVERY_FINISHED and the adapter state come from the Android
            // Bluetooth stack, so they are system broadcasts: a NOT_EXPORTED receiver receives none
            // of them on Android 13+, and a finished scan never expired its results.
            ContextCompat.registerReceiver(
                context,
                discoveryReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }
    }

    private fun unregisterReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(discoveryReceiver) }
        receiverRegistered = false
    }

    private fun setStatus(status: TransportStatus, detail: String? = null) {
        _status.value = TransportState(
            type = type,
            status = status,
            detail = detail,
            supported = adapter != null
        )
    }

    private fun Intent.parcelableDevice(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private companion object {
        const val TAG = "BluetoothTransport"

        /** How long a Bluetooth scan result stays listed after the scan ends. */
        const val DISCOVERY_RESULT_TTL_MS = 90_000L

        /** Upper bound for one Bluetooth scan window. */
        const val SCAN_WINDOW_MS = 20_000L

        const val SCAN_RESTART_DELAY_MS = 800L

        /** Time allowed for the user to accept the pairing request on both phones. */
        const val BOND_TIMEOUT_MS = 25_000L
        const val BOND_POLL_INTERVAL_MS = 500L
    }
}
