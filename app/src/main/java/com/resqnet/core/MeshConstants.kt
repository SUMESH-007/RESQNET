package com.resqnet.core

import java.util.UUID

/**
 * Protocol and mesh-wide constants. These values are part of the on-wire contract between
 * RESQNET devices, so changing them breaks interoperability with devices running older builds.
 */
object MeshConstants {
    const val PROTOCOL_VERSION = 1

    const val SERVICE_NAME = "RESQNET"

    /** Fixed RFCOMM service UUID; both peers must use the same one. */
    val RFCOMM_UUID: UUID = UUID.fromString("a4f1c9d2-7b3e-4c58-9a10-2f6d8b4e7c31")

    /** TCP port used inside a Wi-Fi Direct group (the group owner listens). */
    const val WIFI_DIRECT_PORT = 8988

    const val DEFAULT_TTL = 6
    const val MAX_TTL = 12

    const val MAX_FRAME_BYTES = 64 * 1024
    const val MAX_ENVELOPE_BYTES = 16 * 1024
    const val MAX_CHAT_CHARS = 2_000
    const val MAX_DESCRIPTION_CHARS = 600
    const val MAX_BROADCAST_CHARS = 800

    /** Bound on the persistent duplicate-detection cache. */
    const val SEEN_CACHE_LIMIT = 2_000

    const val OUTBOX_RETRY_INTERVAL_MS = 15_000L
    const val OUTBOX_MAX_BACKOFF_MS = 120_000L
    const val OUTBOX_MAX_ATTEMPTS = 24

    const val HANDSHAKE_TIMEOUT_MS = 15_000L
    const val SOCKET_CONNECT_TIMEOUT_MS = 12_000
    const val SOCKET_WRITE_TIMEOUT_MS = 5_000L
    const val READ_TIMEOUT_MS = 0

    const val HEARTBEAT_INTERVAL_MS = 20_000L
    const val PEER_STALE_AFTER_MS = 90_000L

    /** Envelope destination meaning "every participating device". */
    const val BROADCAST_DESTINATION = "*"

    /**
     * Default pre-shared network passphrase used to derive the mesh content key.
     * It is intentionally a public demo default; users can change it in Settings so that a
     * group of devices forms a closed network. See SECURITY.md for the threat model.
     */
    const val DEFAULT_NETWORK_PASSPHRASE = "RESQNET-MESH-DEMO-2026"

    const val MAX_IMAGE_DIMENSION = 512
}
