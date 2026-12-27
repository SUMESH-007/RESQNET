# DEVELOPMENT_STATUS

Last updated: 2026-12-07 · connection audit pass, on top of the security and database completion pass
of 2026-11-23, the completion pass of 2026-11-22 and the software-readiness audit of 2026-11-21.

## Latest pass — connection audit (2026-12-07)

A targeted audit of the two radio transports, the mesh queue that depends on them, and the map
camera. Four defects were found and fixed. Full root-cause detail, files and test evidence are in
`TESTING_REPORT.md`; what is still unproven is in `KNOWN_LIMITATIONS.md`.

1. **Unrelated devices were offered as RESQNET peers** — the reported "Could not connect to iPhone".
   Every bonded device and every discovery result was listed with a Connect button. A pure,
   unit-tested `BluetoothPeerFilter` now drops Bluetooth classes that can never host the RFCOMM
   service, marks iOS devices as unsupported (with an explanation, and no Connect action), and keeps
   everything else as a *candidate* that still has to pass the authenticated handshake.
2. **The RFCOMM connect had no deadline and could run twice** — a blocking `connect()` that cannot be
   cancelled left the UI on "Connecting…" forever. A watchdog now closes the socket at the deadline,
   an in-flight set rejects a second attempt, and a simultaneous link replaces and closes the older
   socket instead of leaking it.
3. **Wi-Fi Direct reported CONNECTED before any link existed** — a group owner is "connected" only
   after the handshake now, `connect()` waits (bounded at 45 s) for a real link, and group state is
   reset when the group closes.
4. **The map stayed at world zoom** — the camera re-centred at a fixed 2.5 zoom on every
   recomposition. It now focuses once per fix at street zoom, leaves panning alone afterwards, and
   re-focuses on *Refresh position*.

Checks executed on 7 December 2026: `compileDebugKotlin` PASS, `testDebugUnitTest` PASS (66 tests,
0 failures), `lintDebug` PASS (0 errors, 44 warnings, 2 hints), `assembleDebug` PASS. Not run:
`connectedDebugAndroidTest` (no emulator booted) and any physical-device test (no device attached).

Nothing was rebuilt from scratch. The cryptographic protocol, Bluetooth RFCOMM and Wi-Fi Direct
transports, mesh routing, outbox and ViewModel/Compose structure were extended, not replaced; the
transports were not touched by the 23 November pass. **No physical device is available in this
workspace.** An Android 13 x86_64 emulator was used for the instrumentation tests and one runtime
smoke test, so everything below is either a build result, an emulator result, or explicitly listed as
unverified.

## Verdict

The database is encrypted as a whole file with SQLCipher under a Keystore-wrapped key, on top of the
existing field-level layer, and the v1→v2 migration has actually been executed against real database
files rather than merely compiled. 66 JVM unit tests and 10 instrumentation tests pass, lint is clean
of errors, and the debug APK builds with an encrypted database whose header and WAL contain no
readable schema. The Bluetooth and Wi-Fi Direct connection paths are now honest about what they have
actually established. It is ready for device testing, not for operational use: no message has ever
travelled between two phones.

## Build and checks

Run on 2026-11-23; the emulator for the instrumented row was `ia-test` (Android 13, API 33, x86_64).

| Command | Result |
| --- | --- |
| `./gradlew :app:compileDebugKotlin` | **PASS** |
| `./gradlew :app:testDebugUnitTest` | **PASS** — 56 tests in 10 classes, 0 failures, 0 errors, 0 skipped |
| `./gradlew :app:compileDebugAndroidTestKotlin` | **PASS** — instrumentation sources compile |
| `./gradlew :app:connectedDebugAndroidTest` | **PASS** — 10 tests on `ia-test(AVD) - 13`: 0 failures, 0 errors |
| `./gradlew :app:lintDebug` | **PASS** — 0 errors, 43 warnings, 1 hint |
| `./gradlew :app:assembleDebug` | **PASS** — `app/build/outputs/apk/debug/app-debug.apk` (23,231,164 bytes) |

Re-run on 2026-12-07 after the connection audit, in the same workspace:

| Command | Result |
| --- | --- |
| `./gradlew :app:compileDebugKotlin` | **PASS** |
| `./gradlew :app:testDebugUnitTest` | **PASS** — 66 tests in 12 classes, 0 failures |
| `./gradlew :app:lintDebug` | **PASS** — 0 errors, 44 warnings, 2 hints (46 issues) |
| `./gradlew :app:assembleDebug` | **PASS** — `app/build/outputs/apk/debug/app-debug.apk` (22,569,569 bytes) |
| `aapt2 dump badging app-debug.apk` | `package: name='com.resqnet' versionCode='1' versionName='1.0.0'`, targetSdk 36, launcher `com.resqnet.MainActivity` |
| `./gradlew :app:connectedDebugAndroidTest` | **not run** — no emulator booted for this pass |

Toolchain: AGP 8.13.0, Gradle 8.13 (wrapper included), Kotlin 2.2.21, Hilt 2.57.2, Room 2.8.1,
SQLCipher for Android 4.20.0, Compose BOM 2025.10.01, compileSdk/targetSdk 36, minSdk 24, JDK 17.

The APK grew from 14,788,356 to 23,231,164 bytes (+8.44 MB). Almost all of it is the SQLCipher native
library shipped for four ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`); no attempt was made to
trim it, since dropping an ABI would ship a build that silently runs unencrypted on that device.

## Signing (2026-12-07)

Updates failed with `INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package com.resqnet signatures do
not match newer version`. There was no `signingConfigs` block, so every debug APK was signed by
Gradle's implicit default key at `~/.android/debug.keystore`. That file was regenerated on
2026-12-07 19:01 (its certificate is valid from that timestamp), which silently produced a new
certificate and broke the update path for the build installed at 15:37.

The debug key now lives in the project at `app/signing/resqnet-debug.keystore` and is wired to both
`debug` and `debugAndroidTest` in `app/build.gradle.kts`, so the certificate no longer depends on a
per-machine file that the toolchain may replace. `release` still has no signing config and produces
an unsigned APK; a release key must be created and kept outside the repository before distributing.

| Build | Certificate SHA-256 |
| --- | --- |
| Installed on device (15:37, key lost) | `53:8A:01:EE:F8:57:B8:84:AA:17:E7:ED:98:62:B3:32:05:18:FD:69:1B:CC:A9:C8:7A:CE:EE:EB:E4:BA:CB:02` |
| Current build (project key) | `F6:FD:27:B0:62:B7:8C:57:20:66:4C:42:69:B5:FD:D3:32:5D:67:17:3C:00:F8:73:FF:2A:91:12:5B:7D:17:62` |

The older certificate's private key is not recoverable (its keystore was overwritten in place and no
copy exists on the machine), and the installed database key is wrapped by a non-exportable
AndroidKeyStore key that uninstall destroys. The installed build therefore cannot be updated in
place and its data cannot survive a reinstall; see the advisory in `TESTING_REPORT.md`.

### Product flavors: `prod` and `dev`

Because the certificate installed on the phone cannot be reproduced, the app now also builds a
separate development package that installs next to it:

| Flavor | Application ID | Launcher label | APK |
| --- | --- | --- | --- |
| `prod` | `com.resqnet` (unchanged) | RESQNET | `app/build/outputs/apk/prod/debug/app-prod-debug.apk` |
| `dev` | `com.resqnet.dev` | RESQNET Dev | `app/build/outputs/apk/dev/debug/app-dev-debug.apk` |

Both flavors use the same code, the same `namespace`, and the same project signing config, so they
carry the identical certificate (`F6:FD:27:…:17:62`) and produce one installable package each. A
different application id means a different data directory, a different AndroidKeyStore namespace
and a different launcher entry: installing the dev build does not touch a `com.resqnet` install, its
SQLCipher database or its Keystore-wrapped database key, and it cannot read that data either.

Nothing in the mesh depends on the package name. The frame format, protocol version, hop logic,
ECDSA identities, Bluetooth RFCOMM UUIDs, Wi-Fi Direct group and the fixed TCP port 8988 are shared
constants, and the only use of the package name is the osmdroid HTTP user agent. A `dev` build
therefore speaks the same protocol as another `dev` build and as a `prod` build; interoperation has
not been exercised on hardware, so it stays unverified until two devices are paired.

Gradle variants are now `<flavor><BuildType>`, so the previous commands map as
`assembleDebug` → `assembleProdDebug`, `testDebugUnitTest` → `testProdDebugUnitTest`,
`lintDebug` → `lintProdDebug`, and the dev equivalents are `assembleDevDebug`,
`testDevDebugUnitTest`, `lintDevDebug`.

### Development keystore: backup requirement

`app/signing/resqnet-debug.keystore` (alias `androiddebugkey`, password `android`) signs every debug
build of both flavors. It is listed in `.gitignore` and must never be committed or published: it is
the identity that makes updates install in place.

- Back it up outside the repository to a private, encrypted location (password manager attachment or
  an encrypted archive) and record the store/key password alongside it.
- Losing it, or letting the toolchain regenerate `~/.android/debug.keystore`, means the next build
  cannot be installed over an existing one (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) and the only
  recovery is an uninstall that destroys the app's AndroidKeyStore keys and its encrypted database.
- A clean checkout cannot build until the file is restored; there is deliberately no fallback to
  `~/.android/debug.keystore`.

## Feature status

Labels are used exactly as requested. "Tested" means an automated test executes the logic — on the
JVM or on the emulator, never on hardware. The final section lists what was not verified.

| # | Feature | Status | Evidence and gap |
| --- | --- | --- | --- |
| 1 | Distributed SOS cancellation | **Implemented and tested** | Signed `SOS_CANCELLATION` envelope (broadcast, TTL, dedupe, outbox-persisted), `sos_cancellations` audit table, receivers apply it only for the reporter (`SosCancellationRules`), ACK updates the cancellation's own delivery state. `SosCancellationTest` (5 tests). The radio path between two devices is unexercised. |
| 2 | Location sharing in chat | **Implemented and tested (payload only)** | Composer location action reads a real fix; `ChatPayload`/`messages` carry latitude, longitude, accuracy, timestamp and stale flag; the chat card renders them and re-send preserves them. `ChatLocationPayloadTest` (3). The GPS attach path and permission flow have never run. |
| 3 | Messaging a disconnected known device | **Implemented but not tested** | Conversations lists known devices with no live link; sending persists the message as `QUEUED` with an outbox row that flushes on the next link. No automated test drives this path. |
| 4 | Retry for SOS and broadcasts | **Implemented but not tested** | `resendChat`/`resendSos`/`resendBroadcast` rebuild the payload and enqueue a fresh envelope id with `refId` = domain id, so receivers do not dedupe the retry while the UI stays bound to one record. SOS retry refuses a closed or expired alert; broadcast retry refuses an expired broadcast. No test exercises a failing send followed by a successful retry. |
| 5 | Configurable retention and archive | **Implemented and tested** | `retention_days` preference (Keep/7/30/90, default Keep), `RetentionRepository.plan()/apply()`, archive flags with per-card actions, confirmation dialog stating local-only irreversible deletion, sweep at service start. `RetentionPolicyTest` (4). The DAO deletion queries themselves have not executed. |
| 6 | Room migration tests | **Implemented and tested** | `ResqNetMigrationTest` — v1→v2 data survival (`migrate1To2_keepsMessagesAlertsDeliveryRecordsAndOutbox`) and a v2 reopen through Room without destructive fallback — **executed on the emulator, both pass**. Running them found two real defects in the fixtures/assertions, both fixed. |
| 7 | Database encryption at rest | **Implemented and tested** | Whole file encrypted with SQLCipher; passphrase = 32 random bytes wrapped by a non-exportable Keystore AES-256-GCM key (`DatabaseKeyStore`); in-place encryption of an existing plaintext database with checkpoint → export → verify → swap, crash-safe via a `.migrating` marker (`DatabaseProtection`). The field-level `enc1:` layer is retained as a second, independent layer. `DatabaseEncryptionTest` (4 tests) passes on the emulator, and an installed debug build's `resqnet.db`/`-wal` contain no `CREATE TABLE` text. Not covered: an upgrade over real user history on a physical device, and key loss (recorded as R8 in `SECURITY.md`). |
| 8 | Rescue role trust and verification | **Implemented and tested — prototype trust model** | Remote rescue controls require a local `rescue_trust` record for the sender's device id whose pinned key equals the signing key, plus a coordinating role; failures log `RESCUE_UNTRUSTED` and remain a chat line. `RescueTrustTest` (7). There is no authority infrastructure: every device must enrol a coordinator separately by fingerprint. |
| 9 | Bluetooth peer classification | **Implemented and tested (logic only)** | `BluetoothPeerFilter` rejects classes that cannot host RFCOMM, flags iOS as unsupported and keeps the rest as candidates. `BluetoothPeerFilterTest` (6). No radio involved: the phone-to-phone path is still unverified. |
| 10 | Bluetooth / Wi-Fi Direct connection truthfulness | **Implemented but not verified** | Connect deadline with socket watchdog, in-flight and duplicate-link guards, replacement-safe link teardown; Wi-Fi Direct reports CONNECTED only after the handshake and bounds link establishment at 45 s. Exercised by compilation and review only; no socket was opened. |
| 11 | Map camera follows the real fix | **Implemented and tested (logic only)** | `MapCamera` focuses a new fix once at zoom 15.0 (13.0 for a report) and stops fighting the user. `MapCameraTest` (4). The rendered map has not been seen. |

## What was added, by layer

| Layer | Change |
| --- | --- |
| Security | `DatabaseKeyStore` (generates, wraps, unwraps and stores the database passphrase; exposes only ciphertext). |
| Database | `DatabaseProtection` (encrypted open decision, plaintext detection, in-place encryption, verification, interrupted-run recovery). `AppModule.provideDatabase` now opens through `SupportOpenHelperFactory` when encryption is available; `ResqNetApp.onCreate` calls `DatabaseProtection.ensure()` before Hilt builds the database. |
| Build | `net.zetetic:sqlcipher-android:4.20.0`, `androidx.sqlite:sqlite:2.7.0`. |
| Schema | Unchanged at v2 — the file-level encryption is orthogonal to Room; `user_version` is carried across the export so Room's validation is unaffected. |
| Tests | New `DatabaseEncryptionTest` (4); `ResqNetMigrationTest` extended to seed and assert `rescue_assignments`. |

Earlier passes (unchanged by this one) added the schema v2 columns and tables, the cancellation,
trust and retention repositories, the mesh envelope branches for cancellation, location and retries,
and the corresponding SOS history, chat, conversations, broadcast, settings and rescue screens.

## Automated tests

| Test class | Tests | Covers |
| --- | --- | --- |
| `mesh.MessageRouterTest` | 12 | routing, TTL, path loops, addressing |
| `security.CryptoEngineTest` | 9 | AEAD, KDF, key exchange |
| `security.RescueTrustTest` | 7 | fingerprints, trust gate, revocation |
| `security.FrameCodecTest` | 5 | framing limits and rejection |
| `mesh.SosCancellationTest` | 5 | cancellation payload, authority, dedupe |
| `mesh.EnvelopeDeduplicatorTest` | 4 | memory + persistent dedupe |
| `mesh.RescueControlPayloadTest` | 4 | rescue control codec |
| `data.RetentionPolicyTest` | 4 | retention boundaries, pending protection |
| `mesh.ChatLocationPayloadTest` | 3 | chat location payload |
| `security.SecureSessionTest` | 3 | counter, replay, tag rejection |
| `bluetooth.BluetoothPeerFilterTest` | 6 | peer classification, iOS rejection, major-class mask |
| `ui.screens.map.MapCameraTest` | 4 | focus once per fix, reset |
| **Total (JVM)** | **66** | 0 failures, 0 errors, 0 skipped |

Instrumentation, **executed on `ia-test` (Android 13), 10 tests, 0 failures**:

| Test class | Tests | Covers |
| --- | --- | --- |
| `data.ResqNetDatabaseTest` | 4 | SOS status/assignment updates, conversation ordering, persistent dedupe across reads, broadcast pruning |
| `data.ResqNetMigrationTest` | 2 | v1→v2 row survival, v2 reopen without destructive fallback |
| `data.DatabaseEncryptionTest` | 4 | plaintext→encrypted with Room still reading, foreign key cannot open the file, key stable and stored only as ciphertext, interrupted migration restores plaintext |

## Data at rest

- `resqnet.db` is SQLCipher ciphertext: AES-256 with a per-page HMAC, SQLCipher 4 defaults. The file
  header is a random salt, not `SQLite format 3`.
- The key is 32 random bytes per installation, wrapped by the non-exportable Keystore key
  `resqnet_database_key_v1`; only `wrapped_database_key_v1` ciphertext is stored.
- Free text keeps its own `enc1:` AES-256-GCM layer under a separate Keystore key, so the same rows
  stay protected if the file-level key is ever weakened.
- Not encrypted: the mesh network passphrase, which remains plaintext in DataStore (R1), and the
  device id (R5). Both are documented as residual risks rather than fixed, with reasons.

## Residual risk

Full reasoning is in `SECURITY.md` ("Security review — 23 November 2026"). Summarised:

1. **R1** — the mesh passphrase is still plaintext in DataStore; moving it to the Keystore would make a
   Keystore outage silently fall back to the default group key.
2. **R2** — rotating the passphrase leaves old-key envelopes in `outbox` undecryptable.
3. **R3** — the content KDF is PBKDF2-SHA256 with 60,000 iterations and a fixed salt.
4. **R4** — no StrongBox backing or key attestation.
5. **R5** — the device id is plaintext; pseudonymous, not secret.
6. **R6** — the duplicate-detection cache is bounded and pruned by count.
7. **R7** — rescue trust is a manual fingerprint comparison (prototype model).
8. **R8** — losing the database key makes an encrypted database unopenable; the degraded-mode fallback
   does not apply to an already-encrypted file.

## Not verified from this environment

1. **No physical-device validation.** Bluetooth RFCOMM and Wi-Fi Direct behaviour — pairing, group
   formation, OEM power management, socket throughput — has never been exercised on hardware.
2. **No two-device end-to-end test.** Handshake, framing, envelope signing, cancellation, location and
   the rescue trust gate are tested in isolation; socket-to-socket behaviour is untested.
3. **The encryption upgrade was not run over real history.** It was exercised on a seeded plaintext
   database on the emulator, not on an installation with months of messages and pending alerts.
4. **The UI has never been rendered.** Layout, spacing, contrast and small-screen behaviour were
   reviewed from source only; one launch smoke test confirmed the app starts, not that screens look
   right.
5. **Instrumentation ran on an emulator only**, and only on API 33 x86_64 — not on API 24 (the minimum)
   or on an ARM device, where the SQLCipher ABI and Keystore behaviour differ.
6. **Map tiles** need one online session to cache an area; the coordinates view is the offline path.

## Hardware-testing checklist

1. Install `app-debug.apk` on two phones (Android 12+ recommended), create profiles, grant nearby
   device and notification permissions.
2. Pair the phones in Android settings, open RESQNET on both, then Devices → Bluetooth → Search →
   Connect. Confirm both sides show *Linked* and `PEER_CONNECTED` in Mesh status.
3. Send a chat: expect *Handed to peer*, then *Delivered* after the ACK. Attach a location and confirm
   the card shows coordinates, accuracy and age on both devices.
4. Turn the second phone off, open Chats → known devices, start a conversation with the offline
   device, send a message, confirm it is *Queued*; reconnect and confirm it flushes once.
5. Let a message fail or expire, press *Retry*, confirm it becomes *Queued* and is delivered once the
   peer returns. Repeat for a broadcast and for an SOS that never left the device.
6. Send an SOS with GPS on; on the second device enrol the reporter's coordinator by fingerprint in
   Rescue, then acknowledge. As an untrusted device, confirm the instruction is logged
   `RESCUE_UNTRUSTED` and does not change the alert.
7. Cancel that SOS from SOS history: confirm the second device closes the alert, the cancellation shows
   *Delivered* once acknowledged, and a device that was offline during the cancellation closes the
   alert when it reconnects.
8. Archive a message and an alert, set retention to 7 days with old settled records, run *Delete
   eligible records now*, and confirm archived and pending records survive.
9. **Upgrade-install over a v1 build that has history.** Confirm the app opens without wiping data, no
   alert or queued message is lost, chat bodies still display, and
   `adb shell run-as com.resqnet ls databases` shows `resqnet.db` with no `.plaintext-bak`,
   `.enc-tmp` or `.migrating` left behind. Then pull the file and confirm it does not start with
   `SQLite format 3`.
10. Repeat 2–3 over Wi-Fi Direct only, then with a third phone relaying for a device out of range.
11. Toggle *Keep the mesh running* off in Settings; confirm the peer shows *Disconnected* on the other
    phone and the link is closed, then toggle it back on.
12. Deny notification and location permission, then repeat SOS and safety flows: confirm they are
    delivered without coordinates and the UI says so.

## Lint

0 errors, 43 warnings, 1 hint. The three new warnings over the previous audit are `UseKtx` suggestions
in `DatabaseKeyStore` (Base64 helpers) — stylistic, not correctness. The rest are unchanged in kind:
newer dependency/tool versions (25), Compose `ModifierParameter` ordering, unused legacy
resources/strings, monochrome launcher icon, `OldTargetApi` and `KaptUsageInsteadOfKsp`. The
correctness types — `MissingPermission`, `NewApi`, `ConstantLocale` — remain at zero.

## White theme and device-detection overhaul (2026-12-09)

**Theme.** The app is now light-only. `Color.kt` holds the white palette (background `#FFFFFF`,
cards `#F5F6F8`, primary text `#171717`, secondary text `#666666`, SOS red `#E53935`, success and
connected green `#1E8E3E`, Bluetooth blue `#1565C0`, Wi-Fi Direct teal `#00796B`) and `Theme.kt`
uses `lightColorScheme`. The old navy constants were renamed (`AppBackground`, `CardSurface`,
`SurfaceAlt`, `CardOutline`); every screen that used them picked up the new values. The window
background, system bars and launch splash are white with dark status-bar icons.

**Device detection.** `com.resqnet.discovery.NearbyDeviceDirectory` classifies every radio record as
`CONNECTED`, `VERIFIED`, `DISCOVERED`, `UNAVAILABLE` or `KNOWN`. Rules:

- A record is "discovered" only inside the current discovery session. Starting a session (engine
  start or **Scan now**) drops earlier unverified results.
- Scan results expire after 90 s (`NearbyRules.DISCOVERY_TTL_MS`); unverified records are deleted
  after 10 min.
- "Verified" requires a completed authenticated handshake (`PeerLink` → `SecureSession`), never an
  open socket.
- Bluetooth bonded devices are kept in a separate list (`BluetoothTransport.paired`) and are
  labelled "range not confirmed". They are not scan results.
- One phone seen on Bluetooth and Wi-Fi Direct is one row; a renamed phone keeps one row; a new
  address for a verified device folds into the same identity.
- `NearbyDeviceRegistry` feeds the directory from the transports, seeds it from the `devices`
  table, and prunes on a 15 s timer.

**SOS from Home.** The Home button opens a confirmation dialog with a category picker (nothing is
sent on a single tap). It captures the real GPS fix when permission allows, creates an alert id,
writes the alert to the database, then publishes it. With no peer it stays pending in the outbox and
is retried. The Home screen shows an Active SOS card with the real state, Cancel and Retry.

**Transport hardening.** Bluetooth scan results expire 90 s after a scan ends and earlier results are
cleared at the start of a new scan. Wi-Fi Direct refuses a second concurrent invitation to the same
address and releases a formed group when no application link followed. Map screen defaults to the
coordinate list when the device is offline, so no view depends on tile downloads.

## Repair round 2026-12-09 (stability)

**1. Radio broadcasts were blocked on Android 13+.** Both transports registered their receivers with
`RECEIVER_NOT_EXPORTED`. The Bluetooth stack and the Wi-Fi P2P service send their broadcasts with
uid -1, so the platform dropped every one of them. Logcat showed
`Exported Denial: ... act=android.net.wifi.p2p.STATE_CHANGED ... not specifying RECEIVER_EXPORTED`.
Consequences: no Wi-Fi Direct peer list, no group owner address, no group change, and no Bluetooth
`ACTION_FOUND` or discovery-finished event, so scan results never expired. Both receivers now use
`RECEIVER_EXPORTED`; every payload is still checked by the authenticated handshake.

**2. The mesh engine could stay dead for the whole session.** A transport that could not start (radio
off, permission granted later) was never started again, because `MeshNetworkManager.start()` returns
early once the engine is marked started. "Scan now" then called `startDiscovery()` on a stopped
transport, which registered receivers and returned true, so the UI said "Scanning" while nothing
reached the app. Now `refreshDiscovery()` starts the engine when it is not running, restarts a
transport whose status is DISABLED, PERMISSION_REQUIRED or ERROR, and returns false when no scan is
really running. Both `startDiscovery()` implementations also start their transport first.

**3. Bluetooth re-enable was not handled.** `ACTION_STATE_CHANGED` handled only the off case, so after
Bluetooth was switched back on the listening socket stayed closed: the phone could dial out but could
never accept a link. The on case restarts the server socket.

**4. The mesh service is re-checked on every foreground return.** `ResqRoot` used to start the
service only when the logged-in user id changed. It now also re-checks when the activity resumes, so a
permission granted in Android settings, or a service stopped by the system, recovers without an app
restart.

**5. Chat can no longer crash on the way in.** The route argument is URI-encoded on navigate and
declared with a default, so a device id containing a reserved character or a restored route cannot
fail to match. A blank or missing argument opens the broadcast channel with an explanatory banner. A
database read failure becomes a banner instead of an exception inside the composition, the scroll call
is clamped and guarded, and a peer that is not in the local directory is labelled instead of looking
like an empty chat that works.

## 10 December 2026 — simplification to four destinations

**1. The app now has four destinations.** Home, Nearby (devices), Chat, SOS. The bottom bar used to
carry Chats, Devices, Rescue and Settings, and Home carried eight action tiles (Map, Broadcast,
Safety, Rescue, Mesh, History, Chat, Devices) that duplicated the bar. The Map, Rescue, Safety,
Broadcast and Mesh screens and the separate Bluetooth and Wi-Fi Direct screens are no longer
routes. Their code, services, tables and encryption are untouched; they are simply not reachable
from the UI. Profile and Settings are the icons in the Home header, and SOS history and category
guidance are reached from the SOS tab.

**2. Bluetooth and Wi-Fi Direct are controls inside Nearby devices.** Each radio has one card with
its real status, its detail line and the one action that makes it useful (make this phone
discoverable, or search again). "Connected now", "Verified", "Discovered nearby", "Unavailable",
"Previously known" and "Paired phones" stay as labelled sections, so the screen never claims a link
that does not exist.

**3. A Bluetooth scan could never see the other phone.** Android reports only discoverable devices
in a scan, and a phone is hidden unless the user allows discoverable mode. Nothing in the app asked
for it, so Phone A could not find Phone B even with both radios on and both phones paired. Nearby
devices now has "Make this phone discoverable · 5 min", which opens the system dialog
(`ACTION_REQUEST_DISCOVERABLE`, 300 s) and reports the real result in the app. Verified on the
emulator: the system dialog appears and "Allow" is followed by the in-app confirmation.

**4. Location no longer blocks the mesh.** `wifiDirectPermissions()` requested `ACCESS_FINE_LOCATION`
on every Android version, and `MeshService.startIfPermitted` needs every mesh permission. A user who
refused location therefore kept the foreground service from starting at all: no listening socket, no
Wi-Fi Direct group, no link, while the UI looked healthy. Android 13+ does not need location for
Wi-Fi Direct because the manifest declares `NEARBY_WIFI_DEVICES` with `neverForLocation`; only older
versions do. The mesh permission set is now the radio set, and location is requested separately for
GPS coordinates.

## 11 December 2026 — radio state machines and honest Home values

**1. Wi-Fi Direct could only say "Wi-Fi Direct is busy" and stop.** `WifiP2pManager` accepts one
operation at a time, but the transport started a new `discoverPeers()` on every tap of "Search
again" and could also start a group invitation while a search was still running. The framework
answered `BUSY`, and the old code printed that reason as a final error with no recovery. The
transport now tracks the real framework phase (`P2pPhase`: IDLE, INITIALIZING, DISCOVERING,
PEERS_FOUND, CONNECTING, GROUP_FORMED, APPLICATION_HANDSHAKE, CONNECTED, DISCONNECTED, ERROR): a
search while a search runs returns the running scan, a search while a connection is in progress is
refused with an explanation instead of a BUSY error, a search before a connection is ended first, a
BUSY answer is retried once after the framework releases the previous operation, a search window
has a 30 s end, and a lost channel is re-initialised instead of leaving the radio dead until an app
restart. The Nearby screen shows the phase in plain words and disables "Search again" while a search
or a connection is in progress.

**2. Bluetooth scanning was unbounded and repeated.** The transport asked the adapter for a new scan
without cancelling the old one, so a second tap either failed silently or produced "Scan already
running". A scan now cancels any scan left by an earlier session, retries once if the stack needs a
moment, refuses to run while an RFCOMM connect is in progress, is ignored while a scan window is
open, and has a 20 s window that always ends the "Scanning" status.

**3. RFCOMM was tried against unpaired phones.** Classic Bluetooth needs an authenticated link;
connecting to an unpaired phone fails at socket level and produced the same "No RESQNET service
answered from Bluetooth device." message as a phone that is not running RESQNET. The transport now
starts pairing (`createBond`) and waits up to 25 s for the result before it opens the service socket,
and says "Could not pair … accept the pairing request on both phones" when that fails.

**4. The listening socket could stay dead.** When `accept()` threw (radio off, stack reset) the old
server socket was kept, so every later adapter-on event saw `serverSocket != null` and skipped the
reopen. The socket is now cleared on failure, so the phone can be found again after Bluetooth is
switched off and on.

**5. Home no longer prints CONNECTED.** The first metric tile was labelled CONNECTED and showed the
number of linked peers, so a phone with no link still read "CONNECTED 0". The label is now PEERS.
Home values (mode, queue count, peer count, radio states, SOS state, recent alerts) all come from the
engine state and the encrypted database.

## 11 December 2026 — online/offline coordination (second round)

Architecture before: the offline pipeline was already local-first (message row, then outbox row,
then transport, then ACK before DELIVERED), but there was no single place that decided the delivery
path. `ConnectivityWatcher` reported internet only to the Home banner, the mesh engine read the
transports directly, and a radio that stopped (permission denied, adapter off, failed Wi-Fi Direct
channel) stayed dead until the app restarted. No online transport existed, and none was invented.

Architecture after:

1. **`ConnectivityCoordinator` + `RoutePlanner`** (new, `mesh/ConnectivityCoordinator.kt`). One state,
   `NetworkRoute`, combines measured internet availability and validation, Bluetooth readiness,
   Wi-Fi Direct readiness, the number of linked peers and the outbox count. `RoutePlanner` is pure
   Kotlin, so the decision is unit tested without a device. `onlineTransportConfigured` is always
   false, because the project has no backend; `ONLINE_BACKEND.md` records what would be needed.
2. **The engine logs every path change.** `MeshNetworkManager` collects `NetworkRoute` and writes a
   `ROUTE` network event when the summary changes, so a later "why was this queued" question has an
   answer in the event log.
3. **Radios recover by themselves.** The scheduler loop now restarts a transport whose status is
   DISABLED, PERMISSION_REQUIRED or ERROR (once per 60 s per radio, never while that radio still has
   links). Before, granting a permission after start, or switching Bluetooth back on, needed an app
   restart.
4. **A repeated envelope is acknowledged again.** The sender resends the same envelope id until an
   ACK arrives, and the receiver used to drop it as a duplicate without a new ACK, so a lost ACK
   left the message stuck at SENT until expiry. Duplicates are still never stored or relayed twice,
   but they are acknowledged again (`AcknowledgementRules`).
5. **Home tells the truth about internet.** The banner counts only a validated connection, so a
   captive portal is reported as "connected but not verified" instead of "Internet available", and
   the text says that messages travel over the mesh because no online backend is configured. Home
   also shows a "Delivery path" row from `NetworkRoute`.

Nothing was removed: SQLCipher, field encryption, device signatures, TOFU pinning, the outbox, the
routing engine, package ids and signing are untouched. No database or key was deleted.

## Option A decision — 11 December 2026 (fully offline, no backend)

The project owner selected **Option A: fully offline, no backend**. No cloud messaging, Firebase,
HTTP API, WebSocket, relay server, cloud database, hosting or paid service is added, and none exists.

Architecture changes in this pass:

1. **Home depends on the mesh only.** The banner used to change with internet state ("OFFLINE MODE ·
   no internet"). It now reports the mesh: linked peers, queued messages, a radio that is off or in
   error, or "mesh ready". It says explicitly that no internet is needed. A phone with working
   internet and a phone with no internet show the same functional screens.
2. **`NetworkRoute.summary` no longer mentions internet.** The old "Internet only · the mesh partner
   apps are not available" line was removed, because with no backend the internet is not a delivery
   path. The text now names the radios: "No radio available · check Bluetooth and Wi-Fi Direct".
   `internetAvailable`/`internetValidated` stay in the state as diagnostics only.
3. **Home shows the last activity time** from `MeshState.counters.lastActivityAt`, labelled as this
   session, because the counters are in memory and are reset by an app restart.

Nothing was removed: SQLCipher, field encryption, device signatures and pinning, the outbox, the
router, both transports, package ids and signing are unchanged. No database or key was deleted.

## Device-report fixes — 13 December 2026

1. **Nearby list can no longer diverge from the Bluetooth list.** `NearbyDeviceRegistry` now holds
   one lock for every directory read and write, publishes an empty result like any other result, and
   logs a failed merge instead of letting a collector die. `MeshNetworkManager` wraps both collectors
   in `runCatching`.
2. **Unsupported devices are marked, not offered.** `BluetoothPeerFilter` gained accessory name
   hints for devices that report no useful class, the scan keeps every device it finds (marked
   "not connectable"), and the bonded list keeps only RESQNET candidates.
3. **Status words follow the radios.** New `MeshModeRules` plus `MeshMode.READY`: "Searching" only
   while a scan or link attempt runs. The Nearby pill shows the scan result after the scan ends.
4. **Wi-Fi Direct names the real failure.** New `WifiDirectRules`: Wi-Fi off gives "Wi-Fi required
   for Wi-Fi Direct", unsupported hardware says so, BUSY is retried once. Wi-Fi state changes are
   received, so the channel recovers when Wi-Fi comes back and links close when it goes off.
5. **Home banner is measured, not assumed.** New `HomeMeshStatus` prints each radio's real state and
   never says the mesh is ready with zero peers.

Nothing was removed: SQLCipher, field encryption, device signatures and pinning, the outbox, the
router, both transports, package ids and signing are unchanged. No database or key was deleted.

## Stage 1 — shared-location map, distance and SOS integration (13 December 2026)

The staged reliability plan is being followed: Stage 1 is finished and tested in code, Stage 2
(offline tile packs) and Stages 3-4 (voice) are not started yet.

1. **Every location card opens a full-screen map.** `LocationDetailScreen` shows an osmdroid map
   (cached tiles only) with a pin at the reported position and a marker for the phone's own fix.
   The detail card under the map always lists the exact coordinates, accuracy, fix time, owner,
   source, a freshness pill and the straight-line distance.
2. **Coordinates are the fallback, never a fake map.** When tiles are missing, or the coordinates
   are invalid, the screen switches to a coordinate view. It never draws a marker at a guessed
   place and never fills in missing values.
3. **Maths is geodesic and tested.** New `GeoMath` holds the Haversine distance, the initial
   bearing, the eight-point compass name, distance text, accuracy bands and freshness. `null` is
   returned for any invalid coordinate, so the UI says "cannot be calculated".
4. **Wording is honest.** The distance is labelled "Straight-line distance" and the detail card
   says that RESQNET has no road data, so it is not a walking or driving distance.
5. **SOS cards carry the same information.** Each stored alert with coordinates shows distance,
   accuracy and two actions: open the map and copy the coordinates. The SOS screen links to the
   situation map.
6. **Copy and external map use installed apps only.** `LocationActions` copies the pair to the
   clipboard and hands a `geo:` intent to an installed map app; it reports when no app accepted it
   and has no internet fallback.
7. **Offline behaviour is explicit.** The map view is told not to use a data connection when the
   phone is offline, so cached tiles draw and nothing is downloaded.

Nothing was removed: SQLCipher, field encryption, device signatures and pinning, the outbox, the
router, both transports, package ids and signing are unchanged. No database or key was deleted.

## Stage 1 accuracy fixes and Stage 2 offline maps — 13 December 2026

Stage 2 is implemented as described below. Stages 3-4 (voice) are still not started.

1. **Accuracy and freshness were corrected.** The bands are now Good ≤10 m, Moderate ≤30 m,
   Poor >30 m and Unknown. Freshness is Fresh ≤30 s, Recent ≤2 min, Old ≤10 min and Very old
   beyond that. A small distance is printed as a real value ("9 m", "less than 1 m"), never hidden
   behind "under 10 m". Coordinates keep full precision; only the printed text is rounded.
2. **Distance uncertainty is shown.** `GeoMath.distanceReport` adds the two reported accuracies and
   warns when that sum is larger than the measured distance. The direction is hidden in that case
   and when the two points are closer than 5 m.
3. **Received coordinates are validated.** `IncomingLocationRules` drops NaN, infinite and
   out-of-range coordinates, impossible accuracies and timestamps far in the future before chat,
   SOS or safety data is stored. A rejected location is logged.
4. **Offline map packs use MBTiles.** osmdroid 6.1 already reads MBTiles, so each pack is one
   SQLite file of tiles plus metadata in `Android/data/<package>/files/map_packs`. Only metadata
   lives in Room (`map_packs`, database version 3, additive migration 2 → 3).
5. **Downloads are explicit and bounded.** The Offline Maps screen selects an area around the map
   centre, a ±2/5/10/25 km size and a zoom range. Tile count and size are shown before the start.
   The limit is 25,000 tiles or about 500 MB. A `.part` file is renamed only after every tile and a
   completeness marker are written, then the file is verified.
6. **Offline rendering never guesses.** `OfflineMapTiles` builds an osmdroid `OfflineTileProvider`
   from the installed packs and a connection is used only when the phone is online and has no
   pack at all. Without a pack for the area the screen shows the coordinate view and the "map data
   is unavailable for this area" message.
7. **Import, export and sharing are checked.** Import copies the chosen document to a temporary
   file, validates it and only then renames it, so a bad file can never replace a good pack.
   Export uses the system file picker; sharing uses a `FileProvider` URI and the Android chooser,
   which includes Bluetooth.
8. **Live location sharing is user controlled.** A switch on the situation map sends the phone's
   own fix over the existing encrypted chat envelope, at most once a minute and after about 25 m
   of movement. It stops when switched off or when location sharing is disabled in Settings.

Nothing was removed: SQLCipher, field encryption, device signatures, TOFU pinning, the outbox, the
router, both transports, package ids and the signing key are unchanged. No data was deleted.

## Stage 2 compliance audit (13 December 2026)

1. **OSM bulk download removed.** `tile.openstreetmap.org` is no longer used for downloads. The only
   tile URL source is `MapProviders`, driven by four empty `BuildConfig` fields; a URL on an
   OpenStreetMap host is rejected in code. With no source, `MapPackDownloader` makes no request and
   the screen disables the download button. Import of authorised MBTiles files is the supported path.
2. **Attribution and licence.** "© OpenStreetMap contributors · Open Database License (ODbL) 1.0" is
   shown on the map and the Offline Maps screen, and is written into each pack's metadata.
3. **Live location receive path completed.** `LiveLocationTracker` and `LiveLocationRules` keep one
   validated fix per device, reject duplicates and older sequence numbers, mark a device stale after
   2 minutes and drop it after 10. `MapViewModel` draws those fixes as markers with stable ids.
4. **Migration tests added.** `ResqNetMigrationTest` covers 2 → 3 and 1 → 3 through Room.
5. **Offline provider test added.** `OfflinePackProviderTest` checks that osmdroid reads our MBTiles
   tiles, plus missing tiles, zoom limits, corrupt files and bounds.

Build and checks: `testDevDebugUnitTest`, `testProdDebugUnitTest`, `assembleDevDebug`,
`assembleDevDebugAndroidTest`, `assembleProdDebug`, `lintDevDebug`, `lintProdDebug` all passed,
exit 0. Signing certificate, application ids, SQLCipher, encryption and the offline-only
architecture are unchanged.

## Stage 2 verification run (13 December 2026)

No physical phone was attached, so the instrumented tests ran on the Android 13 emulator
`resqnet-a33`.

1. **Instrumented tests: 23 of 23 passed, 0 failed.** This includes both migration tests
   (`migrate2To3_createsMapPackTableAndKeepsUserData`,
   `migratedFileFromVersionOneReachesVersionThreeWithRoom`), the SQLCipher tests, the osmdroid
   provider tests, and a new end-to-end import test class (`MapPackImportTest`).
2. **Two defects found and fixed.** A corrupt pack file could still be handed to osmdroid, because
   `OfflineMapTiles.provider` did not check the SQLite header; it does now and returns null instead.
   `DatabaseEncryptionTest` still expected schema version 2 and now expects 3.
3. **Live location tests added.** `LiveLocationTrackerTest` (10 tests) covers one marker per sender,
   moved markers, rejected older and duplicate updates, rejected invalid coordinates, two senders,
   stale and expiry. `LiveShareRulesTest` (5 tests) covers the start condition and the send interval.
   `ChatLocationPayloadTest` now proves the two live fields round-trip through the encrypted payload.
4. **UI text checked in code.** The map screen now shows the licence next to the attribution
   (`OfflineMapTiles.LICENCE_LINE`), not the attribution alone.
5. **Unit tests: 221 per flavour, 0 failures.** Lint 0 errors, 51 warnings per flavour. Both APKs
   rebuilt; the signing certificate is unchanged.

Still not verified: every real-phone item in `DEVICE_TEST_CHECKLIST.md`. That file has the exact
steps for two phones. No step was run.
