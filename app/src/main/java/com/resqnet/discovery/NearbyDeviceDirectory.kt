package com.resqnet.discovery

import com.resqnet.data.model.TransportType
import com.resqnet.mesh.DiscoveredDevice
import java.util.Locale

/**
 * What a radio record means right now. A record never becomes "nearby" just because it exists in
 * the database: only a result of the current discovery session counts as discovered, and only a
 * completed authenticated handshake counts as a verified RESQNET peer.
 */
enum class NearbyState {
    /** An authenticated, encrypted link is open at this moment. */
    CONNECTED,

    /** Handshake succeeded earlier; the device is not linked now. */
    VERIFIED,

    /** Reported by a radio during the current discovery session, not verified yet. */
    DISCOVERED,

    /** Was discovered in this session, but the scan result has expired and it no longer answers. */
    UNAVAILABLE,

    /** Only a historical record (database directory); not seen in this session. */
    KNOWN
}

/** One physical device, merged from every transport that reported it. */
data class NearbyDevice(
    val key: String,
    val displayName: String,
    val state: NearbyState,
    val transports: Set<TransportType>,
    val addresses: Set<String>,
    /** Set only after a successful handshake; this is the cryptographic identity. */
    val deviceId: String?,
    val firstSeenAt: Long,
    /** Last time a radio reported it, or the link ended, or the last handshake. */
    val lastSeenAt: Long,
    val discoveredAt: Long?,
    val verifiedAt: Long?,
    val connectedAt: Long?,
    val connectable: Boolean,
    val detail: String?
) {
    /** Transport to dial first for a Connect action. */
    val preferredTransport: TransportType? get() = transports.firstOrNull()

    /** Builds the transport-level target used by [com.resqnet.mesh.MeshTransport.connect]. */
    fun connectTarget(): DiscoveredDevice? {
        if (!connectable || state == NearbyState.CONNECTED) return null
        val address = addresses.firstOrNull { it.isNotBlank() && it != "unknown" } ?: return null
        val transport = preferredTransport ?: return null
        return DiscoveredDevice(
            id = key,
            name = displayName,
            address = address,
            transport = transport,
            isConnected = false,
            connectable = true,
            detail = detail
        )
    }
}

/** Pure rules, so the decision can be unit-tested without Android. */
object NearbyRules {
    /** How long a scan result stays "discovered nearby". */
    const val DISCOVERY_TTL_MS = 90_000L

    /** Unverified records are dropped after this long, so the list never grows without bound. */
    const val UNVERIFIED_RETENTION_MS = 10 * 60 * 1000L

    private val PLACEHOLDER_NAMES = setOf(
        "bluetooth device",
        "wi-fi direct device",
        "wi-fi direct peer",
        "unknown device",
        "unknown"
    )

    fun normalize(name: String): String = name.trim().lowercase(Locale.ROOT)

    /** A generic label must never be used to decide that two records are the same device. */
    fun isPlaceholder(name: String): Boolean = normalize(name) in PLACEHOLDER_NAMES
}

/**
 * Merge rules for radio records.
 *
 * - A device id from a verified handshake is authoritative: it is one device, whatever transport
 *   reported it and whatever it is called now.
 * - Before a handshake, an equal transport address means the same device (a renamed phone keeps its
 *   address, so the new name replaces the old one).
 * - The same non-generic name seen on Bluetooth and on Wi-Fi Direct is one phone, not two.
 *
 * Limitation: two different, unverified phones with exactly the same name can be merged before they
 * are verified. After verification the device id separates them again, and identity is never mixed:
 * [onVerified] always keys by the id from the handshake.
 */
class NearbyDeviceDirectory(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = NearbyRules.DISCOVERY_TTL_MS,
    private val unverifiedRetentionMs: Long = NearbyRules.UNVERIFIED_RETENTION_MS
) {
    private class Entry(
        val key: String,
        var displayName: String,
        var firstSeenAt: Long,
        var lastSeenAt: Long,
        val transports: MutableSet<TransportType> = linkedSetOf(),
        val addresses: MutableSet<String> = linkedSetOf(),
        var deviceId: String? = null,
        var discoveredAt: Long? = null,
        var verifiedAt: Long? = null,
        var connectedAt: Long? = null,
        var connectable: Boolean = true,
        var detail: String? = null
    )

    private val entries = LinkedHashMap<String, Entry>()
    private var sessionStartedAt: Long? = null
    private var sessionNumber = 0

    val sessionActive: Boolean get() = sessionStartedAt != null
    val currentSession: Int get() = sessionNumber

    /**
     * Start a new discovery session. Earlier scan results are dropped: a result from an old scan is
     * never shown as "nearby" again. Verified devices stay in the directory as known devices.
     */
    fun beginSession(now: Long = clock()): Int {
        sessionStartedAt = now
        sessionNumber += 1
        var dropped = 0
        val iterator = entries.values.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.discoveredAt = null
            if (entry.verifiedAt == null && entry.connectedAt == null) {
                iterator.remove()
                dropped += 1
            }
        }
        return dropped
    }

    /** Ends the session without touching the directory; results stay as history. */
    fun endSession() {
        sessionStartedAt = null
    }

    /** Records one transport discovery result. */
    fun onDiscovered(device: DiscoveredDevice, now: Long = clock()) {
        val name = device.name.trim().ifEmpty { "Unknown device" }
        val entry = findForDiscovery(device, name) ?: createEntry(device, name, now)
        if (!NearbyRules.isPlaceholder(name)) entry.displayName = name
        device.address?.takeIf { it.isNotBlank() }?.let { entry.addresses += it }
        entry.transports += device.transport
        entry.discoveredAt = now
        entry.lastSeenAt = now
        // Once a radio says the device can never run RESQNET (headset, iPhone, …), it stays
        // unsupported for this record: no Connect action is ever offered for it.
        if (!device.connectable) entry.connectable = false
        device.detail?.let { entry.detail = it }
    }

    /** Records a batch of scan results from one transport. */
    fun onDiscovered(devices: List<DiscoveredDevice>, now: Long = clock()) {
        devices.forEach { onDiscovered(it, now) }
    }

    /**
     * Records the authenticated peers that are linked right now. A peer counts as verified only
     * because the handshake produced its device id; an open socket alone never reaches this call.
     */
    fun onVerifiedPeer(
        deviceId: String,
        displayName: String,
        transport: TransportType,
        address: String?,
        connectedAt: Long,
        now: Long = clock()
    ) {
        val entry = entries.values.firstOrNull { it.deviceId == deviceId }
            ?: address?.let { addr -> entries.values.firstOrNull { it.addresses.contains(addr) } }
            ?: createVerifiedEntry(deviceId, displayName, now)
        entry.deviceId = deviceId
        entry.displayName = displayName
        entry.verifiedAt = now
        entry.connectedAt = connectedAt
        entry.discoveredAt = now
        entry.lastSeenAt = now
        entry.connectable = true
        entry.transports += transport
        address?.takeIf { it.isNotBlank() }?.let { entry.addresses += it }
        mergeUnverifiedByAddress(entry, address)
    }

    /**
     * A scan may have created a candidate record for the address the handshake just confirmed.
     * That candidate is the same phone, so it is folded into the verified record instead of leaving
     * a duplicate "discovered" row behind.
     */
    private fun mergeUnverifiedByAddress(target: Entry, address: String?) {
        if (address.isNullOrBlank()) return
        val duplicates = entries.values.filter { other ->
            other !== target &&
                other.verifiedAt == null &&
                other.connectedAt == null &&
                other.addresses.contains(address)
        }
        duplicates.forEach { other ->
            target.addresses += other.addresses
            target.transports += other.transports
            other.discoveredAt?.let { at ->
                val current = target.discoveredAt
                if (current == null || at > current) target.discoveredAt = at
            }
            entries.remove(other.key)
        }
    }

    /** Records that a verified peer is no longer linked. The record becomes history, not "nearby". */
    fun onPeerDisconnected(deviceId: String, now: Long = clock()) {
        val entry = entries.values.firstOrNull { it.deviceId == deviceId } ?: return
        entry.connectedAt = null
        entry.discoveredAt = null
        entry.lastSeenAt = now
    }

    /** Adds a device from the local database directory (a device this phone met on an earlier run). */
    fun seedKnown(
        deviceId: String,
        displayName: String,
        transport: TransportType?,
        address: String?,
        lastSeenAt: Long
    ) {
        val existing = entries.values.firstOrNull { it.deviceId == deviceId } ?: return
        if (existing.verifiedAt != null) return
        existing.displayName = displayName
        transport?.let { existing.transports += it }
        address?.takeIf { it.isNotBlank() }?.let { existing.addresses += it }
        if (lastSeenAt > existing.lastSeenAt) existing.lastSeenAt = lastSeenAt
    }

    /** Adds a historical record that was never seen in this process. */
    fun addKnown(
        deviceId: String,
        displayName: String,
        transport: TransportType?,
        address: String?,
        lastSeenAt: Long
    ) {
        if (entries.values.any { it.deviceId == deviceId }) {
            seedKnown(deviceId, displayName, transport, address, lastSeenAt)
            return
        }
        val entry = Entry(
            key = "id:$deviceId",
            displayName = displayName,
            firstSeenAt = lastSeenAt,
            lastSeenAt = lastSeenAt,
            deviceId = deviceId
        )
        transport?.let { entry.transports += it }
        address?.takeIf { it.isNotBlank() }?.let { entry.addresses += it }
        entries[entry.key] = entry
    }

    /** Drops expired records. Returns how many records were removed. */
    fun prune(now: Long = clock()): Int {
        var removed = 0
        val iterator = entries.values.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.connectedAt != null || entry.verifiedAt != null) continue
            val lastEvidence = entry.discoveredAt ?: entry.lastSeenAt
            if (now - lastEvidence > unverifiedRetentionMs) {
                iterator.remove()
                removed += 1
            }
        }
        return removed
    }

    fun snapshot(now: Long = clock()): List<NearbyDevice> =
        entries.values
            .map { entry ->
                NearbyDevice(
                    key = entry.key,
                    displayName = entry.displayName,
                    state = stateOf(entry, now),
                    transports = entry.transports.toSet(),
                    addresses = entry.addresses.toSet(),
                    deviceId = entry.deviceId,
                    firstSeenAt = entry.firstSeenAt,
                    lastSeenAt = entry.lastSeenAt,
                    discoveredAt = entry.discoveredAt,
                    verifiedAt = entry.verifiedAt,
                    connectedAt = entry.connectedAt,
                    connectable = entry.connectable,
                    detail = entry.detail
                )
            }
            .sortedWith(compareBy({ it.state.ordinal }, { it.displayName.lowercase(Locale.ROOT) }))

    fun count(): Int = entries.size

    fun clear() {
        entries.clear()
        sessionStartedAt = null
    }

    // ------------------------------------------------------------------ internals

    private fun stateOf(entry: Entry, now: Long): NearbyState = when {
        entry.connectedAt != null -> NearbyState.CONNECTED
        entry.verifiedAt != null -> NearbyState.VERIFIED
        entry.discoveredAt != null && now - entry.discoveredAt!! <= ttlMs -> NearbyState.DISCOVERED
        entry.discoveredAt != null -> NearbyState.UNAVAILABLE
        else -> NearbyState.KNOWN
    }

    private fun findForDiscovery(device: DiscoveredDevice, name: String): Entry? {
        val address = device.address?.takeIf { it.isNotBlank() }
        if (address != null) {
            entries.values.firstOrNull { it.addresses.contains(address) }?.let { return it }
        }
        if (NearbyRules.isPlaceholder(name)) return null
        val normalized = NearbyRules.normalize(name)
        // Same non-generic name on the other transport: one phone, two radios.
        return entries.values.firstOrNull { entry ->
            entry.deviceId == null && NearbyRules.normalize(entry.displayName) == normalized
        }
    }

    private fun createEntry(device: DiscoveredDevice, name: String, now: Long): Entry {
        val address = device.address?.takeIf { it.isNotBlank() }
        val key = if (address != null) "addr:${device.transport.name}:$address" else "name:${NearbyRules.normalize(name)}"
        val entry = Entry(
            key = key,
            displayName = name,
            firstSeenAt = now,
            lastSeenAt = now
        )
        entries[key] = entry
        return entry
    }

    private fun createVerifiedEntry(deviceId: String, displayName: String, now: Long): Entry {
        val entry = Entry(
            key = "id:$deviceId",
            displayName = displayName,
            firstSeenAt = now,
            lastSeenAt = now,
            deviceId = deviceId
        )
        entries[entry.key] = entry
        return entry
    }
}
