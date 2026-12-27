package com.resqnet.mesh

import android.content.Context
import android.os.BatteryManager
import android.util.Log
import com.resqnet.core.IdFactory
import com.resqnet.core.MeshConstants
import com.resqnet.data.database.entity.BroadcastEntity
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.database.entity.OutboxEntity
import com.resqnet.data.database.entity.SafetyStatusEntity
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.database.entity.SosCancellationEntity
import com.resqnet.data.model.BroadcastCategory
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.MessageType
import com.resqnet.data.model.MeshMode
import com.resqnet.data.model.Priority
import com.resqnet.data.model.SafetyStatus
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import com.resqnet.data.model.TransportStatus
import com.resqnet.data.model.TransportType
import com.resqnet.data.model.UserRole
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.data.repository.BroadcastRepository
import com.resqnet.data.repository.MessageRepository
import com.resqnet.data.repository.NetworkEventRepository
import com.resqnet.data.repository.OutboxRepository
import com.resqnet.data.repository.PeerRepository
import com.resqnet.data.repository.RescueRepository
import com.resqnet.data.repository.SafetyRepository
import com.resqnet.data.repository.SosRepository
import com.resqnet.data.repository.SosCancellationRepository
import com.resqnet.data.repository.RescueTrustRepository
import com.resqnet.data.repository.UserRepository
import com.resqnet.bluetooth.BluetoothTransport
import com.resqnet.discovery.NearbyDevice
import com.resqnet.discovery.NearbyDeviceRegistry
import com.resqnet.location.EmergencyLocationRules
import com.resqnet.location.GeoMath
import com.resqnet.location.IncomingLocationRules
import com.resqnet.location.LocationProvider
import com.resqnet.location.LocationSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import com.resqnet.notifications.RescueNotifier
import com.resqnet.security.DeviceIdentity
import com.resqnet.security.SosCancellationRules
import com.resqnet.wifi.WifiDirectTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * The mesh engine: node discovery, store-and-forward routing, duplicate suppression, TTL handling
 * and delivery acknowledgements on top of the Bluetooth and Wi-Fi Direct transports.
 *
 * A message is only marked DELIVERED when the destination device returns a signed ACK envelope;
 * handing an envelope to a peer marks it SENT, and relaying marks it FORWARDED.
 */
@Singleton
class MeshNetworkManager @Inject constructor(
    private val bluetooth: BluetoothTransport,
    private val wifi: WifiDirectTransport,
    private val identity: DeviceIdentity,
    private val userRepository: UserRepository,
    private val prefs: UserPreferences,
    private val peerRepository: PeerRepository,
    private val rescueRepository: RescueRepository,
    private val messageRepository: MessageRepository,
    private val sosRepository: SosRepository,
    private val cancellationRepository: SosCancellationRepository,
    private val trustRepository: RescueTrustRepository,
    private val broadcastRepository: BroadcastRepository,
    private val safetyRepository: SafetyRepository,
    private val outboxRepository: OutboxRepository,
    private val eventRepository: NetworkEventRepository,
    private val dedupe: EnvelopeDeduplicator,
    private val codec: MeshEnvelopeCodec,
    private val factory: EnvelopeFactory,
    private val router: MessageRouter,
    private val notifier: RescueNotifier,
    private val nearbyRegistry: NearbyDeviceRegistry,
    private val coordinator: ConnectivityCoordinator,
    private val liveLocations: com.resqnet.location.LiveLocationTracker,
    private val locationProvider: LocationProvider,
    @ApplicationContext private val context: Context,
    private val scope: CoroutineScope
) {
    /** Last restart attempt per radio, so a broken transport is retried slowly, not in a loop. */
    private val lastRecoveryAt = mutableMapOf<TransportType, Long>()
    private val running = MutableStateFlow(false)
    private val counters = MutableStateFlow(MeshCounters())
    private val startMutex = Mutex()
    private var started = false
    private var schedulerJob: Job? = null
    private var heartbeatJob: Job? = null
    private val collectorJobs = mutableListOf<Job>()

    private val transports: List<MeshTransport> get() = listOf(bluetooth, wifi)

    private val _voiceFrames = MutableSharedFlow<VoiceFrame>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /**
     * Live push-to-talk frames from linked peers. They are delivered as they arrive and are never
     * stored, forwarded or acknowledged; a late frame is dropped by the receiver.
     */
    val voiceFrames: SharedFlow<VoiceFrame> = _voiceFrames.asSharedFlow()

    private val transportStates = combine(bluetooth.status, wifi.status) { b, w -> listOf(b, w) }

    private val allPeers = combine(bluetooth.peers, wifi.peers) { b, w -> b + w }

    val peers: StateFlow<List<TransportPeer>> = allPeers
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val discoveredDevices: StateFlow<List<DiscoveredDevice>> =
        combine(bluetooth.discovered, wifi.discovered) { b, w -> b + w }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * The classified nearby list: connected, verified, discovered in this session, unavailable and
     * previously known. Only the current discovery session can produce "discovered".
     */
    val nearbyDevices: StateFlow<List<NearbyDevice>> get() = nearbyRegistry.devices

    private val noPairedDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())

    /** Bluetooth bonded devices: remembered by Android, not necessarily in range. */
    val pairedDevices: StateFlow<List<DiscoveredDevice>>
        get() = bluetooth.paired ?: noPairedDevices

    val state: StateFlow<MeshState> = combine(
        running,
        transportStates,
        allPeers,
        outboxRepository.observePendingCount(),
        counters
    ) { isRunning, transportsState, peerList, pending, meshCounters ->
        MeshState(
            running = isRunning,
            mode = computeMode(isRunning, transportsState, peerList),
            transports = transportsState,
            peers = peerList,
            pendingEnvelopes = pending,
            counters = meshCounters
        )
    }.stateIn(scope, SharingStarted.Eagerly, MeshState())

    suspend fun start() = startMutex.withLock {
        if (started) return@withLock
        started = true
        running.value = true
        peerRepository.loadPinnedKeys()
        notifier.ensureChannels()
        // A fresh engine start is a fresh discovery session: results from an earlier run never
        // appear as "nearby" again.
        nearbyRegistry.beginDiscoverySession()
        nearbyRegistry.start()
        // One failed merge must never stop the discovery pipeline: before this, a single exception
        // killed the collector, so Bluetooth kept listing devices while the nearby list stayed empty.
        collectorJobs += scope.launch {
            discoveredDevices.collect { devices ->
                runCatching { nearbyRegistry.onDiscovered(devices) }
                    .onFailure { Log.w(TAG, "Discovery merge failed: ${it.javaClass.simpleName}") }
            }
        }
        collectorJobs += scope.launch {
            allPeers.collect { peers ->
                runCatching { nearbyRegistry.onPeers(peers) }
                    .onFailure { Log.w(TAG, "Peer merge failed: ${it.javaClass.simpleName}") }
            }
        }

        collectorJobs += scope.launch {
            bluetooth.events.collect { safeOnTransportEvent(it) }
        }
        collectorJobs += scope.launch {
            wifi.events.collect { safeOnTransportEvent(it) }
        }
        // Record how the delivery path changes (internet appears, a radio comes back, a peer links)
        // so the event log explains later why something was queued or sent.
        var lastSummary: String? = null
        collectorJobs += scope.launch {
            coordinator.route.collect { route ->
                if (route.summary != lastSummary) {
                    lastSummary = route.summary
                    logEvent("ROUTE", route.summary)
                }
            }
        }

        transports.forEach { transport ->
            runCatching { transport.start() }
                .onFailure { logEvent("TRANSPORT_START_FAILED", transport.type.name, transport.type) }
        }

        schedulerJob = scope.launch { schedulerLoop() }
        heartbeatJob = scope.launch { heartbeatLoop() }
        logEvent("MESH_STARTED", "Mesh engine started")
    }

    suspend fun stop() = startMutex.withLock {
        if (!started) return@withLock
        started = false
        running.value = false
        schedulerJob?.cancel()
        heartbeatJob?.cancel()
        collectorJobs.forEach { it.cancel() }
        collectorJobs.clear()
        transports.forEach { transport -> runCatching { transport.stop() } }
        nearbyRegistry.stop()
        logEvent("MESH_STOPPED", "Mesh engine stopped")
    }

    fun isRunning(): Boolean = started

    // ---------------------------------------------------------------- sending

    suspend fun sendChat(
        recipientId: String?,
        text: String,
        control: RescueControlPayload? = null,
        location: LocationSnapshot? = null,
        liveLocation: Boolean = false,
        locationSequence: Long? = null
    ): Result<String> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val clean = text.trim()
        require(clean.isNotEmpty() || location != null) { "Message is empty" }
        require(clean.length <= MeshConstants.MAX_CHAT_CHARS) { "Message is too long" }
        val body = clean.ifEmpty { "Shared location" }

        val destination = recipientId ?: MeshConstants.BROADCAST_DESTINATION
        val ttl = prefs.current().defaultTtl
        val message = messageRepository.createOutgoing(
            senderId = user.userId,
            senderName = user.displayName,
            recipientId = destination,
            body = body,
            ttl = ttl,
            latitude = location?.latitude,
            longitude = location?.longitude,
            accuracyMeters = location?.accuracyMeters,
            locationTimestamp = location?.timestamp,
            locationIsStale = location?.isStale ?: false
        )
        val payload = codec.encodeChat(
            ChatPayload(
                text = body,
                latitude = location?.latitude,
                longitude = location?.longitude,
                accuracyMeters = location?.accuracyMeters,
                locationTimestamp = location?.timestamp,
                locationIsStale = location?.isStale ?: false,
                control = control,
                liveLocation = liveLocation,
                locationSequence = locationSequence
            )
        )
        val envelope = factory.create(
            id = message.id,
            kind = MessageType.CHAT,
            destinationId = destination,
            refId = message.id,
            ttl = ttl,
            expiresAt = System.currentTimeMillis() + CHAT_LIFETIME_MS,
            priority = Priority.MEDIUM,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = payload
        )
        enqueueAndDispatch(envelope)
        message.id
    }

    /**
     * Re-queues a chat that previously failed or expired.
     *
     * A fresh envelope id is used on purpose: every device remembers envelope ids, so replaying the
     * old one would be suppressed as a duplicate and the message would never be acknowledged. The
     * outbox row and the acknowledgement lookup stay tied to the message through `refId`.
     */
    suspend fun resendChat(messageId: String): Result<Unit> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val message = messageRepository.getById(messageId) ?: error("Message not found")
        require(message.isMine) { "Only messages sent from this device can be resent" }
        val ttl = prefs.current().defaultTtl
        val payload = codec.encodeChat(
            ChatPayload(
                text = message.body,
                latitude = message.latitude,
                longitude = message.longitude,
                accuracyMeters = message.locationAccuracyMeters,
                locationTimestamp = message.locationTimestamp,
                locationIsStale = message.locationIsStale
            )
        )
        val envelope = factory.create(
            id = IdFactory.envelope(),
            kind = MessageType.CHAT,
            destinationId = message.recipientId,
            refId = message.id,
            ttl = ttl,
            expiresAt = System.currentTimeMillis() + CHAT_LIFETIME_MS,
            priority = Priority.MEDIUM,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = payload
        )
        enqueueAndDispatch(envelope)
    }

    /**
     * Re-queues an SOS that never reached anybody (failed or still pending) without creating a new
     * emergency: the alert row and its id are reused, only the envelope id is fresh so that receivers
     * which already hold the alert do not suppress it as a duplicate and still acknowledge it.
     */
    suspend fun resendSos(alertId: String): Result<Unit> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val alert = sosRepository.getById(alertId) ?: error("Alert not found on this device")
        require(alert.isMine && alert.senderId == identity.deviceId) {
            "Only an alert raised on this device can be re-sent"
        }
        require(!alert.status.isFinal) { "This alert is closed and cannot be re-sent" }
        val expiresAt = alert.createdAt + SOS_LIFETIME_MS
        require(expiresAt > System.currentTimeMillis()) {
            "This alert has expired; raise a new SOS instead"
        }
        val payload = codec.encodeSos(sosPayload(alert))
        val envelope = factory.create(
            id = IdFactory.envelope(),
            kind = MessageType.SOS,
            destinationId = MeshConstants.BROADCAST_DESTINATION,
            refId = alert.id,
            ttl = prefs.current().defaultTtl,
            expiresAt = expiresAt,
            priority = alert.priority,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = payload
        )
        enqueueAndDispatch(envelope)
    }

    /** Re-queues a broadcast that is still valid; an expired broadcast must be published again. */
    suspend fun resendBroadcast(broadcastId: String): Result<Unit> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val broadcast = broadcastRepository.getById(broadcastId)
            ?: error("Broadcast not found on this device")
        require(broadcast.isMine && broadcast.senderId == identity.deviceId) {
            "Only a broadcast sent from this device can be re-sent"
        }
        require(broadcast.expiresAt > System.currentTimeMillis()) {
            "This broadcast has expired; publish a new one"
        }
        val payload = codec.encodeBroadcast(
            BroadcastPayload(
                category = broadcast.category.name,
                content = broadcast.content,
                priority = broadcast.priority.name,
                expiresAt = broadcast.expiresAt
            )
        )
        val envelope = factory.create(
            id = IdFactory.envelope(),
            kind = MessageType.BROADCAST,
            destinationId = MeshConstants.BROADCAST_DESTINATION,
            refId = broadcast.id,
            ttl = prefs.current().defaultTtl,
            expiresAt = broadcast.expiresAt,
            priority = broadcast.priority,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = payload
        )
        enqueueAndDispatch(envelope)
    }

    /**
     * Cancels an SOS raised on this device and publishes a signed cancellation event.
     *
     * The alert row is kept (status `CANCELLED`) and a `sos_cancellations` audit row carries the
     * event id, delivery state and acknowledgement. The envelope is addressed to the broadcast
     * channel, so devices that already hold the alert mark it cancelled instead of silently losing
     * it, and devices that reconnect later receive it from the outbox.
     */
    suspend fun cancelSos(alertId: String, reason: String? = null): Result<String> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val alert = sosRepository.getById(alertId) ?: error("Alert not found on this device")
        require(alert.isMine && alert.senderId == identity.deviceId) {
            "Only the device that raised an alert can cancel it"
        }
        if (alert.status.isFinal) return@runCatching alertId

        val cancellation = cancellationRepository.createLocal(
            sosId = alert.id,
            cancelledBy = user.userId,
            cancelledByName = user.displayName,
            reason = reason
        )
        sosRepository.updateStatus(alert.id, SosStatus.CANCELLED)

        val envelope = factory.create(
            id = cancellation.id,
            kind = MessageType.SOS_CANCELLATION,
            destinationId = MeshConstants.BROADCAST_DESTINATION,
            refId = cancellation.id,
            ttl = prefs.current().defaultTtl,
            expiresAt = System.currentTimeMillis() + CANCELLATION_LIFETIME_MS,
            priority = Priority.HIGH,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = codec.encodeSosCancellation(
                SosCancellationPayload(
                    sosId = alert.id,
                    cancelledBy = user.userId,
                    cancelledByName = user.displayName,
                    reason = reason,
                    cancelledAt = cancellation.createdAt
                )
            )
        )
        enqueueAndDispatch(envelope)
        cancellation.id
    }

    suspend fun publishSos(alert: SosAlertEntity): Result<Unit> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val payload = codec.encodeSos(sosPayload(alert))
        val envelope = factory.create(
            id = alert.id,
            kind = MessageType.SOS,
            destinationId = MeshConstants.BROADCAST_DESTINATION,
            refId = alert.id,
            ttl = alert.ttl,
            expiresAt = alert.createdAt + SOS_LIFETIME_MS,
            priority = alert.priority,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = payload
        )
        enqueueAndDispatch(envelope)
    }

    /**
     * Publishes an updated position for an SOS that is already active on this device.
     *
     * The packet keeps the alert id as refId and emergency id, and carries the next sequence
     * number, so receivers update the existing alert instead of creating a new emergency, and an
     * outdated update can never overwrite a newer position. When [gpsAvailable] is false the stored
     * coordinates are kept as "last known" and only the signal state is updated.
     */
    suspend fun publishSosLocationUpdate(
        alertId: String,
        latitude: Double?,
        longitude: Double?,
        accuracyMeters: Float?,
        fixTime: Long?,
        altitudeMeters: Double? = null,
        verticalAccuracyMeters: Float? = null,
        speedMps: Float? = null,
        bearingDegrees: Float? = null,
        gpsAvailable: Boolean,
        stale: Boolean = false
    ): Result<Boolean> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val alert = sosRepository.getById(alertId) ?: return@runCatching false
        if (!alert.isMine || alert.senderId != identity.deviceId) return@runCatching false
        if (alert.status.isFinal) return@runCatching false
        val now = System.currentTimeMillis()
        val expiresAt = alert.createdAt + SOS_LIFETIME_MS
        if (expiresAt <= now) return@runCatching false

        val battery = batteryPercent()
        val usableFix = gpsAvailable && EmergencyLocationRules.isAcceptableFix(
            latitude = latitude,
            longitude = longitude,
            fixTime = fixTime,
            accuracyMeters = accuracyMeters,
            now = now
        )
        val nextSequence = alert.locationSequence + 1L
        if (usableFix) {
            sosRepository.applyLocationUpdate(
                id = alertId,
                latitude = latitude!!,
                longitude = longitude!!,
                accuracyMeters = accuracyMeters,
                fixTime = fixTime!!,
                stale = stale,
                sequence = nextSequence,
                altitudeMeters = altitudeMeters,
                verticalAccuracyMeters = verticalAccuracyMeters,
                speedMps = speedMps,
                bearingDegrees = bearingDegrees,
                batteryPercent = battery,
                gpsAvailable = true,
                updatedAt = now
            )
        } else {
            sosRepository.updateSignal(
                id = alertId,
                gpsAvailable = false,
                batteryPercent = battery,
                updatedAt = now
            )
        }
        val updated = sosRepository.getById(alertId) ?: return@runCatching false
        val payload = sosPayload(
            alert = updated,
            sequence = nextSequence,
            gpsAvailable = usableFix,
            batteryPercent = battery
        )
        val envelope = factory.create(
            id = IdFactory.envelope(),
            kind = MessageType.SOS,
            destinationId = MeshConstants.BROADCAST_DESTINATION,
            refId = alert.id,
            ttl = prefs.current().defaultTtl,
            expiresAt = expiresAt,
            priority = alert.priority,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = codec.encodeSos(payload)
        )
        enqueueAndDispatch(envelope)
        logEvent(
            if (usableFix) "SOS_LOCATION_UPDATED" else "SOS_GPS_LOST",
            if (usableFix) "Position update ${payload.sequence} queued" else "GPS signal lost, last known position kept",
            null,
            alertId
        )
        true
    }

    /** Builds the structured emergency location packet from an alert row and the current device state. */
    private fun sosPayload(
        alert: SosAlertEntity,
        latitude: Double? = alert.latitude,
        longitude: Double? = alert.longitude,
        accuracyMeters: Float? = alert.locationAccuracyMeters,
        fixTime: Long? = alert.locationTimestamp,
        isStale: Boolean = alert.locationIsStale,
        altitudeMeters: Double? = alert.altitudeMeters,
        verticalAccuracyMeters: Float? = alert.verticalAccuracyMeters,
        speedMps: Float? = alert.speedMps,
        bearingDegrees: Float? = alert.bearingDegrees,
        batteryPercent: Int? = alert.batteryPercent,
        gpsAvailable: Boolean? = alert.gpsAvailable,
        sequence: Long = alert.locationSequence
    ): SosPayload {
        val now = System.currentTimeMillis()
        val age = fixTime?.let { (now - it).coerceAtLeast(0L) }
        return SosPayload(
            category = alert.category.name,
            description = alert.description,
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            locationTimestamp = fixTime,
            locationIsStale = isStale,
            packetVersion = EmergencyLocationRules.PACKET_VERSION,
            emergencyId = alert.id,
            senderId = alert.senderId,
            sequence = sequence,
            altitudeMeters = altitudeMeters,
            verticalAccuracyMeters = verticalAccuracyMeters,
            speedMps = speedMps,
            bearingDegrees = bearingDegrees,
            batteryPercent = batteryPercent ?: batteryPercent(),
            gpsAvailable = gpsAvailable ?: runCatching {
                locationProvider.hasPermission() && locationProvider.isLocationServiceEnabled()
            }.getOrDefault(false),
            locationAgeMs = age
        )
    }

    /** Battery percentage from the platform, or null when the device does not report it. */
    private fun batteryPercent(): Int? = com.resqnet.location.BatteryInfo.percent(context)

    suspend fun publishBroadcast(broadcast: BroadcastEntity): Result<Unit> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val payload = codec.encodeBroadcast(
            BroadcastPayload(
                category = broadcast.category.name,
                content = broadcast.content,
                priority = broadcast.priority.name,
                expiresAt = broadcast.expiresAt
            )
        )
        val envelope = factory.create(
            id = broadcast.id,
            kind = MessageType.BROADCAST,
            destinationId = MeshConstants.BROADCAST_DESTINATION,
            refId = broadcast.id,
            ttl = prefs.current().defaultTtl,
            expiresAt = broadcast.expiresAt,
            priority = broadcast.priority,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = payload
        )
        enqueueAndDispatch(envelope)
    }

    suspend fun publishSafetyStatus(
        status: SafetyStatus,
        note: String?,
        latitude: Double?,
        longitude: Double?
    ): Result<Unit> = runCatching {
        val user = userRepository.currentUser() ?: error("Create a local profile first")
        val record = safetyRepository.update(
            deviceId = user.userId,
            displayName = user.displayName,
            role = user.role,
            status = status,
            note = note,
            latitude = latitude,
            longitude = longitude,
            isMine = true
        )
        val payload = codec.encodeSafety(
            SafetyPayload(
                status = status.name,
                note = note,
                latitude = latitude,
                longitude = longitude
            )
        )
        val envelope = factory.create(
            id = "safety-${user.userId}-${record.updatedAt}",
            kind = MessageType.SAFETY_STATUS,
            destinationId = MeshConstants.BROADCAST_DESTINATION,
            refId = user.userId,
            ttl = prefs.current().defaultTtl,
            expiresAt = record.updatedAt + SAFETY_LIFETIME_MS,
            priority = Priority.MEDIUM,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = payload
        )
        enqueueAndDispatch(envelope)
    }

    // ---------------------------------------------------------------- public network control

    /**
     * "Scan Now" must produce a real scan.
     *
     * It starts the engine when the foreground service could not start it earlier, it restarts a
     * transport that was stopped by a missing permission or by a switched-off radio, and it reports
     * a failure instead of showing a scan that is not running. Before this, a phone that granted
     * permissions after the engine had started kept a dead transport until the whole app restarted.
     */
    suspend fun refreshDiscovery(): Boolean {
        if (!started) start()
        transports.forEach { transport ->
            val status = runCatching { transport.status.value.status }.getOrNull()
            if (status == TransportStatus.DISABLED ||
                status == TransportStatus.PERMISSION_REQUIRED ||
                status == TransportStatus.ERROR
            ) {
                runCatching { transport.start() }
                    .onFailure { logEvent("TRANSPORT_START_FAILED", transport.type.name, transport.type) }
            }
        }
        // Scan Now starts a new session, so devices that are gone stop being listed as discovered.
        nearbyRegistry.beginDiscoverySession()
        var any = false
        transports.forEach { transport ->
            any = runCatching { transport.startDiscovery() }.getOrDefault(false) || any
        }
        return any && started
    }

    suspend fun connectBluetooth(device: DiscoveredDevice): Boolean =
        runCatching { bluetooth.connect(device) }.getOrElse {
            logEvent("CONNECT_FAILED", "Bluetooth connection failed (${it.javaClass.simpleName})", TransportType.BLUETOOTH)
            false
        }

    suspend fun connectWifiDirect(device: DiscoveredDevice): Boolean =
        runCatching { wifi.connect(device) }.getOrElse {
            logEvent("CONNECT_FAILED", "Wi-Fi Direct connection failed (${it.javaClass.simpleName})", TransportType.WIFI_DIRECT)
            false
        }

    suspend fun disconnect(peerId: String) {
        bluetooth.disconnect(peerId)
        wifi.disconnect(peerId)
    }

    /**
     * Sends one live voice frame over an existing link to [peerId].
     *
     * Voice deliberately bypasses the outbox: a lost frame must not be replayed minutes later. The
     * frame still travels inside the authenticated, per-frame encrypted session of [PeerLink].
     * Returns false when no link is available or the frame is not a valid size.
     */
    suspend fun sendVoice(peerId: String, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > com.resqnet.voice.VoicePacket.MAX_PACKET_BYTES) return false
        if (bluetooth.peers.value.any { it.peerId == peerId } && bluetooth.sendVoice(peerId, bytes)) {
            return true
        }
        return wifi.peers.value.any { it.peerId == peerId } && wifi.sendVoice(peerId, bytes)
    }

    suspend fun retryPending() = dispatchQueued(force = true)

    suspend fun clearDedupeCache() = dedupe.clear()

    suspend fun diagnostics(): MeshDiagnostics = MeshDiagnostics(
        seenEnvelopes = runCatching { dedupe.persistentSize() }.getOrDefault(0),
        inMemoryDedupe = dedupe.memorySize(),
        pendingEnvelopes = runCatching { outboxRepository.pendingCount() }.getOrDefault(0),
        pinnedPeers = peerRepository.pinnedCount()
    )

    // ---------------------------------------------------------------- inbound path

    /**
     * One malformed message or a failed alert must never kill the transport collector and close
     * the app. Cancellation still propagates normally.
     */
    private suspend fun safeOnTransportEvent(event: TransportEvent) {
        try {
            onTransportEvent(event)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.w(TAG, "Transport event failed: ${error.javaClass.simpleName}")
        }
    }

    private suspend fun onTransportEvent(event: TransportEvent) {
        when (event) {
            is TransportEvent.PeerConnected -> {
                val user = userRepository.currentUser()
                runCatching {
                    peerRepository.recordConnection(
                        deviceId = event.peer.peerId,
                        displayName = event.peer.displayName,
                        role = event.peer.role,
                        publicKey = event.peer.publicKey,
                        transport = event.peer.transport,
                        address = event.peer.linkLabel
                    )
                }
                logEvent(
                    "PEER_CONNECTED",
                    "${event.peer.displayName} connected via ${event.peer.transport.label}",
                    event.peer.transport,
                    event.peer.peerId
                )
                notifier.notifyConnectionChange(event.peer.displayName, connected = true)
                if (user == null) return
                // A new link is the best moment to send: ignore the old retry backoff so a queued
                // message does not wait up to two minutes for the next scheduled attempt.
                dispatchQueued(force = true)
            }

            is TransportEvent.PeerDisconnected -> {
                logEvent(
                    "PEER_DISCONNECTED",
                    event.reason,
                    event.transport,
                    event.peerId
                )
                val name = runCatching { peerRepository.displayNameFor(event.peerId) }.getOrNull()
                notifier.notifyConnectionChange(name ?: event.peerId.takeLast(6), connected = false)
            }

            is TransportEvent.Payload -> handleInbound(event.peerId, event.transport, event.bytes)

            is TransportEvent.Voice -> _voiceFrames.tryEmit(
                VoiceFrame(peerId = event.peerId, transport = event.transport, bytes = event.bytes)
            )

            is TransportEvent.LinkFailed -> logEvent("LINK_FAILED", event.detail, event.transport)

            is TransportEvent.DiscoveryChanged -> Unit
        }
    }

    private suspend fun handleInbound(fromPeerId: String, transport: TransportType, bytes: ByteArray) {
        val now = System.currentTimeMillis()
        val envelope = codec.decode(bytes) ?: return
        if (!router.isValid(envelope, identity.deviceId, now)) return
        if (!peerRepository.isPinnedKeyValid(envelope.originId, envelope.originPublicKey)) {
            logEvent("KEY_MISMATCH", "Rejected envelope with a changed device key", transport, envelope.originId)
            return
        }
        if (dedupe.isDuplicate(envelope.id)) {
            // Answer a repeated envelope again: the sender only repeats while no acknowledgement
            // arrived. The duplicate is not stored or forwarded a second time.
            if (AcknowledgementRules.shouldReacknowledge(
                    isDuplicate = true,
                    kind = envelope.kind,
                    addressedToMe = router.isAddressedToMe(envelope, identity.deviceId)
                )
            ) {
                sendAcknowledgement(envelope)
            }
            return
        }
        val opened = factory.open(envelope) ?: return

        dedupe.markSeen(envelope.id, envelope.originId, envelope.hopCount)
        counters.update { it.copy(received = it.received + 1, lastActivityAt = now) }

        val addressedToMe = router.isAddressedToMe(envelope, identity.deviceId)
        when (opened.kind) {
            MessageType.CHAT -> if (addressedToMe) storeIncomingChat(opened)
            MessageType.SOS -> if (addressedToMe) storeIncomingSos(opened)
            MessageType.BROADCAST -> if (addressedToMe) storeIncomingBroadcast(opened)
            MessageType.SAFETY_STATUS -> if (addressedToMe) storeIncomingSafety(opened)
            MessageType.SOS_CANCELLATION -> if (addressedToMe) storeIncomingCancellation(opened)
            MessageType.ACKNOWLEDGEMENT -> handleAcknowledgement(opened, transport)
        }

        if (addressedToMe && opened.kind != MessageType.ACKNOWLEDGEMENT) {
            sendAcknowledgement(envelope)
        }

        val autoForward = prefs.current().autoForward
        if (router.canForward(envelope, autoForward)) {
            forward(envelope, fromPeerId)
        }
    }

    private suspend fun storeIncomingChat(opened: DecodedEnvelope) {
        val payload = codec.decodeChat(opened.payloadJson) ?: return
        val envelope = opened.envelope
        // Coordinates from another device are checked before they are stored. A NaN, an infinite
        // value or an out-of-range pair is dropped, so no marker can land at 0,0.
        val location = IncomingLocationRules.sanitize(
            latitude = payload.latitude,
            longitude = payload.longitude,
            accuracyMeters = payload.accuracyMeters,
            fixTime = payload.locationTimestamp,
            markedStale = payload.locationIsStale
        )
        if (!location.hasCoordinates && (payload.latitude != null || payload.longitude != null)) {
            logEvent(
                "LOCATION_REJECTED",
                "A message from ${envelope.originName} carried invalid coordinates",
                null,
                envelope.originId
            )
        }
        // Live updates are not chat history: they only move that device's marker, so a phone that
        // shares for an hour does not fill the chat list or post a notification every minute.
        if (payload.liveLocation) {
            if (location.hasCoordinates) {
                liveLocations.accept(
                    deviceId = envelope.originId,
                    deviceName = envelope.originName,
                    latitude = location.latitude!!,
                    longitude = location.longitude!!,
                    accuracyMeters = location.accuracyMeters,
                    fixTime = location.fixTime ?: envelope.createdAt,
                    sentAt = envelope.createdAt,
                    sequence = payload.locationSequence ?: 0L
                )
                logEvent(
                    "LIVE_LOCATION_RECEIVED",
                    "Live position from ${envelope.originName}",
                    null,
                    envelope.originId
                )
            }
            return
        }

        val message = MessageEntity(
            id = envelope.id,
            conversationKey = envelope.originId,
            senderId = envelope.originId,
            senderName = envelope.originName,
            recipientId = envelope.destinationId,
            type = MessageType.CHAT,
            body = payload.text.take(MeshConstants.MAX_CHAT_CHARS),
            latitude = location.latitude,
            longitude = location.longitude,
            locationAccuracyMeters = location.accuracyMeters,
            locationTimestamp = location.fixTime,
            locationIsStale = location.markedStale,
            createdAt = envelope.createdAt,
            receivedAt = System.currentTimeMillis(),
            ttl = envelope.ttl,
            hopCount = envelope.hopCount,
            status = DeliveryStatus.RECEIVED,
            isMine = false
        )
        val stored = messageRepository.saveIncoming(message)
        if (!stored) return
        logEvent("MESSAGE_RECEIVED", "Message from ${envelope.originName}", null, envelope.originId)

        val control = payload.control
        val handled = control != null && applyRescueControl(envelope, control)
        if (!handled && envelope.destinationId != MeshConstants.BROADCAST_DESTINATION) {
            notifier.notifyIncomingMessage(
                senderName = envelope.originName,
                body = payload.text,
                conversationId = envelope.originId
            )
        }
    }

    /**
     * Applies a rescue instruction that arrived inside a verified chat envelope.
     *
     * Only two devices act on it: the device that raised the alert (so its SOS stops showing as
     * unacknowledged) and the volunteer explicitly named as the assignee. The action is ignored for
     * any other device, and only a device claiming a rescue role can change anything.
     *
     * Returns true when the instruction was understood, so the caller does not also post a generic
     * "new message" notification.
     */
    private suspend fun applyRescueControl(
        envelope: MeshEnvelope,
        control: RescueControlPayload
    ): Boolean {
        if (envelope.originId == identity.deviceId) return true
        val actorRole = UserRole.fromWire(control.actorRole)
        if (!actorRole.canCoordinateRescue) return false

        // Rescue authority is a local trust decision (prototype model): a self-declared role plus a
        // valid signature is not enough, the sender's pinned key must have been enrolled on this
        // device. Untrusted instructions are logged and left as a readable chat line only.
        if (!trustRepository.isTrusted(envelope.originId, envelope.originPublicKey)) {
            logEvent(
                "RESCUE_UNTRUSTED",
                "${control.actorName} is not enrolled as a trusted coordinator on this device",
                null,
                envelope.originId
            )
            return false
        }

        val alert = runCatching { sosRepository.getById(control.sosId) }.getOrNull() ?: return false
        val isReporter = alert.senderId == identity.deviceId
        val isAssignee = control.targetId != null && control.targetId == identity.deviceId
        if (!isReporter && !isAssignee) return true

        val status = control.status?.let { wire -> SosStatus.entries.firstOrNull { it.name == wire } }

        if (isReporter && !alert.status.isFinal) {
            when (control.action) {
                RescueControlPayload.ACKNOWLEDGED -> sosRepository.updateStatus(
                    id = alert.id,
                    status = SosStatus.ACKNOWLEDGED,
                    acknowledged = true
                )

                RescueControlPayload.ASSIGNED -> sosRepository.assign(
                    id = alert.id,
                    assignedTo = control.targetId ?: envelope.originId,
                    assignedToName = control.targetName ?: control.actorName,
                    status = SosStatus.RESCUE_ASSIGNED
                )

                RescueControlPayload.STATUS -> if (status != null) {
                    sosRepository.updateStatus(alert.id, status)
                }

                RescueControlPayload.NOTE -> control.note?.let { note ->
                    sosRepository.updateNotes(alert.id, note.take(500))
                }
            }
        }

        if (control.action == RescueControlPayload.ASSIGNED || control.action == RescueControlPayload.ACKNOWLEDGED) {
            rescueRepository.record(
                sosId = alert.id,
                assignedBy = envelope.originId,
                assignedByName = control.actorName,
                assignedTo = control.targetId ?: envelope.originId,
                assignedToName = control.targetName ?: control.actorName,
                status = status ?: SosStatus.ACKNOWLEDGED,
                note = control.note ?: "${control.action.lowercase()} by ${control.actorName}"
            )
        }

        val category = alert.category.label
        when {
            control.action == RescueControlPayload.ASSIGNED && isAssignee ->
                notifier.notifyRescueUpdate(
                    key = (alert.id + "assign").hashCode(),
                    title = "You have been assigned",
                    text = "$category reported by ${alert.senderName}. " +
                        "Open Rescue for coordinates and status.",
                    urgent = true
                )

            isReporter -> notifier.notifyRescueUpdate(
                key = (alert.id + control.action).hashCode(),
                title = when (control.action) {
                    RescueControlPayload.ACKNOWLEDGED -> "Your SOS was acknowledged"
                    RescueControlPayload.STATUS -> "Rescue status updated"
                    RescueControlPayload.NOTE -> "Note from rescuers"
                    else -> "Rescue update"
                },
                text = control.note ?: buildString {
                    append(control.actorName)
                    if (control.status != null) append(" · ").append(status?.label ?: control.status)
                },
                urgent = control.action == RescueControlPayload.ACKNOWLEDGED
            )
        }

        logEvent(
            "RESCUE_${control.action}",
            "${control.actorName} · ${alert.id.take(12)}",
            null,
            envelope.originId
        )
        return true
    }

    private suspend fun storeIncomingSos(opened: DecodedEnvelope) {
        val raw = codec.decodeSos(opened.payloadJson) ?: return
        val envelope = opened.envelope
        val now = System.currentTimeMillis()
        if (!SosPayloadRules.isValid(raw, now)) {
            logEvent(
                "SOS_REJECTED",
                "An SOS from ${envelope.originName} carried an invalid packet",
                null,
                envelope.originId
            )
            return
        }
        val payload = SosPayloadRules.sanitize(raw, now)
        val category = SosCategory.entries.firstOrNull { it.name == payload.category } ?: SosCategory.OTHER
        val location = IncomingLocationRules.sanitize(
            latitude = payload.latitude,
            longitude = payload.longitude,
            accuracyMeters = payload.accuracyMeters,
            fixTime = payload.locationTimestamp,
            markedStale = payload.locationIsStale,
            now = now
        )
        if (!location.hasCoordinates && (payload.latitude != null || payload.longitude != null)) {
            logEvent(
                "LOCATION_REJECTED",
                "An SOS from ${envelope.originName} carried invalid coordinates",
                null,
                envelope.originId
            )
        }
        // A retransmitted SOS or a position update has a new envelope id but the same refId (the
        // reporter's alert id). Storing it under refId keeps exactly one alert per emergency: a
        // duplicate never re-alerts, and a newer position updates the stored coordinates.
        val alertId = com.resqnet.notifications.SosAlertRules.acceptedAlertId(
            envelopeId = envelope.id,
            refId = envelope.refId
        )
        val existing = sosRepository.getById(alertId)
        if (existing != null) {
            applyIncomingSosUpdate(existing, payload, location, envelope, alertId, now)
            return
        }
        val alert = SosAlertEntity(
            id = alertId,
            senderId = envelope.originId,
            senderName = envelope.originName,
            senderRole = UserRole.fromWire(envelope.originRole),
            category = category,
            description = payload.description.take(MeshConstants.MAX_DESCRIPTION_CHARS),
            latitude = location.latitude,
            longitude = location.longitude,
            locationAccuracyMeters = location.accuracyMeters,
            locationTimestamp = location.fixTime,
            locationIsStale = location.markedStale,
            createdAt = envelope.createdAt,
            ttl = envelope.ttl,
            priority = category.priority,
            status = SosStatus.NEW,
            deliveryStatus = DeliveryStatus.RECEIVED,
            isMine = false,
            updatedAt = now,
            hopCount = envelope.hopCount,
            altitudeMeters = payload.altitudeMeters,
            verticalAccuracyMeters = payload.verticalAccuracyMeters,
            speedMps = payload.speedMps,
            bearingDegrees = payload.bearingDegrees,
            batteryPercent = payload.batteryPercent,
            gpsAvailable = payload.gpsAvailable,
            locationSequence = payload.sequence,
            locationUpdatedAt = if (location.hasCoordinates) now else null
        )
        if (sosRepository.saveIncoming(alert)) {
            logEvent("SOS_RECEIVED", "${category.label} from ${envelope.originName}", null, envelope.originId)
            try {
                notifier.notifyIncomingSos(alert)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.w(TAG, "SOS alert failed: ${error.javaClass.simpleName}")
            }
        }
    }

    /**
     * Applies a repeated SOS packet to an alert this device already holds.
     *
     * Only the reporter's own device may update it (envelope origin, stored sender and packet
     * sender must all agree). A newer position replaces the stored one; an older or duplicate
     * position is ignored. The emergency is never re-alerted.
     */
    private suspend fun applyIncomingSosUpdate(
        existing: SosAlertEntity,
        payload: SosPayload,
        location: com.resqnet.location.IncomingLocation,
        envelope: MeshEnvelope,
        alertId: String,
        now: Long
    ) {
        if (existing.isMine) return
        val senderMatches = existing.senderId == envelope.originId &&
            (payload.senderId == null || payload.senderId == envelope.originId)
        if (!senderMatches) {
            logEvent(
                "SOS_UPDATE_REJECTED",
                "An SOS update did not come from the reporter of ${alertId.take(12)}",
                null,
                envelope.originId
            )
            return
        }
        var changed = false
        if (location.hasCoordinates && location.fixTime != null &&
            EmergencyLocationRules.isAcceptableFix(
                latitude = location.latitude,
                longitude = location.longitude,
                fixTime = location.fixTime,
                accuracyMeters = location.accuracyMeters,
                now = now
            )
        ) {
            changed = sosRepository.applyLocationUpdate(
                id = alertId,
                latitude = location.latitude!!,
                longitude = location.longitude!!,
                accuracyMeters = location.accuracyMeters,
                fixTime = location.fixTime,
                stale = location.markedStale,
                sequence = payload.sequence,
                altitudeMeters = payload.altitudeMeters,
                verticalAccuracyMeters = payload.verticalAccuracyMeters,
                speedMps = payload.speedMps,
                bearingDegrees = payload.bearingDegrees,
                batteryPercent = payload.batteryPercent,
                gpsAvailable = payload.gpsAvailable,
                updatedAt = now
            )
            if (changed) {
                logEvent(
                    "SOS_LOCATION_UPDATED",
                    "New position for ${existing.category.label} from ${envelope.originName}",
                    null,
                    envelope.originId
                )
            }
        }
        if (!changed && (payload.gpsAvailable != null || payload.batteryPercent != null)) {
            sosRepository.updateSignal(
                id = alertId,
                gpsAvailable = payload.gpsAvailable ?: existing.gpsAvailable,
                batteryPercent = payload.batteryPercent ?: existing.batteryPercent,
                updatedAt = now
            )
        }
    }

    private suspend fun storeIncomingBroadcast(opened: DecodedEnvelope) {
        val payload = codec.decodeBroadcast(opened.payloadJson) ?: return
        val envelope = opened.envelope
        val category = BroadcastCategory.entries.firstOrNull { it.name == payload.category }
            ?: BroadcastCategory.SAFETY_INFO
        val broadcast = BroadcastEntity(
            id = envelope.id,
            senderId = envelope.originId,
            senderName = envelope.originName,
            category = category,
            content = payload.content.take(MeshConstants.MAX_BROADCAST_CHARS),
            priority = category.priority,
            createdAt = envelope.createdAt,
            expiresAt = minOf(envelope.expiresAt, payload.expiresAt),
            receivedAt = System.currentTimeMillis(),
            isMine = false,
            deliveryStatus = DeliveryStatus.RECEIVED,
            hopCount = envelope.hopCount
        )
        if (broadcastRepository.saveIncoming(broadcast)) {
            logEvent("BROADCAST_RECEIVED", "${category.label} from ${envelope.originName}", null, envelope.originId)
            notifier.notifyBroadcast(broadcast)
        }
    }

    /**
     * Applies a cancellation only when the signed envelope comes from the device that raised the
     * alert. The alert row is kept with status `CANCELLED` (never deleted) and a `sos_cancellations`
     * row preserves the event, its delivery state and its acknowledgement.
     */
    private suspend fun storeIncomingCancellation(opened: DecodedEnvelope) {
        val payload = codec.decodeSosCancellation(opened.payloadJson) ?: return
        val envelope = opened.envelope
        val alert = sosRepository.getById(payload.sosId)
        if (alert == null) {
            logEvent(
                "CANCELLATION_IGNORED",
                "Cancellation for an alert this device does not hold",
                null,
                envelope.originId
            )
            return
        }
        if (!SosCancellationRules.isAuthenticReporter(
                alertSenderId = alert.senderId,
                envelopeOriginId = envelope.originId,
                payloadCancelledBy = payload.cancelledBy
            )
        ) {
            logEvent(
                "CANCELLATION_REJECTED",
                "Cancellation was not signed by the reporter of ${alert.id.take(12)}",
                null,
                envelope.originId
            )
            return
        }
        val wasOpen = alert.status.isOpen
        val stored = cancellationRepository.insertIncoming(
            SosCancellationEntity(
                id = envelope.id,
                sosId = alert.id,
                cancelledBy = payload.cancelledBy,
                cancelledByName = payload.cancelledByName,
                reason = payload.reason,
                createdAt = payload.cancelledAt,
                receivedAt = System.currentTimeMillis(),
                isMine = false,
                deliveryStatus = DeliveryStatus.RECEIVED
            )
        )
        if (!stored) return

        sosRepository.applyRemoteCancellation(alert.id)
        logEvent(
            "SOS_CANCELLED",
            "${alert.senderName} cancelled ${alert.category.label}",
            null,
            envelope.originId
        )
        if (wasOpen) {
            notifier.notifyRescueUpdate(
                key = (alert.id + "cancel").hashCode(),
                title = "SOS cancelled",
                text = "${alert.senderName} cancelled the ${alert.category.label} alert. " +
                    "It stays in history as cancelled.",
                urgent = false
            )
        }
    }

    private suspend fun storeIncomingSafety(opened: DecodedEnvelope) {
        val payload = codec.decodeSafety(opened.payloadJson) ?: return
        val envelope = opened.envelope
        val status = SafetyStatus.entries.firstOrNull { it.name == payload.status } ?: SafetyStatus.NEED_HELP
        safetyRepository.update(
            deviceId = envelope.originId,
            displayName = envelope.originName,
            role = UserRole.fromWire(envelope.originRole),
            status = status,
            note = payload.note?.take(200),
            latitude = payload.latitude?.takeIf { GeoMath.isValidLatitude(it) },
            longitude = payload.longitude?.takeIf { GeoMath.isValidLongitude(it) }
                ?.takeIf { GeoMath.isValidLatitude(payload.latitude) },
            isMine = false
        )
        logEvent("SAFETY_UPDATE", "${envelope.originName} is ${status.label}", null, envelope.originId)
    }

    private suspend fun handleAcknowledgement(opened: DecodedEnvelope, transport: TransportType) {
        val envelope = opened.envelope
        val ack = codec.decodeAck(opened.payloadJson) ?: return
        val entry = outboxRepository.get(envelope.refId) ?: outboxRepository.getByRef(envelope.refId).firstOrNull()
            ?: return
        markDomainDelivered(entry.kind, entry.refId, envelope.originName)
        outboxRepository.remove(entry.envelopeId)
        if (entry.kind == MessageType.CHAT.name) {
            messageRepository.recordDelivery(
                messageId = entry.refId,
                peerId = envelope.originId,
                transport = transport,
                hopCount = envelope.hopCount,
                state = DeliveryStatus.DELIVERED
            )
        }
        if (entry.kind == MessageType.SOS.name) {
            val alert = sosRepository.getById(entry.refId)
            if (alert != null) notifier.notifySosAcknowledged(alert, envelope.originName)
        }
        counters.update { it.copy(lastActivityAt = System.currentTimeMillis()) }
        logEvent("DELIVERY_ACK", "${envelope.originName} acknowledged ${entry.kind.lowercase()}", null, envelope.originId)
    }

    private suspend fun markDomainDelivered(kind: String, refId: String, byName: String) {
        when (kind) {
            MessageType.CHAT.name -> messageRepository.updateStatus(
                id = refId,
                status = DeliveryStatus.DELIVERED,
                acknowledged = true
            )

            MessageType.SOS.name -> sosRepository.updateDelivery(
                id = refId,
                status = DeliveryStatus.DELIVERED,
                acknowledged = true
            )

            MessageType.BROADCAST.name -> broadcastRepository.updateDelivery(refId, DeliveryStatus.DELIVERED)
            MessageType.SOS_CANCELLATION.name -> cancellationRepository.updateDelivery(
                id = refId,
                status = DeliveryStatus.DELIVERED,
                acknowledged = true,
                acknowledgedByName = byName
            )
            else -> Unit
        }
    }

    private suspend fun sendAcknowledgement(original: MeshEnvelope) {
        val user = userRepository.currentUser() ?: return
        val ackId = "ack-${original.id}-${identity.deviceId.takeLast(8)}"
        if (outboxRepository.get(ackId) != null) return
        val now = System.currentTimeMillis()
        val envelope = factory.create(
            id = ackId,
            kind = MessageType.ACKNOWLEDGEMENT,
            destinationId = original.originId,
            refId = original.id,
            ttl = 4,
            expiresAt = now + ACK_LIFETIME_MS,
            priority = Priority.MEDIUM,
            originName = user.displayName,
            originRole = user.role,
            payloadJson = codec.encodeAck(AckPayload(identity.deviceId, now))
        )
        // An acknowledgement is best-effort and is never acknowledged itself. Keeping it in the
        // outbox made it retry for 30 minutes and inflated the pending count. Send it directly;
        // the duplicate-envelope path re-sends an ACK if the original arrives again.
        dispatchEnvelope(envelope)
    }

    // ---------------------------------------------------------------- outbound path

    private suspend fun enqueueAndDispatch(envelope: MeshEnvelope, trackDelivery: Boolean = true) {
        outboxRepository.enqueue(
            OutboxEntity(
                envelopeId = envelope.id,
                targetId = envelope.destinationId,
                kind = envelope.kind,
                refId = envelope.refId,
                envelopeJson = codec.encode(envelope).decodeToString(),
                createdAt = envelope.createdAt,
                expiresAt = envelope.expiresAt,
                ttl = envelope.ttl,
                attempts = 0,
                nextAttemptAt = System.currentTimeMillis(),
                state = DeliveryStatus.QUEUED
            )
        )
        if (trackDelivery) {
            markDomain(envelope.kind, envelope.refId, DeliveryStatus.QUEUED)
        }
        dispatchEnvelope(envelope)
    }

    private suspend fun dispatchEnvelope(envelope: MeshEnvelope): Boolean {
        val endpoints = endpoints()
        if (endpoints.isEmpty()) {
            logEvent("QUEUED", "No peer connected, envelope stored for later delivery")
            return false
        }
        val targets = router.forwardTargets(envelope, endpoints)
        if (targets.isEmpty()) return false

        var sent = 0
        for (target in targets) {
            if (sendToPeer(target.peerId, codec.encode(envelope))) sent++
        }
        if (sent == 0) return false

        val now = System.currentTimeMillis()
        val entry = outboxRepository.get(envelope.id)
        outboxRepository.scheduleRetry(
            envelopeId = envelope.id,
            attempts = (entry?.attempts ?: 0) + 1,
            nextAttemptAt = now + backoff(entry?.attempts ?: 0),
            state = DeliveryStatus.SENT
        )
        markDomain(envelope.kind, envelope.refId, DeliveryStatus.SENT)
        counters.update { it.copy(sent = it.sent + 1, lastActivityAt = now) }
        return true
    }

    private suspend fun forward(envelope: MeshEnvelope, fromPeerId: String) {
        val next = router.nextHop(envelope, identity.deviceId)
        val targets = router.forwardTargets(next, endpoints(), excludePeerId = fromPeerId, myDeviceId = identity.deviceId)
        if (targets.isEmpty()) return
        var sent = 0
        for (target in targets) {
            if (sendToPeer(target.peerId, codec.encode(next))) sent++
        }
        if (sent > 0) {
            counters.update {
                it.copy(forwarded = it.forwarded + 1, lastActivityAt = System.currentTimeMillis())
            }
            logEvent("ENVELOPE_FORWARDED", "Relayed ${envelope.kind.lowercase()} (ttl ${next.ttl})")
        }
    }

    private suspend fun dispatchQueued(force: Boolean = false) {
        val entries = runCatching {
            if (force) outboxRepository.pending() else outboxRepository.ready()
        }.getOrDefault(emptyList())
        for (entry in entries) {
            val envelope = codec.decode(entry.envelopeJson.toByteArray()) ?: continue
            if (envelope.expiresAt <= System.currentTimeMillis()) {
                failEnvelope(entry, "Envelope expired before delivery")
                continue
            }
            val sent = dispatchEnvelope(envelope)
            if (!sent && entry.attempts + 1 >= MeshConstants.OUTBOX_MAX_ATTEMPTS) {
                failEnvelope(entry, "No reachable participant")
            }
        }
    }

    private suspend fun failEnvelope(entry: OutboxEntity, reason: String) {
        outboxRepository.markState(entry.envelopeId, DeliveryStatus.FAILED, reason)
        outboxRepository.remove(entry.envelopeId)
        markDomain(entry.kind, entry.refId, DeliveryStatus.FAILED)
        logEvent("DELIVERY_FAILED", reason)
    }

    private suspend fun markDomain(kind: String, id: String, status: DeliveryStatus) {
        when (kind) {
            MessageType.CHAT.name -> messageRepository.updateStatus(id, status)
            MessageType.SOS.name -> sosRepository.updateDelivery(id, status)
            MessageType.BROADCAST.name -> broadcastRepository.updateDelivery(id, status)
            MessageType.SOS_CANCELLATION.name -> cancellationRepository.updateDelivery(id, status)
            else -> Unit
        }
    }

    private suspend fun sendToPeer(peerId: String, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        // Socket writes can block up to the link write timeout. Never run them on the UI thread:
        // sendChat is called directly from the chat ViewModel.
        if (bluetooth.peers.value.any { it.peerId == peerId }) {
            if (bluetooth.send(peerId, bytes)) return@withContext true
        }
        if (wifi.peers.value.any { it.peerId == peerId }) {
            if (wifi.send(peerId, bytes)) return@withContext true
        }
        false
    }

    private fun endpoints(): List<PeerEndpoint> =
        (bluetooth.peers.value.map { PeerEndpoint(it.peerId, TransportType.BLUETOOTH) } +
            wifi.peers.value.map { PeerEndpoint(it.peerId, TransportType.WIFI_DIRECT) })
            .distinctBy { it.peerId }

    // ---------------------------------------------------------------- loops

    private suspend fun schedulerLoop() {
        while (scope.isActive) {
            delay(MeshConstants.OUTBOX_RETRY_INTERVAL_MS)
            runCatching {
                // An envelope that outlived its validity window is a failure, not a silent deletion:
                // the sender must see "failed", never an optimistic "queued" forever.
                outboxRepository.expired().forEach { entry ->
                    runCatching { failEnvelope(entry, "Expired before delivery") }
                }
                outboxRepository.pruneExpired()
                recoverTransports()
                dispatchQueued()
            }
        }
    }

    /**
     * Brings a radio back without a restart or a user action.
     *
     * A transport stopped by a denied permission, a switched-off adapter or a failed Wi-Fi Direct
     * channel stays dead for the whole session unless it is started again. The retry is throttled
     * and skipped while that radio still has links, so it cannot disturb a working connection or
     * drain the battery with repeated initialisation.
     */
    private suspend fun recoverTransports() {
        val now = System.currentTimeMillis()
        transports.forEach { transport ->
            if (transport.peers.value.isNotEmpty()) return@forEach
            val status = runCatching { transport.status.value.status }.getOrNull()
            val recoverable = status == TransportStatus.DISABLED ||
                status == TransportStatus.PERMISSION_REQUIRED ||
                status == TransportStatus.ERROR
            if (!recoverable) return@forEach
            val last = lastRecoveryAt[transport.type] ?: 0L
            if (now - last < TRANSPORT_RECOVERY_INTERVAL_MS) return@forEach
            lastRecoveryAt[transport.type] = now
            runCatching { transport.start() }
                .onFailure { logEvent("TRANSPORT_START_FAILED", transport.type.name, transport.type) }
        }
    }

    private suspend fun heartbeatLoop() {
        while (scope.isActive) {
            delay(MeshConstants.HEARTBEAT_INTERVAL_MS)
            runCatching {
                bluetooth.pingPeers()
                wifi.pingPeers()
            }
        }
    }

    private fun computeMode(
        isRunning: Boolean,
        transports: List<TransportState>,
        peers: List<TransportPeer>
    ): MeshMode = MeshModeRules.compute(isRunning, transports, peers.size)

    private fun backoff(attempts: Int): Long =
        min(5_000L * (attempts + 1), MeshConstants.OUTBOX_MAX_BACKOFF_MS)

    private suspend fun logEvent(
        type: String,
        detail: String,
        transport: TransportType? = null,
        peerId: String? = null
    ) {
        runCatching { eventRepository.log(type, detail, transport, peerId) }
            .onFailure { Log.w(TAG, "Event log failed") }
    }

    private companion object {
        const val TAG = "MeshNetworkManager"
        const val CHAT_LIFETIME_MS = 12 * 60 * 60 * 1000L
        const val SOS_LIFETIME_MS = 24 * 60 * 60 * 1000L
        const val BROADCAST_LIFETIME_MS = 6 * 60 * 60 * 1000L
        const val SAFETY_LIFETIME_MS = 6 * 60 * 60 * 1000L
        const val ACK_LIFETIME_MS = 30 * 60 * 1000L
        const val CANCELLATION_LIFETIME_MS = 24 * 60 * 60 * 1000L
        const val TRANSPORT_RECOVERY_INTERVAL_MS = 60_000L
    }
}

/** One live voice frame, as it arrived on a peer link. */
data class VoiceFrame(
    val peerId: String,
    val transport: TransportType,
    val bytes: ByteArray
) {
    override fun equals(other: Any?): Boolean =
        other is VoiceFrame && other.peerId == peerId && other.transport == transport &&
            other.bytes.contentEquals(bytes)

    override fun hashCode(): Int = 31 * peerId.hashCode() + bytes.contentHashCode()
}

data class MeshDiagnostics(
    val seenEnvelopes: Int,
    val inMemoryDedupe: Int,
    val pendingEnvelopes: Int,
    val pinnedPeers: Int
)
