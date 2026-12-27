# RESQNET architecture

## Layers

```
┌──────────────────────────────────────────────────────────────────────┐
│ UI (Jetpack Compose, MVVM)                                           │
│  23 screens · ResqRoot gate · MainShell bottom tabs · ResqNavHost     │
└───────────────▲──────────────────────────────────────────────────────┘
                │ StateFlow<UiState>            ▼ user intents
┌───────────────┴──────────────────────────────────────────────────────┐
│ ViewModels (Hilt)                                                    │
│  Home · SOS · SosHistory · Chat · Network · Rescue · Safety ·        │
│  Broadcast · Map · Settings · Profile · Notifications                │
└───────────────▲──────────────────────────────────────────────────────┘
                │ flows
┌───────────────┴──────────────────────────────────────────────────────┐
│ Repositories (local-first)                                           │
│  User · Peer · Message · Sos · SosCancellation · Broadcast ·         │
│  Safety · Rescue · RescueTrust · Retention · Maintenance ·           │
│  NetworkEvent · Outbox                                              │
└───────────────▲──────────────────────────────────────────────────────┘
                │ suspend calls / Flow
┌───────────────┴───────────────┐   ┌──────────────────────────────────┐
│ Room database (v2, 14 tables) │   │ DataStore preferences            │
│ ContentProtection on free text│   │ (TTL, retention, passphrase…)    │
└───────────────▲───────────────┘   └──────────────────────────────────┘
                │
┌───────────────┴──────────────────────────────────────────────────────┐
│ MeshNetworkManager (singleton, hosted by MeshService)                │
│  envelope factory · router · deduplicator · outbox scheduler ·       │
│  acknowledgement handling · cancellation · retry · trust gate        │
└───────▲───────────────────────────────────────▲──────────────────────┘
        │ TransportEvent / frames               │
┌───────┴───────────────┐            ┌──────────┴──────────────────────┐
│ BluetoothTransport    │            │ WifiDirectTransport             │
│ RFCOMM server+client  │            │ WifiP2pManager + TCP :8988      │
│ SecureSession per link│            │ SecureSession per link          │
└───────────────────────┘            └─────────────────────────────────┘
```

`MeshTransport` is the interface both transports implement, so the routing engine never depends on a
particular radio. Each transport owns its sockets, discovery and handshakes on IO dispatchers and
publishes `TransportState`, `peers`, `discovered` and a `SharedFlow<TransportEvent>`.

At service start `MeshService` runs two maintenance steps before `start()`: `LocalDataMaintenance
.ensureEncryptedContent()` (one-time plaintext → ciphertext sweep) and `RetentionRepository.apply()`
(the user's retention period, no-op while it is *Keep*).

## Sending a message

```mermaid
sequenceDiagram
    participant UI
    participant VM as ViewModel
    participant M as MeshNetworkManager
    participant DB as Room (outbox + domain)
    participant T as Bluetooth / Wi-Fi Direct
    participant Peer as Peer device
    UI->>VM: tap send
    VM->>M: sendChat(peerId, text, location)
    M->>M: MessageEnvelopeFactory.create(...)
    Note over M: encrypt payload with mesh content key,<br/>sign immutable metadata with device key
    M->>DB: insert message (QUEUED) + outbox row
    M->>T: dispatch if a peer link exists
    T-->>Peer: framed DATA (AES-GCM, counter AAD)
    Peer-->>M: signed ACK envelope
    M->>DB: status DELIVERED + acknowledgedAt
    DB-->>VM: Flow emits new state
```

If no peer is connected the envelope stays in `outbox` and is retried by the scheduler loop (and by
`retryPending()`), so an SOS survives process death and is sent when a device appears.

## Relaying

1. Frame arrives on a link; `SecureSession.open` verifies counter and GCM tag.
2. `MessageRouter.isValid` checks protocol version, id lengths, TTL, timestamps, path and size.
3. `EnvelopeDeduplicator.isDuplicate` checks memory then the persistent `seen_envelopes` table.
4. Envelope is stored in its domain table (chat / SOS / broadcast / safety / cancellation) if addressed
   to us.
5. `nextHop` decrements TTL, increments hop count and appends our device id to `path`.
6. `forwardTargets` sends to every linked peer except the sender, the origin, ourselves and anything
   already in `path`.
7. The receiver of a *directly addressed* envelope returns a signed ACK, which is what flips the
   sender's copy to `DELIVERED`.

Loop prevention uses the recorded path rather than sequence numbers, so two devices that already saw
an envelope will not bounce it back.

## Distributed SOS cancellation

Cancellation is a wire-level event, not a local flag:

| Step | Behaviour |
| --- | --- |
| Authorisation | `cancelSos` requires `alert.isMine && alert.senderId == identity.deviceId`; a closed alert is a no-op. |
| Local record | The alert row keeps its history and moves to `CANCELLED`; a `sos_cancellations` row is written with the same id as the envelope. |
| Envelope | `MessageType.SOS_CANCELLATION`, priority HIGH, broadcast destination, TTL from preferences, `SosCancellationPayload{sosId, cancelledBy, cancelledByName, reason, cancelledAt}`. |
| Transport | Signed and group-encrypted like every other envelope, persisted in `outbox` before dispatch, so it is retried until a peer appears. |
| Receive | `storeIncomingCancellation` verifies `SosCancellationRules.isAuthenticReporter` (alert sender == envelope origin == payload sender) before updating the alert and inserting the audit row. Duplicates are suppressed by envelope id. |
| Evidence | The cancellation's own `deliveryStatus`/`acknowledgedAt`/`acknowledgedByName` are updated by the signed ACK, independently of the alert. |

A peer that does not implement `SOS_CANCELLATION` cannot apply it, so both devices must run this build
for the cancellation to close an alert that has already propagated.

## Location inside a chat

`ChatPayload` carries optional `latitude`/`longitude`/`accuracyMeters`/`locationTimestamp`/
`locationIsStale`, and `messages` stores the same five fields. The chat composer attaches a fix only
when the user taps the location action and the permission is granted; a missing fix is not invented,
and a stale fix is flagged (`locationIsStale`) both in the payload and in the stored row. The chat
location card renders accuracy and age, and the message can be re-sent with its coordinates intact.

## Retry semantics (`refId`)

`resendChat`, `resendSos` and `resendBroadcast` rebuild the payload from the stored domain row and
create a **fresh envelope id** with `refId` pointing at the domain id. The fresh id is deliberate:
every device remembers envelope ids, so replaying the old one would be suppressed as a duplicate and
never acknowledged. The outbox row and the acknowledgement lookup are keyed by the domain id
(`refId`), so retries cannot create a second chat, alert or broadcast. SOS retries require the alert to
be open and unexpired; broadcast retries require it to be still valid.

## Retention and maintenance

- `RetentionPolicy` is pure arithmetic (unit-tested): `0` = keep everything, otherwise
  `cutoff = now - days × 24h`; `isProtectedPending` lists the states that are never eligible.
- `RetentionRepository.plan()` counts eligible settled records; `apply()` deletes messages, SOS alerts
  and cancellations whose status is in `DELIVERED / RECEIVED / FAILED`, always excluding archived rows
  and pending ones through the DAO queries. Broadcasts are pruned only after they have expired.
- The Settings screen offers Keep / 7 / 30 / 90 days, shows the eligible count and requires a
  confirmation dialog that states local-only, irreversible deletion.
- `LocalDataMaintenance.ensureEncryptedContent()` runs once (DataStore `content_encryption_version`)
  and re-encrypts plaintext `body`, SOS `description`/`notes` and cancellation `reason` in place.

## Encryption at rest

`ContentProtection` wraps the Keystore-backed `SecretBox`:

| Layer | Detail |
| --- | --- |
| Scope | `messages.body`, `sos_alerts.description`/`notes`, `emergency_broadcasts.content`, `safety_statuses.note`, `sos_cancellations.reason`, emergency contact fields |
| Format | `enc1:` + Base64 AES-256-GCM ciphertext, key in the Android Keystore |
| Reads | A value without the prefix is treated as legacy plaintext and returned as-is; an undecryptable value renders as `[encrypted … unavailable on this device]` |
| Writes | Every repository protects before insert/upsert and reveals on the way out, so no screen sees ciphertext |
| Migration | No column changes; the sweep is data-only and idempotent |

Coordinates, timestamps, names, delivery state and the passphrase are **not** covered — this is
field-level encryption, not SQLCipher. See `SECURITY.md` limitation 9.

## Rescue trust gate

`applyRescueControl` runs only after the normal inbound path has verified the signature and the TOFU
pin. It then requires:

1. the claimed role `canCoordinateRescue` (volunteer or coordinator),
2. a `rescue_trust` record on this device for `envelope.originId`,
3. `revokedAt == null`,
4. `record.publicKey == envelope.originPublicKey`.

Any failure logs `RESCUE_UNTRUSTED`, returns `false` and leaves the update as a plain chat line. The
record itself is created in Rescue → trusted coordinators, where the device shows
`TrustFingerprint.of(publicKey)` (SHA-256, 16 hex digits in four groups) for an out-of-band comparison.
There is no authority infrastructure; the UI says so, and trust must be enrolled on each device
separately.

## Rescue coordination channel

Rescue state changes reuse the chat envelope instead of adding a new wire type. `ChatPayload` carries
an optional `control: RescueControlPayload` block next to the human readable `text`:

| Field | Meaning |
| --- | --- |
| `sosId` | The alert being coordinated |
| `action` | `ACKNOWLEDGED`, `ASSIGNED`, `STATUS` or `NOTE` |
| `actorName`, `actorRole` | Who sent it; the role must be volunteer or coordinator |
| `status` | Target `SosStatus` for a status change or assignment |
| `targetId`, `targetName` | Volunteer being assigned, when the action is `ASSIGNED` |
| `note` | Rescue note text |

On receipt, `MeshNetworkManager.applyRescueControl` acts only when the device raised the alert or is
the named assignee **and** the trust gate above passes. The reporter's `sos_alerts` row is updated, a
`rescue_assignments` row is recorded on both sides, and a targeted notification is posted. Every other
device keeps just the chat line.

## Package map

| Package | Contents |
| --- | --- |
| `core` | constants, id factory, byte codec, time formatting, Base64 |
| `security` | `CryptoEngine`, `SessionIdentity`/`DeviceIdentity`, `KeystoreSigner`/`SoftwareSigner`, `FrameCodec`, `SecureSession`, `SecretBox`, `RescueTrust`/`SosCancellationRules` |
| `data.database` | entities, DAOs, `ResqNetDatabase` (v2), `ResqNetMigrations` |
| `data.repository` | user, peer, message, SOS, cancellation, broadcast, safety, rescue, trust, event, outbox, retention, content protection, local maintenance |
| `data.preferences` | DataStore flags (location sharing, TTL, passphrase, service, retention, encryption version) |
| `mesh` | envelope model + codec, factory, router, dedupe, links, `MeshNetworkManager` |
| `bluetooth`, `wifi` | transport implementations |
| `location` | `LocationProvider` (LocationManager, no Play Services, no synthetic fixes) |
| `service` | foreground `MeshService`, `BootReceiver` |
| `notifications` | channels (mesh, SOS, messages), SOS/broadcast/message/assignment/link notifications, gated by the in-app switch and `POST_NOTIFICATIONS` |
| `ui` | theme, icons, components, screens, `ResqRoot`/`ResqNavHost` |

## Threading

- Transports: `Dispatchers.IO` for sockets and discovery; handshake watchdog on a scheduled executor.
- Mesh manager: application-wide `CoroutineScope` (`SupervisorJob + Dispatchers.Default`).
- Room/DataStore: suspend calls from repositories; encryption sweep and retention run on
  `Dispatchers.Default` at service start.
- UI: single activity, Compose; no blocking work on the main thread.

## Navigation

`ResqRoot` gates splash → onboarding → registration → login → `MainShell`. `MainShell` hosts the
`NavHost` plus a five-tab bottom bar (Home, Chats, Devices, Rescue, Settings); every other screen is
pushed on top with a back arrow. All routes live in `ui/navigation/Routes.kt`.
