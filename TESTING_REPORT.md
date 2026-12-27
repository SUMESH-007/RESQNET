# TESTING_REPORT

Connection audit pass — **7 December 2026**.

This report covers one pass: an audit of the two radio transports, the mesh queue that depends on
them, and the map camera. It lists what was found, the root cause of each defect, the files that
changed, the fix, and exactly which checks were executed. Nothing here was verified on a physical
phone: no device is attached to this workspace, and an emulator has no Bluetooth Classic radio and
cannot form a real Wi-Fi Direct group.

## Summary

| Item | Result |
| --- | --- |
| Defects found and fixed | 4 |
| Files added | 4 (`BluetoothPeerFilter.kt`, `MapCamera.kt`, 2 test classes) |
| Files modified | 6 (`BluetoothTransport.kt`, `WifiDirectTransport.kt`, `MeshTransport.kt`, `NetworkScreens.kt`, `NetworkViewModel.kt`, `MapScreens.kt`) |
| `:app:compileDebugKotlin` | **PASS** |
| `:app:testDebugUnitTest` | **PASS** — 66 tests, 0 failures (was 56; 10 added) |
| `:app:lintDebug` | **PASS** — 0 errors, 44 warnings, 2 hints (46 issues) |
| `:app:assembleDebug` | **PASS** — `app/build/outputs/apk/debug/app-debug.apk` |
| `:app:compileDebugAndroidTestKotlin` | not run this pass (no instrumentation source changed) |
| `:app:connectedDebugAndroidTest` | **not run** — no emulator was booted for this pass |
| Physical-device tests | **none executed** — no device attached |

## Defect 1 — unrelated Bluetooth devices were offered as RESQNET peers

**Symptom reported by the user:** the Bluetooth screen shows *"Could not connect to iPhone"* next to
nearby paired devices, and no RESQNET peer ever connects.

**Root cause.** `BluetoothTransport.toDiscovered()` mapped *every* device Android reported — every
`ACTION_FOUND` result and every adapter-bonded device — into a `DiscoveredDevice`, and
`NetworkScreens.DiscoveredCard` rendered a **Connect** button for anything not already linked. There
was no filtering at all:

- headphones, speakers, car kits, keyboards, mice, gamepads, cameras, wearables and toys were listed
  as if they could join the mesh, and each connect attempt could only fail;
- an iPhone was listed the same way, although iOS exposes no Bluetooth Classic RFCOMM service that a
  third-party app can open, so the attempt could never succeed.

The failure was therefore presented as a connection error ("Could not connect to …") rather than as
"this device cannot be a RESQNET peer", which is what the user saw.

**Fix.**
New `com.resqnet.bluetooth.BluetoothPeerFilter` — pure Kotlin, no Android types, unit-tested:

- `NOT_A_PEER_DEVICE` for Bluetooth major classes that can never host the RESQNET service
  (audio/video, peripheral, imaging, wearable, toy, health); these are dropped from the discovered
  list entirely instead of being shown with a dead Connect button;
- `UNSUPPORTED_PLATFORM` for devices whose name identifies an iPhone/iPad/iPod/Apple device: listed,
  labelled "iOS device · RESQNET needs Android on both phones", with **no** Connect action;
- `PEER_CANDIDATE` for phones, computers, networking and unknown classes: still only a *candidate*,
  and still authenticated by the `PeerLink` handshake before it is ever counted as a peer.

`DiscoveredDevice` gained `connectable: Boolean = true`; `DiscoveredCard` shows a "Not supported"
pill instead of Connect when it is false. The Bluetooth screen now carries a banner stating that
RESQNET needs Android on both ends and that iOS is unsupported, and that audio/input devices are
hidden because they can never join the mesh.

The wire protocol, the RFCOMM UUID and the handshake are unchanged.

## Defect 2 — the RFCOMM connect had no deadline, and could run twice

**Root cause.** `openSocket()` called the blocking `BluetoothSocket.connect()` with no timeout. That
call cannot be cancelled, so a device that accepts the L2CAP inquiry but never answers left the
coroutine blocked; the ViewModel's `connecting` flag was never cleared and the screen stayed on
"Connecting…". The only guard against a second attempt was that same ViewModel flag, so a retry from
another entry point, or a race between two taps, could open two sockets to the same address. Two
devices dialling each other at the same time produced two links for one peer, and
`links[peerId] = link` silently leaked the older socket.

**Fix.**

- `connectSocket()` starts a watchdog that closes the socket after
  `MeshConstants.SOCKET_CONNECT_TIMEOUT_MS` (12 s); `connect()` then throws and the attempt fails
  with a real error instead of hanging.
- A `connecting` address set rejects a second attempt with "Already connecting to …", and an
  existing link for the address short-circuits with "Already linked to …".
- `registerPeer()` closes a replaced socket, and `unregister()` now ignores a late close from a link
  that a newer connection already replaced (`ConcurrentHashMap.remove(key, value)` result checked),
  so a replacement link is never removed from the peer list by the old socket's teardown.
- Error text distinguishes "no RESQNET service answered" (wrong device, app closed, not paired) from
  "answered but rejected the handshake" (passphrase mismatch).

## Defect 3 — Wi-Fi Direct reported CONNECTED before a link existed

**Root cause.** `onConnectionInfo()` set `TransportStatus.CONNECTED` and the text "Group owner · port
8988" as soon as the P2P group formed, before any client had connected and before any handshake.
`connect()` returned `true` from `WifiP2pManager.ActionListener.onSuccess`, which only means the
invitation was accepted, and the UI then said the connection was established.

**Fix.**

- A group owner now reports `CONNECTING` ("Group formed · waiting for a RESQNET link on port 8988")
  and only reaches `CONNECTED` when `registerPeer()` runs after a successful handshake.
- `connect()` waits, bounded at 45 s, for an authenticated peer link before returning `true`; on
  timeout it sets an explicit error instead of a success.
- Group-owner state and the group-owner address are reset when the group closes and on `stop()`, so
  `currentGroupInfo()` no longer reports a stale group.
- `unregister()` uses the same replacement-safe removal as the Bluetooth transport.

## Defect 4 — the map stayed at world zoom instead of centring on the real fix

**Root cause.** `MapScreens` created the `MapView` at zoom 2.5 (world) and called
`controller.setCenter(first)` inside the `AndroidView` update lambda on *every* recomposition. The
camera was re-centred continuously while the zoom never changed, so the map showed a world view, and
any pan or pinch was undone by the next recomposition.

**Fix.** New `MapCamera` helper: a fix is focused **once** (keyed by latitude/longitude/timestamp),
at zoom 15.0 for the device's own position and 13.0 for a received report; afterwards the camera is
left alone. *Refresh position* and the banner's *Refresh* action call `MapCamera.reset()` so the
position is re-focused on demand. No coordinate is ever invented: with no fix the map stays at the
world view and the existing "no GPS fix" banner explains why.

## New tests

| Test class | Tests | Covers |
| --- | --- | --- |
| `bluetooth.BluetoothPeerFilterTest` | 6 | phone/computer/unknown accepted; audio, peripheral, imaging, wearable, toy and health rejected; major-class mask with service bits; iOS detection and labelling |
| `ui.screens.map.MapCameraTest` | 4 | first fix focused, same fix not re-focused, newer fix re-focuses, reset re-focuses |

Both are plain JVM tests (no Robolectric, no Android runtime).

## What these tests do **not** prove

- No Bluetooth frame was ever sent: the classifier and connection guards are unit-tested, the radio
  path is not.
- No Wi-Fi Direct group was formed.
- No map was rendered; the camera helper is tested, the Compose rendering is not.
- The mesh counters (`Peers / Queued / Sent / Received / Relayed`) were **not** observed changing,
  because nothing ever connected. The user's report of "Peers 0, Queued 13" is consistent with
  defects 1–3: envelopes are persisted correctly, but no transport ever reached a connected state,
  so nothing was ever handed to a peer and nothing was ever acknowledged.

## Handed-over device tests (pending)

Pending because no phone is attached to this workspace. They are listed as steps in
`DEVELOPMENT_STATUS.md` ("Hardware-testing checklist") and summarised in `KNOWN_LIMITATIONS.md`.

## Signing investigation (2026-12-07, 21:30–21:45)

Measured, not assumed. The APK installed on the attached phone (`A142`, serial
`00055342L003063`) was pulled with `adb pull` and both builds were read with
`apksigner verify --print-certs`; the keystore in use was read with `keytool -list -v` and Gradle's
own resolution with `./gradlew :app:signingReport`.

| Artifact | Certificate SHA-256 | SHA-1 |
| --- | --- | --- |
| Installed `base.apk` (installed 15:37, 23,231,164 B) | `538a01eef857b884aa17e7ed9862b3320518fd691bcca9c87aceeeebe4bacb02` | `421122e470488cc199f52fce7c57569d044cbd0f` |
| `~/.android/debug.keystore` (created 19:01 today) | `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` | `2f51b3597cfc327b79b0a9372d21f2c236d383a2` |
| Rebuilt `app-debug.apk` (project key) | `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` | `2f51b3597cfc327b79b0a9372d21f2c236d383a2` |

Cause: `app/build.gradle.kts` declared no `signingConfigs`, so debug builds were signed by AGP's
implicit `~/.android/debug.keystore`. That file was regenerated at 19:01:28 (the certificate's
`Valid from` is exactly that second) and the new key signed every build after it, while the phone
still held the 15:37 build signed by the earlier key.

Verification after the fix:

- `./gradlew :app:signingReport` — `debug` and `debugAndroidTest` both resolve to
  `app/signing/resqnet-debug.keystore`, alias `androiddebugkey`, SHA-256 `F6:FD:27:…:17:62`;
  `release` reports `Config: null` (unsigned, unchanged).
- `apksigner verify -v` on the rebuilt APK — `Verifies`, v2 scheme true, same digest as above.
- `aapt2 dump badging` — `package: name='com.resqnet' versionCode='1' versionName='1.0.0'`, launcher
  `com.resqnet.MainActivity`: the application ID is unchanged.
- `adb install -r` of the rebuilt APK — still
  `INSTALL_FAILED_UPDATE_INCOMPATIBLE … signatures do not match`; `lastUpdateTime` on the device is
  unchanged at 15:37:25, so the attempt modified nothing.

Data check (`adb shell run-as com.resqnet ls -l databases shared_prefs`): `resqnet.db` 262,144 B with
a 1,858,152 B `-wal` last written 21:39, plus `resqnet_database_key.xml` (wrapped key ciphertext) and
`resqnet_identity.xml`. The DB key is wrapped by the non-exportable AndroidKeyStore key
`resqnet_database_key_v1`, which the OS deletes on uninstall, so an uninstall would make that
database permanently unreadable — it is not a recoverable-by-backup situation.

Old key recovery: searched the whole user profile (`.android`, `AppData`, `Temp`, project tree) for
`debug.keystore`/`*.jks`/`*.keystore`. Only the current keystore exists; the previous file was
overwritten in place and no backup copy is present, so the private key is gone.

## Side-by-side development build (2026-12-07, 21:50–22:05)

A `distribution` flavor dimension was added with `prod` (`com.resqnet`, unchanged) and `dev`
(`com.resqnet.dev`, launcher label `RESQNET Dev` from `app/src/dev/res/values/strings.xml`). Both
flavors use the project signing config. No device command was run in this pass: the `com.resqnet`
installation and its database were not touched.

| Check | Command | Result |
| --- | --- | --- |
| Dev build | `./gradlew :app:assembleDevDebug` | BUILD SUCCESSFUL, `app-dev-debug.apk` 22,569,573 B |
| Prod build still unchanged | `./gradlew :app:assembleProdDebug` | BUILD SUCCESSFUL, `package: name='com.resqnet'`, label `RESQNET` |
| Unit tests | `./gradlew :app:testProdDebugUnitTest` | 66 tests, 0 failures, 0 errors |
| Lint (dev) | `./gradlew :app:lintDevDebug` | BUILD SUCCESSFUL, 0 errors, 44 warnings, 1 hint |
| Dev APK identity | `aapt2 dump badging app-dev-debug.apk` | `package: name='com.resqnet.dev' versionCode='1' versionName='1.0.0'`, label `RESQNET Dev`, launcher `com.resqnet.MainActivity` |
| Dev APK signature | `apksigner verify --print-certs` | `Verifies`; SHA-256 `f6fd27b0…7d1762`, SHA-1 `2f51b359…6d383a2` — same certificate as the prod build |
| Prod APK signature | `apksigner verify --print-certs` | same SHA-256/SHA-1; both flavors share the project key |

Not verified: installation of `com.resqnet.dev` on the phone (deliberately not performed), and
dev↔dev mesh traffic on hardware. The protocol carries no package-name dependency — frame format,
protocol version, hop logic, identities, Bluetooth UUIDs, Wi-Fi Direct group and TCP port 8988 are
shared constants, and the package name is used only as the osmdroid user agent — so a protocol
change was not needed and none was made.

### Dev build installed on device (2026-12-08, 19:23)

`adb install app/build/outputs/apk/dev/debug/app-dev-debug.apk` → `Success`. The install succeeded as an
update over an already-present `com.resqnet.dev`, which means the installed and supplied APK signatures
match (a signature mismatch would have returned `INSTALL_FAILED_UPDATE_INCOMPATIBLE`).

| Check | Command | Result |
| --- | --- | --- |
| Dev install | `adb install app/build/outputs/apk/dev/debug/app-dev-debug.apk` | `Success`; `versionName=1.0.0`, `lastUpdateTime=2026-12-08 19:23:13`, `pkgFlags` includes `DEBUGGABLE` |
| Dev identity on device | `aapt2 dump badging` | `package: name='com.resqnet.dev' versionCode='1' versionName='1.0.0'`, label `RESQNET Dev`, launcher `com.resqnet.MainActivity` |
| Existing install untouched | `dumpsys package com.resqnet` | `codePath=/data/app/~~PIBC9S2AyxKrEER7DCNjKQ==/com.resqnet-APOxZMa-hFxgr0ouJTimBA==`, `versionName=1.0.0`, `lastUpdateTime=2026-12-07 15:37:25` — identical before and after |
| Existing database untouched | `run-as com.resqnet ls -l databases` | `resqnet.db` 262,144 B (22:56), `resqnet.db-shm` 32,768 B, `resqnet.db-wal` 1,610,952 B (23:06) — identical before and after |

Not verified: that the app launches and completes first-run setup, and dev↔dev mesh traffic on hardware.
No uninstall, data clear or migration was performed, and the `com.resqnet` database was not opened or
modified by this pass.

## White theme, device detection and Home SOS (2026-12-09)

| Check | Command | Result |
| --- | --- | --- |
| Dev build | `:app:assembleDevDebug` | BUILD SUCCESSFUL |
| Prod build | `:app:assembleProdDebug` | BUILD SUCCESSFUL |
| Unit tests | `:app:testProdDebugUnitTest` | 88 tests, 0 failures, 0 errors (14 test classes) |
| Lint (dev) | `:app:lintDevDebug` | BUILD SUCCESSFUL, 0 errors, 45 warnings, 1 hint |

New tests: `NearbyDeviceDirectoryTest` (17 cases: fresh discovery, TTL expiry, session reset,
handshake verification, disconnect history, cross-transport duplicates, generic-name separation,
rename, changed address, historical records, pruning, unsupported devices, connect targets) and
`ConnectionTimeoutRulesTest` (4 cases guarding the connect/handshake/retry/TTL bounds).

Lint warnings are dependency-version notices plus one Compose `ModifierParameter` hint; none is an
error. The manifest still declares `INTERNET`: it is required for the local TCP socket used inside a
Wi-Fi Direct group, not for any server. No internet API, cloud service or online account is used.

Not verified in this pass: installation and launch on a phone. The test device
(`192.168.1.8:43231`) dropped off adb during the pass and could not be reconnected, so the dev APK
was not installed, the UI was not viewed on a screen, and no radio test was run.

## Repair round 2026-12-09 (emulator, API 33, google_apis x86_64)

The dev APK was installed and driven on an Android 13 emulator with `adb` input and screen dumps.
Radio hardware is virtual there, so only the transport lifecycle, the UI and the database paths were
exercised.

Verified on the emulator:

- fresh install, onboarding, profile creation, PIN, Home screen;
- Chats tab with zero conversations renders the empty state;
- broadcast conversation opens, a message is queued and shown as "Queued", list row shows
  "2 queued"; the chat opens again from the conversation list;
- rotation (portrait to landscape and back) keeps the conversation and the message list, no crash;
- Devices screen renders the five sections; "Scan now" with a stopped engine reported failure after
  the fix instead of a false "Scanning" banner;
- Bluetooth and Wi-Fi Direct screens render; the Bluetooth RFCOMM listening socket is created
  (`bt_btif_sock_rfcomm: Adding listening socket service_name: RESQNET`);
- SOS: confirmation dialog with a required category, alert saved with id
  `sos-57b208c988164bb6ac9e3977`, state `New`, delivery "Pending in the outbox", the emulator GPS fix
  attached (39.2373, -123.1500); Cancel SOS removed the active card and queued the cancellation
  (outbox 3 to 4);
- the Wi-Fi P2P broadcast denial from before the fix is gone from logcat (0 occurrences after).

Not verified: anything that needs two real radios - discovery of another phone, handshake, message
relay, acknowledgement, duplicate suppression over the air, stale-device expiry in a real room. No
phone was attached during this round (`adb devices` empty), so the two-phone guide is still the
remaining step.

Automated checks after the fixes: `:app:assembleDevDebug`, `:app:assembleProdDebug` and
`:app:testProdDebugUnitTest` BUILD SUCCESSFUL, 97 tests / 0 failures / 0 errors in 15 result files;
`:app:lintDevDebug` 0 errors, 45 warnings, 1 hint.

## 10 December 2026 — four-destination build

Android 13 emulator (`resqnet-a33`), dev APK installed over the previous build, existing database
kept (an old cancelled SOS and two failed messages were still listed).

Verified by driving the UI and reading the screen tree and screenshots:

- bottom bar shows exactly Home, Nearby, Chat, SOS; the old Rescue and Settings tabs are gone;
- Home no longer shows the eight action tiles; the header has notification, settings and profile
  icons; the red SOS button, mesh pill, queue count, recent alerts and nearby list remain;
- Nearby shows a Bluetooth card (status "Ready · 0 link(s)", pairing/discoverable note, "Make this
  phone discoverable · 5 min") and a Wi-Fi Direct card (status, group line, "Search again"), then
  "Connected now" and "Discovered nearby";
- "Make this phone discoverable" opens `com.android.settings/.bluetooth.RequestPermissionActivity`
  ("RESQNET Dev wants to make your phone visible ... for 300 seconds"); "Allow" returns to the app
  with "This phone is discoverable for 5 minutes.";
- Chat tab opens the conversation list with no back arrow; the broadcast conversation opens with
  history ("hello mesh", "second message"), a new message "simplify" is stored and shown as
  "Queued", and the list row shows "1 queued / 2 failed";
- rotating the phone while the chat is open keeps the conversation on screen; `logcat -b crash` is
  empty;
- SOS tab opens the full SOS screen with no back arrow (category grid, details, GPS switch,
  cancellation notice from the earlier round);
- 0 "Exported Denial" lines in logcat after the round.

Automated checks after these changes: `:app:assembleDevDebug`, `:app:assembleProdDebug`,
`:app:testProdDebugUnitTest` and `:app:lintDevDebug` BUILD SUCCESSFUL; 0 lint errors.

Not verified: two phones. `adb devices` showed only the emulator; the user's phone appeared once as
`offline` during this session and disconnected before any command could run. Discovery of a second
phone, handshake, delivery, acknowledgement, retry after reconnection, duplicate suppression over
the air and SOS delivery to another phone remain unverified.

## 11 December 2026 — physical phone, radio state machines

Device: OnePlus A142, Android 16 (SDK 36), connected over wireless adb. `com.resqnet.dev` was
installed with `install -r` (existing data kept).

What was checked on the phone:
- Home renders real state with no internet assumption: "Searching", "Queue empty", "0" peers,
  Bluetooth "Ready", Wi-Fi Direct "Ready", empty SOS list, "No RESQNET device connected".
- Nearby opens with both radio cards, the paired list ("iPhone — iOS device · RESQNET needs Android
  on both phones", "OnePlus Buds 4") and the discoverable note. The paired iPhone and the earbuds are
  not offered as RESQNET peers.
- The discoverable dialog opened the Android system prompt ("RESQNET Dev wants to make your phone
  visible to other Bluetooth devices for 300 seconds"); Allow was accepted and the scan started.
- `dumpsys wifi` on the phone reports `Connection state: STA=true, P2P=false` with
  `numPersistentGroup=2`, and the framework history shows repeated DISCOVER_PEERS attempts in the
  P2pDisabledState. This is the state that produced "Wi-Fi Direct is busy": the transport had no
  record of what the framework was doing.
- `logcat -b crash` was empty after launch of the new build; the app process stayed alive.

Automated checks: `:app:assembleDevDebug`, `:app:assembleProdDebug`, `:app:testProdDebugUnitTest`
and `:app:lintDevDebug` all BUILD SUCCESSFUL. Unit tests: 97 tests, 0 failures, 0 errors, 0 skipped.
Lint dev: 0 errors, 45 warnings, 1 hint. Dev APK `com.resqnet.dev`, prod APK `com.resqnet`, both
signed with the same debug certificate (SHA-256
f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762) and minSdk 24.

Not verified: the app UI on the phone was not viewed after install, because the device was in use and
locked. Two-phone discovery, pairing, RFCOMM link, Wi-Fi Direct group, message delivery, ACK and
relay remain unverified — only one phone was attached.

## 11 December 2026 — online/offline round

Code review result: the project has no online transport (no HTTP, WebSocket, push or cloud
dependency, and no server address anywhere in the sources). No backend was invented; the required
infrastructure and the open decision are in `ONLINE_BACKEND.md`.

Automated tests added:
- `RoutePlannerTest` (6 tests): linked peer produces local delivery; advertised but unvalidated
  internet is not usable; validated internet without a backend stays mesh-only; permission denied,
  adapter off and error are not ready; an unsupported radio is never ready; queued count is
  reported while a radio still searches.
- `MessageRouterTest` (2 new tests): a repeated data envelope is acknowledged again; ACKs, foreign
  envelopes and first copies are never re-acknowledged.

Build and static checks (11 December 2026, 19:10):
- `:app:assembleDevDebug`, `:app:assembleProdDebug`, `:app:testProdDebugUnitTest` and
  `:app:lintDevDebug` — BUILD SUCCESSFUL, exit code 0.
- Unit tests: **105 tests, 0 failures, 0 errors, 0 skipped** (97 before this round, 8 new).
- Lint dev: **0 errors**, 47 warnings, 1 hint.
- Dev APK `com.resqnet.dev` and prod APK `com.resqnet`, versionName 1.0.0, versionCode 1,
  targetSdk 36, both signed with the same debug certificate SHA-256
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762`:
  - dev SHA-256 `7e32cc3a09abf935216aff6c88f2dd7f893a5f915d7872271b87a7d39a8dba57`
  - prod SHA-256 `643ad5aa3815dbb17b0461c0de70b97418271369ecd11e22dc5b3941262c33a1`

Physical testing: no Android phone was attached during this round (`adb devices` returned an empty
list before and after the build), so no install, no UI check and no radio test could be done. All
two-phone scenarios (A to F in the request) are NOT VERIFIED. Home, the "Delivery path" row and the
new internet wording were not viewed on a screen.

## 11 December 2026 — Option A pass (fully offline, no backend)

Scope: the owner selected Option A, so this pass removes the last internet-dependent wording from
Home and makes the delivery-path text independent of internet. No transport, database, crypto or
signing code was changed.

Changed tests:
- `RoutePlannerTest` (8 tests, 2 new): internet availability never changes `meshReady`, `canDeliverNow`
  or the summary; a switched-off radio is named in the delivery path. The old expectation "No
  transport available" now reads "No radio available · check Bluetooth and Wi-Fi Direct".

Build and static checks (11 December 2026):
- `:app:assembleDevDebug :app:assembleProdDebug :app:testProdDebugUnitTest :app:lintDevDebug` —
  BUILD SUCCESSFUL in 3m 40s, exit code 0.
- Unit tests: **107 tests, 0 failures, 0 errors, 0 skipped** (105 before, 2 new).
- Lint dev: **0 errors**, 45 warnings, 1 hint.
- APK identity (checked with `aapt2` and `apksigner`): dev `com.resqnet.dev`, prod `com.resqnet`,
  versionCode 1, versionName 1.0.0, minSdk 24, targetSdk 36, same signing certificate SHA-256
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762`.
  - dev SHA-256 `2fc9a88facc211a4c976826b91ba0be5d34aa27c79d5fa5c5fdd3a5f55fc805f` (23,075,688 bytes)
  - prod SHA-256 `9f253e7f2d0f07010093f3a1d081f9900a57ed24ece81d313dcf75c6e99561dc` (23,075,680 bytes)

Physical testing: `adb devices -l` returned an empty list before and after the build, so nothing was
installed and no screen was viewed. Home, the new mesh banner and the "Last activity" row are NOT
VIEWED. Two-phone scenarios A to J and the A→B→C relay remain NOT VERIFIED.

## 13 December 2026 — device-report pass (discovery, Wi-Fi Direct, status)

Scope: the owner tested the 11 December dev APK on one phone and reported four defects. Each was
traced in code; none was hidden with a UI-only change.

Reported symptoms and root causes found in the code:

1. **Bluetooth said "Scan finished · 2 device(s) found" while Nearby said "0 found".**
   Two causes. (a) `NearbyDeviceRegistry` shares one plain `LinkedHashMap` between the scan
   collector, the peer collector, the prune timer and the UI `snapshot()`, without a lock. A
   concurrent modification could throw inside a collector, end it, and leave the Nearby list empty
   for the rest of the session while Bluetooth kept reporting devices. (b) An empty scan result was
   ignored (`if (devices.isEmpty()) return`), so a cleared list could keep stale rows.
   Fixed: every registry access now holds one lock, a failed update is logged instead of ending the
   pipeline, and an empty list is published like any other result. Unit tests cannot reproduce a real
   radio scan; the lock removes the race.
2. **Unsupported devices in the paired list (iPhone, earbuds).** The bonded list was built with the
   same converter as scan results, but nothing removed devices that can never run RESQNET. Many
   earbuds report Bluetooth major class MISC (0), so the class test alone did not catch them.
   Fixed: `BluetoothPeerFilter` also rejects accessory names when the class says nothing useful, and
   the paired list keeps only RESQNET candidates. Scan results keep every device found, marked
   "not connectable", so the count in the Bluetooth status and the Nearby list now agree by
   construction.
3. **Nearby kept showing "Searching" after the scan finished.** `computeMode` returned `SEARCHING`
   for every state that was not "connected" or "all radios off", so the label never changed.
   Fixed: a new `MeshModeRules` returns `SEARCHING` only while a radio is really scanning or
   connecting; the new `MeshMode.READY` covers "radios ready, no peer". The Nearby pill now shows
   "Searching…" only while a scan runs and "Scan finished · N found" afterwards.
4. **Wi-Fi Direct showed "BUSY or unavailable", status Error.** A switched-off Wi-Fi radio gives the
   framework's generic failure, which was reported as "busy". `beginDiscovery` also called
   `stopPeerDiscovery` immediately before `discoverPeers`; that asynchronous stop is what returns
   BUSY. Fixed: the Wi-Fi radio state is checked first and produces "Wi-Fi required for Wi-Fi
   Direct"; the search is requested before any stop; a BUSY search is retried once after the stop has
   settled. `WIFI_STATE_CHANGED_ACTION` is now received, so turning Wi-Fi on recovers the channel
   without a restart, and turning it off closes links and names the real state.

Home banner: `MESH READY` with zero peers is gone. `HomeMeshStatus` builds the line from measured
state only, for example "NO PEERS CONNECTED · Bluetooth: ready · Wi-Fi Direct: error. Open Nearby
devices and press Scan now. No internet is needed."

Automated checks (13 December 2026):
- `:app:assembleDevDebug :app:assembleProdDebug :app:testProdDebugUnitTest :app:lintDevDebug` —
  BUILD SUCCESSFUL, exit code 0.
- Unit tests: **126 tests, 0 failures, 0 errors, 0 skipped** (107 before; the 19 new tests cover
  Wi-Fi Direct reasons, the mesh mode rule, the Home banner and accessory filtering).
- Lint dev: **0 errors**, 45 warnings, 1 hint.
- APK identity: dev `com.resqnet.dev`, prod `com.resqnet`, versionCode 1, versionName 1.0.0,
  minSdk 24, targetSdk 36, signing certificate SHA-256
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` (checked with `apksigner`).
  - dev `app/build/outputs/apk/dev/debug/app-dev-debug.apk`, 23,075,688 bytes,
    SHA-256 `3d93c407bb14eb01ce75e853c32dd906b108607b211c0ba518815b8dc1e6c884`
  - prod `app/build/outputs/apk/prod/debug/app-prod-debug.apk`, 23,075,680 bytes,
    SHA-256 `fccf3a3163ac928d0239afd67e027d9921a539c6c92e9d3d3db267d52ae73d0f`

Physical testing: `adb devices -l` listed one transport that stayed `offline`, so no APK was
installed and no screen was viewed. Bluetooth pairing/discovery, the nearby list, the Wi-Fi Direct
group and all message, ACK, restart and relay scenarios are NOT VERIFIED on real radios.

## Stage 1 location map — automated results, 13 December 2026

- Build: `./gradlew :app:assembleDevDebug :app:assembleProdDebug :app:testProdDebugUnitTest
  :app:lintDevDebug` → BUILD SUCCESSFUL, exit code 0.
- Unit tests: **155 tests, 0 failures, 0 errors, 0 skipped** (126 before; 29 new tests cover the
  Haversine distance, bearings, invalid coordinates, accuracy bands, stale detection, distance text
  and the location route arguments).
- Lint dev: **0 errors**, 48 warnings.
- APKs (both signed with the unchanged debug certificate, SHA-256
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762`):
  - dev `app/build/outputs/apk/dev/debug/app-dev-debug.apk`, 23,075,688 bytes,
    SHA-256 `9cba026026951b16495dfd7af31c10b45bbcb919b225d7fb09f267d6f6a8687a`
  - prod `app/build/outputs/apk/prod/debug/app-prod-debug.apk`, 23,184,863 bytes,
    SHA-256 `0d7fc583a34312ed01e49e1dc7b788c7dda3310b19d5bef6cb04d08189bed8cc`

Physical testing: `adb devices -l` listed **no device**. No APK was installed, no map was opened and
no location message was sent. The new map screen, distance display and SOS actions are NOT VERIFIED
on a real device.

## Stage 1 accuracy fixes and Stage 2 offline maps — automated results, 13 December 2026

- Build: `./gradlew :app:assembleDevDebug :app:assembleProdDebug :app:testDevDebugUnitTest
  :app:testProdDebugUnitTest :app:lintDevDebug :app:lintProdDebug` → BUILD SUCCESSFUL, exit code 0.
- Unit tests: **187 tests, 0 failures, 0 errors** in both flavours (155 before; 32 new or changed
  tests cover the 10 m/30 m accuracy bands, the four freshness categories, full-precision distance,
  combined GPS uncertainty, bearing reliability, mesh coordinate validation, and the map pack tile
  maths, limits and MBTiles row order).
- Lint: dev **0 errors, 51 warnings**; prod **0 errors, 51 warnings**. The new warnings are the
  deprecated osmdroid `Polygon.setStrokeColor/setStrokeWidth/setFillColor` setters (the replacement
  `outlinePaint`/`fillPaint` accessors are used for colour where possible) and unused-parameter
  hints in new composables. No warning was suppressed.
- APKs, signed with the unchanged certificate
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762`:
  - dev `app/build/outputs/apk/dev/debug/app-dev-debug.apk`, 23,438,931 bytes,
    SHA-256 `4d9f719ad49f45a9363378f5b093188e98b927f22b5706da548027b6e81796a9`
  - prod `app/build/outputs/apk/prod/debug/app-prod-debug.apk`, 23,438,955 bytes,
    SHA-256 `d62bca4bf8015d985ff00d4063ad8143d1a2b8ad5862f34950590ff0aa7af0af`
- Room schema `app/schemas/com.resqnet.data.database.ResqNetDatabase/3.json` was generated. The
  `1 → 2` and `2 → 3` migrations are defined; neither has been executed on a device in this round.

Physical testing: `adb devices -l` listed **no device**. No APK was installed. The following are
**NOT VERIFIED**: downloading a real map area, opening it with mobile data and Wi-Fi off, panning
outside the pack, importing and exporting a pack, live location sharing over Bluetooth or Wi-Fi
Direct, and the new accuracy/freshness/uncertainty wording on screen.

## 13 December 2026 — Stage 2 compliance and integration audit

Checks run in this round: `:app:testDevDebugUnitTest`, `:app:testProdDebugUnitTest`,
`:app:assembleDevDebug`, `:app:assembleDevDebugAndroidTest`, `:app:assembleProdDebug`,
`:app:lintDevDebug`, `:app:lintProdDebug`. All succeeded, exit 0. Unit tests: 204, 0 failures, both
flavours. Lint: 0 errors, 51 warnings per flavour. The instrumented test APK compiles; it did **not**
run, because `adb devices -l` listed no device.

### Map provider compliance

- The downloader previously fetched bulk tiles from `https://tile.openstreetmap.org`. That is now
  removed. The hard-coded URL constant is gone from `MapPackEntity`.
- `MapProviders` is the only place a tile URL can come from. It reads
  `OFFLINE_TILE_PROVIDER_NAME`, `OFFLINE_TILE_URL_TEMPLATE`, `OFFLINE_TILE_ATTRIBUTION` and
  `OFFLINE_TILE_LICENCE` from `BuildConfig`. All four are empty in this build, so
  `MapProviders.downloadSource` is null.
- `MapProviders.isPermitted` rejects any URL that is not `https`, does not contain `{z}`, `{x}` and
  `{y}`, or contains `openstreetmap.org`, `openstreetmap.fr` or `osm.org`. A configured OSM
  community host is therefore rejected in code, not only by documentation.
- `MapPackDownloader.run` returns before any socket is opened when no source is configured, and sets
  the pack to FAILED with `MapProviders.DOWNLOAD_DISABLED_MESSAGE`.
- The Offline Maps screen shows that message, labels the button "Download unavailable" and disables
  it. Import of an authorised MBTiles file is the supported path and is unchanged.
- Attribution and licence are shown on the Offline Maps screen and on the situation map:
  "© OpenStreetMap contributors · Open Database License (ODbL) 1.0". Each written pack now stores an
  `attribution` and a `license` metadata row.

### Live location integration

- The sender path is unchanged in transport: `LiveLocationSharer` calls
  `MeshNetworkManager.sendChat(...)` with `liveLocation = true` and an increasing
  `locationSequence`.
- The receive path was **not** complete before this round: a live update was stored as a chat
  message, so no map marker moved. It is now handled in `storeIncomingChat`: coordinates pass
  `IncomingLocationRules.sanitize`, then `LiveLocationTracker.accept` keeps one fix per sender id.
- Duplicate and older updates are rejected by `LiveLocationRules.shouldAccept` (lower sequence, or
  equal sequence with an older send time).
- `MapViewModel` merges the tracker into the map markers with a stable `live-<deviceId>` id, so an
  update moves the same marker instead of adding a new one.
- A device with no update for 2 minutes is labelled "no recent update"; its marker is removed after
  10 minutes.
- Live updates no longer create chat rows or notifications.
- Not verified on hardware: two devices sending and receiving real live updates over Bluetooth or
  Wi-Fi Direct.

### Database migration 2 → 3

- `ResqNetMigrationTest` now has `migrate2To3_createsMapPackTableAndKeepsUserData` (v2 data survives,
  `map_packs` is empty, a row inserts with every column) and
  `migratedFileFromVersionOneReachesVersionThreeWithRoom` (v1 file migrates through both steps and
  Room reads and writes the new table).
- These are instrumented tests. They compile, but they did **not** run: no device was attached.

### Offline rendering

- New `OfflinePackProviderTest` (instrumented, compiles, not run) builds a real pack with
  `MapPackArchive`, opens it with `OfflineTileProvider`, and reads the exact tile through
  `MBTilesFileArchive`. It also checks a missing tile, an out-of-range zoom, a corrupt file, an empty
  file, and the stored bounds.
- All of this remains **NOT VERIFIED** until it runs on a device.

## Stage 2 verification run (13 December 2026, Android emulator)

Environment: Android SDK 33 emulator `resqnet-a33` (x86_64), `compileSdk` 36, JDK 21. No physical
phone was attached. A simulated device proves the code paths and the database; it proves nothing
about Bluetooth, Wi-Fi Direct, GPS or battery use on a real phone.

### Instrumented tests: `:app:connectedDevDebugAndroidTest`

Result: **23 tests, 23 passed, 0 failed, 0 skipped** (31.4 s of test time). Report:
`app/build/outputs/androidTest-results/connected/debug/flavors/dev/`.

| Test | Result |
|------|--------|
| `migrate2To3_createsMapPackTableAndKeepsUserData` | Passed |
| `migratedFileFromVersionOneReachesVersionThreeWithRoom` | Passed |
| `migrate1To2_keepsMessagesAlertsDeliveryRecordsAndOutbox` | Passed |
| `migratedFile_staysReadableThroughRoomWithoutDestructiveFallback` | Passed |
| `plaintextDatabaseIsEncryptedAndStaysReadableThroughRoom` | Passed (schema now 3) |
| `encryptedFileCannotBeReadWithAnotherKey` | Passed |
| `interruptedMigrationRestoresThePlaintextDatabase` | Passed |
| `databaseKeyIsStableAndStoredOnlyAsCiphertext` | Passed |
| `offlineProviderOpensThePackAndArchiveReturnsTheTile` | Passed |
| `missingTileReturnsNothing` | Passed |
| `onlyTheStoredZoomLevelsReturnTiles` | Passed |
| `corruptedFileIsRejectedAndNotOpened` | Passed |
| `fileWithNoTilesIsRejected` | Passed |
| `metadataBoundsDescribeTheDownloadedArea` | Passed |
| `importedPackIsCopiedVerifiedRegisteredAndOpens` | Passed |
| `theSamePackIsNotImportedTwice` | Passed |
| `aCorruptFileIsRefusedAndLeavesNoRecordOrFile` | Passed |
| `aFileWithTheWrongExtensionIsRefused` | Passed |
| `deleteRemovesTheFileAndTheRecord` | Passed |
| `conversationFlowIsOrderedOldestFirst`, `sosAlertSurvivesStatusAndAssignmentUpdates`, `expiredBroadcastsAreRemovedByPrune`, `seenEnvelopeCacheSuppressesDuplicatesAcrossReads` | Passed |

What the run proves:
- The 2 → 3 migration keeps every row and adds `map_packs`. Room reads the migrated file, so no
  destructive fallback happened. The 1 → 3 path does both steps in order.
- SQLCipher still encrypts the file, the key still comes from the Keystore, and a wrong key cannot
  read it. The encrypted file now reports schema version 3 (the old test expected 2 and was updated
  for the additive migration).
- osmdroid `OfflineTileProvider` opens a pack that this app wrote, `MBTilesFileArchive` returns the
  exact tile bytes, a missing tile returns nothing, and the stored bounds and zoom range are read
  from metadata.
- Import works from a document URI: validation, copy, verification, registration and opening.

### Two defects found by this run, and fixed

1. **A damaged pack file could reach osmdroid.** `OfflineMapTiles.provider` only checked that a file
   existed, and `OfflineTileProvider` accepts any file without an error. The test showed a corrupt
   file still produced a provider. Now every file must pass `MapPackArchive.hasSqliteHeader`, and
   with no readable pack the provider is null, so the screen shows the no-data message.
2. **A stale assertion hid the schema change.** `DatabaseEncryptionTest` expected version 2. It now
   expects 3.

### Zoom limits: measured osmdroid behaviour

`OfflineTileProvider` takes its zoom limits from the tile source name, not from the file: it reports
0 to `TileSystem.getMaximumZoomLevel()` (29). The pack's own range (for example 10 to 10) comes from
its metadata and is what the app shows and uses for the coverage check. Tiles above the stored level
are not invented; osmdroid may scale a stored tile, which is normal map behaviour.

### New automated tests added in this round

- `LiveLocationTrackerTest` (10 tests): one marker per sender, an update moves the same marker, older
  sequence and duplicate rejected, invalid coordinates rejected, two devices kept apart, expiry after
  10 minutes, stale after 2 minutes, remove and clear.
- `LiveShareRulesTest` (5 tests): sharing needs the switch and the consent; first fix sent; small
  move inside the minute not sent; big move sent; update sent again after one minute. The rules were
  moved to `LiveShareRules` so the send and stop decisions are testable without Android.
- `ChatLocationPayloadTest`: two new tests prove `liveLocation` and `locationSequence` survive the
  encrypted payload codec, and that a payload from an older peer decodes with sharing off and no
  sequence.
- `MapPackImportTest` (5 instrumented tests), described above.

### Unit tests

`:app:testDevDebugUnitTest` and `:app:testProdDebugUnitTest`: **221 tests each, 0 failures, 0 errors,
0 skipped** (was 204 before this round).

### Build, lint, APKs

`assembleDevDebug`, `assembleProdDebug`, `lintDevDebug`, `lintProdDebug`: BUILD SUCCESSFUL, exit 0.
Lint: 0 errors, 51 warnings, 1 hint per flavour (same warnings as before; they are dependency and
API-level notices, not new code defects).

| Build | Path | Size | SHA-256 |
|-------|------|------|---------|
| Dev | `app/build/outputs/apk/dev/debug/app-dev-debug.apk` | 23,684,374 B | `1de009cfe964fb17f35ce208a52dfe0878b892c60b0395636293ab20b219d43c` |
| Prod | `app/build/outputs/apk/prod/debug/app-prod-debug.apk` | 23,606,716 B | `8d2e69811651c1275a80742c4a82a6d88c710d8aeb04f3dfbd4af7edae7ea64e` |
| Dev test | `app/build/outputs/apk/androidTest/dev/debug/app-dev-debug-androidTest.apk` | 1,131,621 B | `4f1a7930108c0b63b5ef409f93a68a9cfc7ad9fd9ceb6249de265251a9ae4f73` |

Signing certificate for all three files:
`f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762`
(DN `C=US, O=Android, CN=Android Debug`). Unchanged from the earlier builds.

### Still NOT VERIFIED

- Any real phone: installation, permissions, Bluetooth pairing, Wi-Fi Direct, GPS fix, SOS over the
  radio, two-device live location, stale and drop behaviour in real time.
- The Offline Maps screen and map screen were not viewed on a device. The import and map screens
  were read in code only.
- An interrupted import (process death during the copy) was not tested.
- Whether osmdroid draws pack tiles on a real screen with all radios off: the tile bytes are proven
  readable, the rendered picture was not seen.
