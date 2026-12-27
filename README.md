# RESQNET

**Communication Without Boundaries** — an offline-first emergency communication app for Android.

RESQNET links nearby phones directly over **Bluetooth RFCOMM** and **Wi-Fi Direct**, forms a
store-and-forward **mesh**, and moves SOS alerts, safety statuses, emergency broadcasts and chat
messages **without internet, mobile data, servers or accounts**. Everything is stored on the device,
every link is authenticated with Android Keystore keys and encrypted with AES-256-GCM, and the whole
database is encrypted at rest with SQLCipher under a Keystore-wrapped key.

> **Android only.** RESQNET has no iOS app and no iOS transport: iPhones and iPads cannot join a
> mesh. The Bluetooth screen lists them as unsupported rather than offering a connection that can
> only fail. See `KNOWN_LIMITATIONS.md`.

> **Safety notice.** RESQNET is not an emergency service and cannot call for help. If any network is
> available, call your local emergency number first. Never rely on this app as the only way to raise
> an alarm: delivery requires other devices to be powered, in range and running RESQNET.

---

## What is implemented

| Area | Status |
| --- | --- |
| Bluetooth RFCOMM transport (server + client, discovery, connect deadline and watchdog) | Working implementation — not yet run between two phones |
| Wi-Fi Direct transport (group owner / client, TCP on port 8988) | Working implementation |
| Mesh routing (controlled flooding, TTL, path loop prevention, dedupe) | Working implementation |
| Store-and-forward outbox persisted in Room | Working implementation |
| SOS with real GPS fix, accuracy, stale-fix warning | Working implementation |
| **Distributed SOS cancellation** (signed event, relayed, retried, acknowledged) | Working implementation |
| Chat with per-message delivery state (queued / handed to peer / delivered) | Working implementation |
| **Location sharing inside a chat message** (coordinates, accuracy, stale flag) | Working implementation |
| **Queue a message for a known device that is not connected** | Working implementation |
| **Retry for failed chats, SOS alerts and broadcasts** | Working implementation |
| **Configurable retention with per-record archive** | Working implementation |
| **Whole-database encryption at rest** (SQLCipher + Keystore-wrapped key), with field-level AES-GCM on top | Working implementation, verified on an emulator |
| **Rescue trust enrolment by key fingerprint** | Working implementation — prototype trust model |
| Rescue coordination (acknowledge, assign, status, notes) | Working implementation |
| Safety status sharing | Working implementation |
| Emergency broadcasts with expiry | Working implementation |
| Situation map: osm tiles plus a coordinates-only view that always works offline | Working implementation |
| Rescue updates applied on the reporter's device (ack, assignment, status, note) | Working implementation |
| Local notifications: SOS, broadcast, message, assignment, acknowledgement, link change | Working implementation |
| Local profile with PIN, encrypted emergency contacts | Working implementation |
| 23 Compose screens, bottom-tab navigation | Working implementation |
| Room database **v2**, 14 tables, additive `MIGRATION_1_2` | Working implementation |
| Unit tests (router, dedupe, crypto, session, framing, rescue, cancellation, trust, retention, chat location, peer classification, map camera) | **66 tests in 12 classes, all passing** |
| Instrumentation tests (Room schema/DAO, 1→2 migration, database encryption) | **10 tests, all passing** on an Android 13 emulator |

A message is **never** shown as *Delivered* until the receiving device returns a signed
acknowledgement. "Handed to peer" only means one neighbour accepted the frame.

## Requirements

- Android 7.0 (API 24) or newer, with Bluetooth and/or Wi-Fi Direct hardware
- JDK 17 and the Android SDK (compile/target SDK 36, build-tools 36+)
- Gradle 8.13 wrapper is included; no global Gradle install needed

## Build

```bash
# Windows (Git Bash or cmd)
gradlew.bat :app:assembleDebug

# Linux / macOS
./gradlew :app:assembleDebug
```

The debug APK is written to:

```
app/build/outputs/apk/debug/app-debug.apk
```

Install it with `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

Set `sdk.dir` in `local.properties` (already pointing at a local SDK in this workspace) or export
`ANDROID_HOME`.

## First run

1. Read the three onboarding pages, then **Create local profile** (display name, role, optional photo,
   optional emergency contact, 4–8 digit PIN).
2. Grant nearby-device permissions when the home screen asks. On Android 12+ that is
   `BLUETOOTH_SCAN/CONNECT/ADVERTISE`; on 13+ also `NEARBY_WIFI_DEVICES`. Location is only requested
   for attaching coordinates to alerts and for Wi-Fi Direct discovery on older Android versions.
3. The mesh foreground service starts automatically once a profile exists and permissions are
   granted. A persistent notification shows peer count and queue size.

## Using the mesh

| Screen | Purpose |
| --- | --- |
| Home | Mesh state, peer count, queue, big SOS button, quick actions |
| SOS | Choose category, describe, attach GPS, send. Only a real acknowledgement marks it delivered |
| SOS history | Sent and received alerts with delivery state, cancellation state, cancel / re-send / archive |
| Chats | Conversations, queued/failed counters, retry, attach a location, start a chat with a known offline device |
| Devices | Discovered and connected peers over both transports, known-device directory |
| Bluetooth / Wi-Fi Direct | Radio status, discovery, connect, transport-specific warnings |
| Mesh status | Peers, queue, counters, dedupe diagnostics, network event log |
| Rescue | Open alerts, acknowledge, assign a volunteer, update status, add a note, enrol a trusted coordinator |
| Safety | Publish SAFE / NEED HELP / INJURED / TRAPPED / MISSING with optional coordinates |
| Broadcast | Category + message + validity, stored and relayed to every device, re-send while valid |
| Map | SOS and safety reports with coordinates on an OpenStreetMap view |
| Settings | Location sharing, relaying, notifications, service, TTL, retention, network passphrase, PIN |
| Profile | Display name, role, photo, encrypted emergency contact |
| Alerts / Privacy / About | Received notices, permission audit, safety notice |

### Connecting two phones

1. Install RESQNET on both phones and create a profile on each.
2. **Bluetooth:** pair the phones once in Android settings, open RESQNET on both, then
   Devices → Bluetooth → Search → Connect.
3. **Wi-Fi Direct:** open Devices → Wi-Fi Direct → Search on both and connect to the peer that
   appears. One phone becomes group owner and listens on TCP 8988.
4. Once a link is up, both devices perform a signed ECDH handshake, pin each other's key and show
   the peer as *Linked*. Queued messages flush automatically.

### What "delivered" means for rescue

When a volunteer acknowledges an SOS or a coordinator assigns it, the reporter's device does not just
receive a chat line: the update is carried inside the signed, encrypted chat envelope as a small
control block, and the reporter's own alert changes to **Acknowledged** / **Rescue assigned** with the
assignment and notes stored in Room. Devices that are neither the reporter nor the named volunteer
ignore the block.

A remote rescue instruction is applied only when the sender's key has been **enrolled on this
device** (Rescue → trusted coordinators, compared out of band by fingerprint). There is no authority
infrastructure, so the role itself still proves nothing about the person: the app labels the model a
prototype. See `SECURITY.md`.

### Cancelling an SOS

The reporter can cancel an alert from SOS history. Cancelling keeps the alert row (`CANCELLED`) and
publishes a signed `SOS_CANCELLATION` envelope to the broadcast channel, so devices that already hold
the alert close it and devices that reconnect later learn about it from the outbox. Only the reporter's
device may cancel; receivers verify that the alert sender, envelope origin and payload sender all
match.

## Data at rest

The database file `resqnet.db` is encrypted with **SQLCipher** — AES-256 with a per-page HMAC. Its
passphrase is 32 random bytes wrapped by a non-exportable Android Keystore key, so only ciphertext is
stored and an extracted file exposes no header, schema, names, coordinates or row counts.

On top of that, free text — chat bodies, SOS descriptions and notes, broadcast text, safety notes,
cancellation reasons and emergency contacts — carries a second, independent AES-256-GCM layer
(`enc1:`) under a separate Keystore key. Rows written by an older build are detected by their missing
prefix and re-encrypted in place.

An existing unencrypted installation is encrypted once, in place, on the first start after the
upgrade: the app checkpoints the WAL, exports into a temporary encrypted file, verifies it, and only
then swaps it in. If any step fails the plaintext database stays usable and the attempt is retried.
See `SECURITY.md` for the threat model and the residual risks — encryption at rest does not protect
against code running as the app on an unlocked device.

## Tests

```bash
./gradlew :app:testDebugUnitTest          # 56 JVM unit tests, all passing
./gradlew :app:connectedDebugAndroidTest  # schema/DAO, 1→2 migration and encryption (needs a device)
```

The 10 instrumentation tests have been run on an Android 13 x86_64 emulator: 0 failures. No
physical-device verification of Bluetooth, Wi-Fi Direct or the UI has been performed.

## Project layout

```
app/src/main/java/com/resqnet/
├── bluetooth/        RFCOMM transport
├── wifi/             Wi-Fi Direct transport
├── mesh/             envelopes, router, dedupe, mesh manager
├── security/         Keystore identity, handshake, frames, secret box, trust rules
├── data/             Room entities/DAOs, repositories, retention, content protection
├── messaging/        (chat surface lives in ui/screens/chat)
├── emergency/        (SOS/broadcast surfaces live in ui/screens)
├── location/         LocationManager wrapper, no fake fixes
├── rescue/           (coordination surface lives in ui/screens/rescue)
├── notifications/    channels and notifications
├── service/          foreground mesh service, boot receiver
├── ui/               theme, components, icons, screens, navigation
└── utilities/        profile photo store
```

See `ARCHITECTURE.md`, `DATABASE_SCHEMA.md`, `SECURITY.md` and `DEVELOPMENT_STATUS.md` for details,
the schema, the threat model and the honest list of limitations.
