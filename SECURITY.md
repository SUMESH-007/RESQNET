# Security model

## Goals

- Prove that a frame came from the device that claims to have sent it.
- Keep link traffic confidential from anyone without the pinned device key (and from passive radio
  sniffers).
- Make replay and reordering detectable.
- Store local free text, coordinates, notes and the local PIN safely at rest.
- Keep the whole local database file unreadable without a Keystore-held key.
- Never require an account, server or trust anchor operated by someone else.

## What is protected, and how

| Asset | Protection |
| --- | --- |
| Device identity | ECDSA P-256 key generated in the **Android Keystore** (`KeystoreSigner`), non-exportable. A software key is used only if the Keystore is unavailable, and the app logs that fallback. |
| Device id | Random opaque string, never an IMEI/serial/MAC (so it cannot be correlated with hardware). |
| Envelope authenticity | Immutable metadata + payload are signed with the sender's long-term key; relays verify before forwarding. |
| Envelope content | AES-256-GCM with a group key derived (PBKDF2-SHA256) from the network passphrase, so relays can forward without reading. |
| Per-link transport | Ephemeral ECDH (P-256) → HKDF-SHA256 → AES-256-GCM per frame, counter used as AAD. |
| Replay / reorder | Strictly increasing 64-bit counter per direction; a frame with `counter <= receiveCounter` is dropped. |
| Framing abuse | Length-prefixed frames with a 64 KiB cap checked before allocation. |
| At-rest database file | **SQLCipher** over the whole `resqnet.db` and its `-wal`/`-shm` siblings (AES-256-CBC + HMAC-SHA512, SQLCipher's own KDF). The passphrase is 256 random bits generated per installation, wrapped with a non-exportable Keystore AES-256-GCM key and stored **only as ciphertext** (`DatabaseKeyStore`, `shared_prefs/resqnet_database_key.xml`). |
| At-rest field layer | Chat bodies, SOS descriptions and notes, broadcast text, safety notes, cancellation reasons and emergency contacts are *additionally* AES-256-GCM ciphertext (`enc1:` prefix) under a **second, independent** Keystore key, applied by `ContentProtection` in every repository write and read. Legacy plaintext rows are re-encrypted in place at service start. |
| At-rest PIN | PBKDF2-HMAC-SHA256 (120k iterations, random 16-byte salt). The hash and salt now also live inside the encrypted database. |
| SOS cancellation authority | A cancellation is accepted only when the alert's sender, the signed envelope origin and the payload's `cancelledBy` are the same device id, so a third device cannot cancel somebody else's emergency. |
| Rescue authority | A remote rescue instruction is applied only when the claimed role may coordinate, the sender's pinned public key has an **enrolled, non-revoked trust record on this device**, and the record pins exactly that key. |
| Peer trust | Trust-on-first-use pinning in `known_peers`; a changed key is recorded as `KEY_CHANGED` and the handshake is rejected. |

## Data at rest: what is stored, and how sensitive it is

| Data | Sensitivity | Stored in | Protection now |
| --- | --- | --- | --- |
| Display names | Personal, low | `users`, `devices`, `known_peers`, `safety_statuses`, envelope `originName` | SQLCipher (file) — but visible to relays on the wire by design |
| Device identifiers | Pseudonymous, low | `shared_prefs/resqnet_identity.xml`, every table | **Plain text in shared preferences**; ciphertext in the database |
| GPS coordinates (chat, SOS, safety) | **High** — reveals home/work/shelter | `messages`, `sos_alerts`, `safety_statuses`, envelope payload | SQLCipher |
| SOS records (category, status, times, assignment) | **High** | `sos_alerts`, `rescue_assignments`, `sos_cancellations` | SQLCipher |
| Message contents | **High** | `messages.body`, `outbox.envelopeJson` | SQLCipher **and** the `enc1:` field layer |
| Rescue notes | Medium–high | `sos_alerts.notes`, `sos_cancellations.reason` (`enc1:`); `rescue_assignments.note` (plain column) | SQLCipher; two of the three also field-encrypted |
| Emergency contact name and phone | **High** | `users.emergencyContact*` | SQLCipher **and** `enc1:` field layer |
| Network passphrase (mesh group key) | **High** — decrypts all mesh traffic | DataStore `resqnet_prefs.xml` | **Still plain text** (see limitation 9 and finding R1) |
| Database passphrase | Critical | `shared_prefs/resqnet_database_key.xml` | Wrapped by a non-exportable Keystore key; only ciphertext is stored |
| Long-term signing private key | Critical | Android Keystore | Non-exportable; never leaves the Keystore |
| Public keys and fingerprints | Public | `users`, `devices`, `known_peers`, `rescue_trust` | SQLCipher (public data either way) |
| PIN hash + salt | Medium (offline guessing) | `users` | SQLCipher + PBKDF2-SHA256 120k |
| Profile photo | Medium | app-private file (`ProfilePhotoStore`) | **Still an ordinary file**, outside the database |

Whole-database encryption was judged appropriate and is implemented: field-level encryption alone left the
most operationally sensitive material — a rescue's exact coordinates, its timing, who was assigned and
which devices were in range — readable in a plain SQLite file. Two layers are kept deliberately: SQLCipher
protects the container, and the `enc1:` layer keeps the free text unreadable even if a future bug reopens
the database without its key or the KDF is weakened. Neither layer is claimed to cover items marked
"still plain text" above.

## Handshake

1. Both sides generate an ephemeral P-256 key pair and a 32-byte nonce.
2. Each `HELLO` carries device id, display name, role, long-term public key, ephemeral key, nonce,
   timestamp and a signature over all of it.
3. The receiver verifies the signature, the protocol version, a ±10 minute clock skew and the pinned
   key for that device id.
4. The responder echoes the initiator's nonce in `HELLO_ACK` so a replayed hello cannot complete.
5. Both derive `salt = SHA-256(initiatorNonce || responderNonce)` and
   `key = HKDF(ECDH(ephemeral), salt, "RESQNET-SESSION-v1", 32)`.
6. Data frames: `counter(8) | iv(12) | ciphertext+tag`, AAD = `"RESQNET-DATA-v1" || counter`.

## Known limitations (deliberate, documented)

1. **No certificate authority.** A device seen for the first time is trusted on first use. A
   man-in-the-middle who intercepts the very first handshake between two devices could pin its own
   key. There is no out-of-band verification for peer links; the only out-of-band check in the app is
   the rescue-trust fingerprint described in limitation 10.
2. **Group-key relay confidentiality.** Broadcast/SOS/chat payloads are encrypted with a key derived
   from the network passphrase, which every participating device must know. A relay that knows the
   passphrase can read content it forwards. This is inherent to a passphrase-based mesh without
   per-recipient keys; chat is additionally protected on each link, but not end-to-end against
   relays.
3. **No forward secrecy for the long-term key.** Session keys are ephemeral, but a compromise of a
   device's Keystore key lets an attacker sign new envelopes and impersonate that device.
4. **Metadata is visible to relays.** Origin id, destination, kind, timestamps, hop count and path
   are needed for routing and are not hidden.
5. **Single shared passphrase.** Compromise of one device reveals the group key; rotate the
   passphrase in Settings and treat it as a shared secret. Rotating it does not re-encrypt envelopes
   already in the outbox or in peers' stores, so those stay readable only with the old value.
6. **Clock dependency.** Handshakes reject a skew above 10 minutes; devices with badly wrong clocks
   will refuse to link.
7. **Bluetooth pairing happens at OS level.** RESQNET opens an RFCOMM socket to paired devices; it
   does not weaken or bypass Android's pairing UI.
8. **No secure deletion.** Deleting the profile removes the row and preferences, not forensic traces
   in SQLite/WAL files.
9. **Encryption at rest is whole-file for the database, with named exceptions.** `resqnet.db` and its
   WAL/SHM files are SQLCipher ciphertext, and the free-text columns carry a second independent layer.
   Outside that boundary: the **network passphrase** and the **device id** sit in plain Shared
   Preferences/DataStore, and the optional **profile photo** is an ordinary file in app-private
   storage. App-private storage is protected by the OS sandbox and file-based encryption while the
   device is locked; it is not protected against root or a full filesystem extraction. Two further
   facts matter. First, nothing is backed up (`allowBackup=false`, `fullBackupContent=false`), and the
   database passphrase is wrapped by a Keystore key that cannot be exported, so an encrypted database
   restored onto another device is unreadable — deliberate, but it means there is no backup path that
   preserves access. Second, encryption is a **best-effort** property at open time: if the SQLCipher
   native library cannot load on the device's ABI or the Keystore key is unavailable, a database that
   is not yet encrypted is opened unencrypted rather than discarded, and the app logs `Database file
   is not encrypted` (`ResqNetApp`) together with the reason from `DatabaseProtection` — `SQLCipher
   native library unavailable` or `Keystore key unavailable`. That downgrade is visible in logcat but
   not surfaced in the UI. Once the file *is* encrypted the same two conditions mean it cannot be
   opened at all (R8).
10. **Rescue roles are a prototype trust model, not a credential.** A local trust record is created
    only by an explicit action on this device after two people compare the coordinator's key
    fingerprint out of band; there is no registrar, certificate or offline authority, and nothing
    proves the person is a real rescuer. Two consequences follow: a coordinator must be enrolled
    separately on **every** device that should obey them, and until that happens their instructions
    are rejected (`RESCUE_UNTRUSTED` in the mesh log) and remain only a readable chat line. Revoking a
    record keeps the row for audit. Local rescue actions are still authorised by the local profile
    role alone.

## Security review — 23 November 2026

Scope: key handling, device identity, message signatures, replay protection, trusted rescue
coordinators and passphrase rotation. Findings that are not exploitable without code execution on the
device are marked *residual*; the rest are recorded with the mitigation applied.

### Key handling

- Long-term identity is a non-exportable ECDSA P-256 Keystore key (`resqnet_device_identity_v1`);
  private keys never enter app memory. `SoftwareSigner` is used only when the Keystore is unusable and
  the fallback is logged. Its public key would then be generated afresh per process, which is detectable
  as a key change by peers.
- Two independent AES-256-GCM Keystore keys now exist: `resqnet_secretbox_v1` for the `enc1:` field
  layer and `resqnet_database_key_v1` for wrapping the SQLCipher passphrase. Compromise of one does not
  expose the other, and neither ciphertext can be opened without its Keystore key.
- No key is derived from the PIN, so changing the PIN does not re-encrypt anything and a forgotten PIN
  does not destroy data.
- *Residual (R4):* Keystore keys are not created with `setIsStrongBoxBacked`/attestation, so a
  hardware-backed guarantee is not asserted; some devices use a software-backed Keystore.

### Device identity

- `deviceId` is a random opaque value, never a hardware serial, IMEI, MAC or advertising id, so it
  cannot be correlated with hardware outside RESQNET.
- *Residual (R5):* the id is stored in plain shared preferences. It is pseudonymous rather than secret,
  but it is a stable correlation handle for anyone who can read app storage.

### Message signatures and replay

- Every inbound envelope is structurally validated (protocol version, id and path length, TTL bounds,
  timestamps, payload cap, non-empty signature), then its signature is verified over a canonical string
  that includes the id, origin, destination, kind, `refId`, both timestamps, priority and the
  **ciphertext** payload. Routing fields (`ttl`, `hopCount`, `path`) are deliberately outside the
  signature so relays can forward without holding a key.
- Replay is bounded three ways: the per-link frame counter must strictly increase; an envelope whose
  `expiresAt` has passed is dropped; and a persisted duplicate cache suppresses a repeated envelope id.
- *Residual (R6):* the duplicate cache is bounded (`SEEN_CACHE_LIMIT`) and pruned by count, so an
  envelope evicted from it could be re-injected — but only while still inside its own expiry window,
  which the TTL bounds. The cache is a bandwidth control, not an anti-replay guarantee.
- The envelope signature binds `originPublicKey` to the message, but that key is tied to a device id
  only by the TOFU pin in `known_peers`; a first-contact man-in-the-middle remains possible
  (limitation 1).

### Trusted rescue coordinators

- A remote rescue instruction needs a coordinating role, a valid signature, and a local `rescue_trust`
  record whose pinned key equals the signing key and which is not revoked. Failure is logged as
  `RESCUE_UNTRUSTED` and the message remains a readable chat line only.
- Decisions are re-checked on every message, so revoking a coordinator takes effect immediately.
- *Residual (R7):* enrolment relies on a human comparing a 16-hex-character fingerprint out of band;
  someone who talks a user into enrolling an attacker's fingerprint defeats the model, and there is no
  external authority to appeal to (limitation 10).

### Database file encryption

- The whole database file is SQLCipher-encrypted. The passphrase is 32 random bytes generated once per
  installation and wrapped with the non-exportable Keystore key `resqnet_database_key_v1`; only the
  wrapped ciphertext is stored, in `resqnet_database_key` preferences. Copying app storage does not
  yield the database key, and the key never leaves the Keystore.
- An existing plaintext database is encrypted once, in place, with a checkpoint, an export to a
  temporary file, an integrity check, and a swap that keeps the plaintext until the encrypted file is
  verified. A failed or interrupted run leaves the plaintext database usable.
- The field-level `enc1:` layer is kept as a second, independent layer. It is not redundant enough to
  remove: it protects the same text if the file-level key is ever weakened, and it matches the
  envelope format the outbox and wire protocol already use.
- *Residual (R8):* losing the database key — a Keystore reset, a corrupted preferences file, a restore
  to another device — makes an encrypted database unopenable. The degraded-mode fallback (open without
  a factory) is correct for a new or still-plaintext file, but applied to a file that is already
  encrypted it simply fails to open. Nothing is deleted, yet with `allowBackup=false` the rows are
  unrecoverable and the app cannot start until app data is cleared. Left unfixed on purpose: a
  recovery path that does not need the Keystore would defeat the encryption, and a dedicated
  "database cannot be opened" screen is a UI change outside this review.

### Passphrase rotation

- Changing the passphrase re-derives the content key (the cache is keyed by the passphrase value), so
  new traffic immediately uses the new key.
- *Residual (R2):* envelopes already queued in `outbox` were encrypted with the old key and will fail to
  decrypt for peers on the new passphrase; they are not re-encrypted or purged on rotation, and the
  settings text does not say so. Rotate when the outbox is empty.
- *Residual (R3):* the content key is PBKDF2-SHA256 with **60,000** iterations and a **fixed** salt
  (`RESQNET-CONTENT-SALT-v1`), which is low by current guidance for a human-chosen passphrase. Anyone
  holding a captured envelope can mount an offline guessing attack at that cost. Raising the iteration
  count or moving to a memory-hard KDF would break wire compatibility with deployed peers, so it is
  recorded here rather than changed unilaterally.
- *Residual (R1):* the passphrase itself is stored in plain DataStore. It was deliberately not moved
  into the Keystore in this pass: a Keystore outage would then silently fall back to the default
  passphrase and the device would stop decrypting mesh traffic, which is a worse failure for an
  emergency tool than the exposure it removes. It should move once there is a fallback that fails
  loudly instead of quietly changing the group key.

## What RESQNET does not do

- It does not contact emergency services.
- It does not use a backend, analytics, crash reporting or advertising SDK.
- It does not request location unless the user asked for it, and it never fabricates a fix: when the
  provider returns nothing, the alert is sent without coordinates and the UI says so.
- It does not claim delivery without a signed acknowledgement from the receiving device.
- It does not delete history unless the user picks a retention period (default: keep everything).

## Reporting a weakness

This is a self-contained project with no vendor relationship. If you find a flaw, document it in the
issue tracker of your fork and avoid deploying the app for real emergencies until it is fixed.

## Security review — 7 December 2026 (connection audit)

The connection audit changed the *authorisation surface*, not the cryptography:

- Peer classification (`BluetoothPeerFilter`) decides which Bluetooth devices are worth a connection
  attempt. It is a usability and honesty filter, **not** a trust decision. A device that passes it is
  only a *candidate*: it is still authenticated by the `PeerLink`/`SecureSession` handshake with
  Keystore-backed key exchange and per-frame AES-256-GCM, and its public key still has to match the
  fingerprint pinned on first use (`PeerRepository.isPinnedKeyValid`).
- No key, passphrase, database setting, signature check, TTL/hop rule or delivery rule was changed.
  The wire format, the protocol version and the RFCOMM service UUID are unchanged.
- iOS devices are now labelled unsupported and are offered no Connect action. That removes a class of
  connection attempts that could never succeed; it weakens no check.
- The new connect deadline (socket closed by a watchdog after 12 s) and the duplicate-link guards
  reduce resource exposure from hung sockets; they do not bypass any authentication step.

Residual risks R1–R8 above are unchanged.
