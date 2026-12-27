package com.resqnet.data.repository

import com.resqnet.data.database.dao.DeviceDao
import com.resqnet.data.database.dao.KnownPeerDao
import com.resqnet.data.database.entity.DeviceEntity
import com.resqnet.data.database.entity.KnownPeerEntity
import com.resqnet.data.model.TransportType
import com.resqnet.data.model.TrustState
import com.resqnet.data.model.UserRole
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Maintains the directory of known RESQNET devices and the pinned long-term signing keys.
 *
 * The pin cache is an in-memory mirror so that the transport threads can verify a handshake
 * without database access. The authoritative copy is the `known_peers` table.
 */
@Singleton
class PeerRepository @Inject constructor(
    private val deviceDao: DeviceDao,
    private val knownPeerDao: KnownPeerDao
) {
    private val pinnedKeys = ConcurrentHashMap<String, String>()

    fun observeDevices(): Flow<List<DeviceEntity>> = deviceDao.observeAll()

    /** One-time read of the historical device directory (no live updates). */
    suspend fun devicesOnce(): List<DeviceEntity> = deviceDao.getAll()

    fun observePinnedPeers(): Flow<List<KnownPeerEntity>> = knownPeerDao.observeAll()

    suspend fun loadPinnedKeys() {
        knownPeerDao.getAll().forEach { pinnedKeys[it.deviceId] = it.publicKey }
    }

    /** First use pins the key; later a different key means the handshake must be rejected. */
    fun isPinnedKeyValid(deviceId: String, publicKey: String): Boolean {
        val pinned = pinnedKeys[deviceId] ?: return true
        return pinned == publicKey
    }

    suspend fun recordConnection(
        deviceId: String,
        displayName: String,
        role: UserRole,
        publicKey: String,
        transport: TransportType,
        address: String?,
        timestamp: Long = System.currentTimeMillis()
    ) {
        val existingDevice = deviceDao.getById(deviceId)
        deviceDao.upsert(
            DeviceEntity(
                deviceId = deviceId,
                displayName = displayName,
                role = role,
                publicKey = publicKey,
                transport = transport.name,
                lastAddress = address,
                firstSeenAt = existingDevice?.firstSeenAt ?: timestamp,
                lastSeenAt = timestamp,
                connectCount = (existingDevice?.connectCount ?: 0) + 1,
                isSelf = false
            )
        )

        val existingPeer = knownPeerDao.getById(deviceId)
        val trust = when {
            existingPeer == null -> TrustState.TOFU_PINNED
            existingPeer.publicKey == publicKey -> TrustState.TOFU_PINNED
            else -> TrustState.KEY_CHANGED
        }
        knownPeerDao.upsert(
            KnownPeerEntity(
                deviceId = deviceId,
                displayName = displayName,
                role = role,
                publicKey = publicKey,
                firstSeenAt = existingPeer?.firstSeenAt ?: timestamp,
                lastSeenAt = timestamp,
                trustState = trust,
                handshakeCount = (existingPeer?.handshakeCount ?: 0) + 1
            )
        )
        if (trust == TrustState.TOFU_PINNED) {
            pinnedKeys[deviceId] = publicKey
        }
    }

    suspend fun displayNameFor(deviceId: String): String? = deviceDao.getById(deviceId)?.displayName

    suspend fun touchPeer(deviceId: String, transport: TransportType, address: String?) {
        val device = deviceDao.getById(deviceId) ?: return
        deviceDao.upsert(device.copy(lastSeenAt = System.currentTimeMillis(), transport = transport.name, lastAddress = address))
    }

    suspend fun pruneStale(before: Long, keepDeviceId: String) = deviceDao.deleteStale(before, keepDeviceId)

    suspend fun clearPins() {
        pinnedKeys.clear()
        knownPeerDao.clear()
    }

    fun pinnedCount(): Int = pinnedKeys.size
}
