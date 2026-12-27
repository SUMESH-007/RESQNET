# RESQNET — FINAL AUDIT REPORT

Date: 18 December 2026 (first version: 14 December 2026)
App version: 1.0.0 (versionCode 1)
Packages: `com.resqnet` (prod), `com.resqnet.dev` (dev)

## Status of the physical-device work

**I could not test on your two phones.** No phone was connected to this computer during this work
(`adb devices` was empty), and the Logcat files from Phone 1 and Phone 2 were not supplied. Every
physical-device and two-phone item below is therefore **NOT TESTED**. Emulator results are labelled
as emulator results and are never counted as phone results.

Because no Logcat was available, the Chat crash was **not reproduced**. I did not guess a cause. I
found and fixed a defect in the same code path that *does* crash an app on a phone whose user chose
"Approximate" location, and I made the app record the next crash on the phone itself so the exact
exception, file and line can be read without a cable.

---

## A. Chat crash on Phone 1

| Item | Value |
|---|---|
| Status | **NOT TESTED** on a phone. Analysed in code; one crash path found and fixed. |

**What I inspected:** `ChatScreens.kt`, `ChatViewModels.kt`, `ChatConversationRules.kt`,
`ResqRoot.kt` (route and arguments), `Routes.kt`, `MessageRepository.kt`, `MessageDaos.kt`,
`ContentProtection.kt`, `LocationProvider.kt`, `ResqComponents.kt`.

**What is already safe in that code** (verified by reading, and covered by unit tests):
- A missing or malformed `peerId` argument falls back to the broadcast channel instead of an
  unmatched route (`ChatConversationRules.peerKey`, default value on the nav argument).
- A database read failure becomes a red banner, not an exception (`catch` on the message flow).
- A duplicate or vanished list item cannot break the auto-scroll (`runCatching` around
  `animateScrollToItem`).
- Message ids are the primary key, so the lazy-list keys are unique.
- A message whose decryption fails shows `[encrypted message unavailable on this device]`.

**Root cause found (a real crash, phone-dependent):** `LocationProvider.currentLocation()` asked the
**GPS provider** whenever GPS was enabled, even when the app held only the **approximate** location
permission. Android answers a GPS request made with only `ACCESS_COARSE_LOCATION` with a
`SecurityException`. The call ran inside `viewModelScope.launch { }` from `ChatViewModel.init`, so the
exception escaped the coroutine and killed the app. That is exactly a defect that hits one phone and
not the other: Phone 2 has "Precise" location, Phone 1 has "Approximate". The same call is made from
the map screen, the location screen and the "send location" button, which matches your report that
location and map also misbehave on Phone 1.

The same code also had a second, independent defect: the `timeoutMs` parameter was **never used**.
A phone indoors with no fix left the call waiting forever, so the screen stayed in "Locating…" and
the send button stayed disabled — a frozen screen.

**Fix:**
- `LocationRequestRules` (new): pure rules. GPS is requested only with the precise permission;
  with approximate only, the network provider is used, or no request is made at all. Timeouts are
  clamped to 1–15 s.
- `LocationProvider` rewritten: bounded by `withTimeoutOrNull`, every platform call is guarded, no
  function throws, and cached fixes are read per provider so one denied provider does not hide the
  other.
- `ChatViewModel`: the last-known read moved off the main thread; every location call is bounded and
  guarded; a missing fix now explains the real reason (`unavailableReason()`).
- Crash evidence: `CrashReporter` writes the full stack trace of any uncaught exception to
  `Android/data/<package>/files/diagnostics/last-crash.txt`, and passes the crash on to Android as
  before. Settings → **Diagnostics** shows whether a crash was recorded, with a "Copy crash report"
  button.

**Files changed:** `location/LocationRequestRules.kt` (new), `location/LocationProvider.kt`,
`ui/screens/chat/ChatViewModels.kt`, `core/CrashReporter.kt` (new), `ResqNetApp.kt`,
`ui/screens/settings/SettingsScreens.kt`, `test/.../LocationRequestRulesTest.kt` (new).

**Verified on the emulator (API 33, `resqnet-test`):** with GPS enabled and **only the approximate
location permission granted** (the configuration that used to throw), the chat screen opened with no
`FATAL EXCEPTION` in `AndroidRuntime`, the send-location button returned an explicit red banner, and
the app process stayed alive. Before the fix this call asked the GPS provider with the approximate
permission only.

**Remaining limitation:** without the Phone 1 stack trace I cannot prove this is the exact crash you
saw. Open Settings → Diagnostics on Phone 1 after a crash, copy the report, and send it. The report
names the class and line.

---

## B. Location and map

| Item | Value |
|---|---|
| Status | **PARTIAL** — code defects found and fixed; verified on emulator; not on a phone. |

**Root causes found:**

1. **The map could not render on a phone with no map pack.** The screen started in list mode only
   when *both* "offline" and "no map data" were true, and the map drew a world-level view with no
   tiles otherwise. With no pack the user saw an empty grey grid, not a map. This is the state of
   Phone 1 unless map packs were downloaded on it.
2. **A raw, unzoomed map.** The view was created at zoom 2.5 centred on 10°,0° and only moved when a
   new fix arrived; with no fix the camera never left the world view.
3. **The map depended on a public tile server.** `setUseDataConnection(!offline && !hasMapData)`
   downloaded OpenStreetMap tiles over the internet whenever the phone was online, which the
   offline-only rule forbids and which cannot work in the field.
4. **A possible crash when switching map/coordinates.** One `MapView` instance was created outside
   the `AndroidView` and detached on dispose, then attached again — Android throws
   `IllegalStateException: The specified child already has a parent` for that.
5. **A lone coordinate could be placed at 0.0.** The chat location card built a target with
   `latitude ?: 0.0`, which is a real point in the Gulf of Guinea — a fabricated position.

**Fix:**
- A tile map is shown only when a complete map pack is installed. Without a pack the coordinate map
  is the map: your position, every received report with latitude, longitude, accuracy, fix time and
  distance, plus a clear "map data is unavailable" banner with a link to Offline maps.
- `setUseDataConnection(false)` everywhere: no tile request ever leaves the phone.
- One fresh `MapView` per entry, released with `onPause()`/`onDetach()` in `onRelease`.
- A shared location message with only one coordinate renders no marker and no distance.
- The location detail screen opens on the coordinate view when no pack is installed.

6. **The map screen drew its rows under the banner.** A fixed 96 dp top padding was smaller than
   the header plus a multi-line banner, so "Coordinates work with no connection…" printed on top of
   the warning text. The list now starts below the measured header.
7. **Two duplicate empty-state texts** on the map screen, and a green "Locating…" pill that read as
   success. The duplicate is gone and the pill is amber while a fix is being read.
8. **The location card ran under the gesture bar.** The scroll column now has
   `navigationBarsPadding()`.

**Verified on the emulator (API 33, `resqnet-test`):**
- with no map packs the map screen shows the coordinate view and a readable
  "map data unavailable" banner; no blank tile grid and no text overlap (screenshots checked);
- a real fix (`adb emu geo fix 77.5946 12.9716`) sent as a location message produced
  `12.971600, 77.594598 · ±5 m · Fresh · less than 1 m away · Queued`, and the same message later
  read `Very old` with the exact fix age — freshness is honest;
- tapping that message opens the location screen in coordinate mode, with the coordinates, accuracy,
  fix time, distance and the explanation, and its last line sits above the gesture bar;
- with approximate-only permission and no fix, the send button returns a red banner that names the
  cause instead of hanging.

**Not verified:** a real map pack on a real phone, GPS accuracy outdoors, sender/receiver rendering
between two phones.

**Remaining limitation:** the app does not ship map tiles. Street-level maps need a pack the user
imports or downloads (provider and licence are deliberately unset in `build.gradle.kts`).

---

## C. Crash evidence from both phones

**NOT TESTED** — no phone connected. Use this on Phone 1 and Phone 2:

```bash
adb logcat -d -s AndroidRuntime:E > chat-crash.txt
```

or, with no cable: open Settings → Diagnostics → *Copy crash report*.

---

## D. Bluetooth and Wi-Fi Direct

**NOT TESTED** on phones. The internal logic is covered by unit tests
(`BluetoothPeerFilterTest`, `WifiDirectRulesTest`, `ConnectionTimeoutRulesTest`) and 23 instrumentation
tests pass on the emulator. The emulator has no Bluetooth or Wi-Fi Direct radio, so two-phone
discovery, connection, group owner negotiation, reconnect and background behaviour are unverified.

---

## E. Text messaging and mesh

**PARTIAL.** Unit tests cover envelope creation, duplicate suppression, TTL/hop rules, routing,
cancellation and encryption (309 unit tests, all passing). A text message and a location message were
sent from the emulator to the local outbox and appeared with the correct status. **NOT TESTED:**
bidirectional delivery between two real phones, acknowledgement, retry after restart.

**Defect found and fixed in the second pass (15 December 2026):** `PeerLink.send()` and
`PeerLink.sendVoice()` took the next session counter (sealed the frame) inside the session lock, but
wrote the frame to the socket after the lock was released. Two threads sending at the same moment
(for example a voice frame and a mesh data frame) could seal counter n+1 first and put it on the
wire before counter n. The receiver rejects a frame whose counter is not greater than the last one it
saw, and for a data frame `readLoop()` then closes the whole link with "Rejected replayed or
authenticated frame". This could drop a working Bluetooth or Wi-Fi Direct link when voice and text
were used together. **Fix:** one `sendLock` in `PeerLink` now covers both the seal and the write, so
counters always reach the wire in order. **Verified:** compiles; no unit test covers `PeerLink`
because it needs the Android Keystore identity. **NOT TESTED** on a phone.

---

## F. SOS system

**NOT TESTED** on phones. Code paths unchanged in this round. Existing unit tests pass. SOS delivery
is still labelled from the delivery state only ("Pending in the outbox", "Sent · awaiting
acknowledgement", "Delivered · acknowledged"), never optimistically.

---

## G. Live location

**NOT TESTED** on phones. Rules and tracker have unit tests. The map now draws one marker per sender
id, and expired fixes are filtered out.

---

## H. Walkie-talkie

**PARTIAL (UI only).** Built in the previous round with a 16 kHz mono IMA ADPCM codec (20 ms
frames), PTT floor control, one hop, no storage. The screen and permissions were verified on the
emulator. **Audio was never heard on a second phone.** ADPCM is not Opus; quality and latency are
unmeasured.

Two defects found and fixed in the second pass (15 December 2026):
- Each captured 20 ms frame started its own coroutine on `Dispatchers.IO`. Two frames could reach
the link out of order, and the receiver drops every frame with a lower sequence number, so audio
could stutter. The sends now run on one dedicated sender thread, in capture order.
- After a microphone error the `AudioRecord` was not released, and the engine still reported
"capturing", so the next press of PTT did not reopen the microphone. Also, a failed capture start
left the playback `AudioTrack` running. **Fix:** the capture loop now always releases the recorder
when it ends; `stop()` is safe when called from the capture thread; the session manager stops
playback when capture fails or reports an error. **Verified:** compiles; not exercised with a real
microphone on a phone.

Files changed: `mesh/PeerLink.kt`, `voice/VoiceCaptureEngine.kt`, `voice/VoiceSessionManager.kt`.

A third pass on 15 December 2026 fixed more voice defects found by static audit:
- The sender used one fixed session id for the whole app run and reset the sequence to 0 on every
  press. The receiver treated the same id as one stream, so after the first press it dropped every
  later press. Each press now gets a new session id, a `VoiceStreamReceiver` checks session and
  sequence, gaps are counted as dropped frames and playback continues.
- The send path started one coroutine per 20 ms frame with no bound. It now uses one daemon worker
  thread and a bounded queue of 8 frames (160 ms). A slow link drops the oldest unsent frames and
  reports the real drop count. Frames from an old press are never sent after a new press starts.
- ADPCM now starts each 20 ms block from the same predictor and step index on both sides, so a lost
  frame does not corrupt the next frame. This matches the codec comment; it is still not Opus.
- `AudioRecord` and `AudioTrack` now have per-session cleanup: the recorder/track is released once
  in the worker's `finally` block on normal stop, error, failed start and stop called from the
  capture callback. A playback write error clears the playing state so the next frame can reopen it.
  Unit tests use fake recorder/track wrappers; real audio hardware is still **NOT TESTED**.

---

## I. UI and UX changes in this round

- Map screen: no more blank tile grid; explicit coordinate fallback; the Map/Coordinates switch only
  appears when a pack exists; list rows no longer print on top of the banner; the "Locating…" pill is
  amber, not green.
- Location screen: opens on the coordinate view when no pack exists; content clears the gesture bar.
- Settings: new **Diagnostics** card with the last crash report and a copy action.
- Chat: the location card can no longer show a distance to an invented point.

White background, red SOS, light grey cards, 44 dp back target and the existing spacing were kept.

---

## J. Security and data protection

- SQLCipher, the Keystore-wrapped database key, field-level encryption, package ids and the signing
  certificate are unchanged.
- The map no longer contacts a tile server, so the position is never sent to a third party.
- The crash report contains the stack trace, app id, Android version and device model. It stays in
  the app's own files directory and is never uploaded.
- No user data was deleted, no database was cleared, no key was recreated.

---

## K. Build, tests and release artefacts

| Check | Result |
|---|---|
| `:app:assembleDevDebug` | PASS (BUILD SUCCESSFUL, 18 Dec build, log `polish-build2.log`) |
| `:app:assembleProdDebug` | PASS (BUILD SUCCESSFUL, 18 Dec build, log `polish-build2.log`) |
| `:app:testDevDebugUnitTest` | PASS — 325 tests, 0 failures, 0 errors, 0 skipped |
| `:app:lintProdDebug` | PASS with 0 errors; 52 warnings, 1 hint (reported, not treated as errors) |
| `:app:lintDevDebug` | PASS with 0 errors; 52 warnings, 1 hint (reported, not treated as errors) |
| Instrumentation tests (emulator) | **PASS — 23 of 23** on `resqnet-test(AVD) - 13` (Android 13 / API 33), run on 18 Dec after the final changes; log `polish-instr.log`; result XML `app/build/outputs/androidTest-results/connected/debug/flavors/dev/TEST-resqnet-test(AVD) - 13-_app-dev.xml` (23 tests, 0 failures, 0 errors, 0 skipped). This is an emulator result, not a phone result. |
| Physical device tests | **NOT TESTED** |

Artefacts of this round (rebuilt 18 December 2026 after the fourth-pass fixes; build log
`polish-build2.log`):

| File | Size | SHA-256 |
|---|---|---|
| `app/build/outputs/apk/dev/debug/app-dev-debug.apk` | 23,581,156 B | `8c5ba6001b7b65c07a3ff5aae8420604d505b0233742ee7740336c9687d53119` |
| `app/build/outputs/apk/prod/debug/app-prod-debug.apk` | 23,746,896 B | `74d48d826d42549ca8163deed0090f314ddc268703ece65c7a044e71730bd32f` |

Earlier artefact of the third pass (replaced by the files above): Dev 24,047,049 B
`66645ec5bc49979b3e85bc0aac778df2c8eed59634f918ffb6689f120e5a1442`, Prod 23,608,606 B
`ed868792fcce049a425129f417408e50a9556f67d0f70873de0bd918b405aad`.
Earlier artefact of the second pass: Dev `58f76db36ba46399757f5277db72caecff7db2741573e25f2f4276e129ab622c`,
Prod `442731aa2eca884c36aa385f118caa3974a26577fcf77ed272fa672bf5c7258e`.
Earlier artefacts of 14 December 2026: Dev
`421b7af720a0a9a66bd1ec278d1d20a067f4670dabb14cd45daf4fd0b661d84f`, Prod
`b3d84c1a23bcd078156fa727d6c5e2547091f84e711d80fd57b6a96b31659a43`.

Signing certificate SHA-256: `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` (unchanged, same
keystore). Package ids unchanged: `com.resqnet` and `com.resqnet.dev`, version 1.0.0 (1).

---

## L. Final static audit (third pass, 15 December 2026)

This is a code review and JVM test pass. It is **not physical verification**. No phone or emulator
was connected during this pass.

### Findings and fixes by audit point

1. **Frame counter synchronization and write order.** `PeerLink.sendLock` already covered both
   seal and write for DATA and VOICE; this was kept. New test `PeerLinkConcurrencyTest` proves that a
   blocked first write stops a second sender from sealing a higher counter, and that 40 concurrent
   data/voice sends reach the wire with counters 1..40 in order. `PING` is unsealed and still uses
   its own frame; `close()` no longer writes a `BYE` frame, so the remote sees end-of-stream.
   Incoming `BYE` is still accepted.
2. **Deadlocks from locks held during blocking writes.** `sendLock` is still held during the bounded
   socket write, so another sender waits up to the write timeout (5 s). `close()` does not take
   `sendLock`: it calls the transport socket-close callback and closes the streams, which unblocks a
   waiting writer. The session lock covers only seal/open crypto, never socket I/O.
3. **Socket write timeouts and link shutdown.** Every frame write now has a 5 s watchdog
   (`MeshConstants.SOCKET_WRITE_TIMEOUT_MS`). On timeout or write error the link aborts, closes the
   socket and streams, and returns false. `close()` is idempotent and does not block on a full send
   buffer. Tests cover a blocked write timing out, a blocked read being unblocked by close, and 8
   concurrent close calls closing each stream exactly once.
4. **Voice thread lifecycle and backpressure.** The per-frame coroutine was replaced by one daemon
   send worker and a bounded queue of 8 frames (~160 ms). Overflow drops the oldest unsent frame and
   adds to the real drop count. `VoiceSendQueueTest` covers order, overflow drops and concurrent
   producer/consumer bounds. The singleton worker, receive collector and monitor live for the app
   process lifetime; `release()` stops the microphone and playback but does not kill those loops.
5. **Voice sequence and packet loss.** Each PTT press now gets a new session id starting at sequence
   0. `VoiceStreamReceiver` drops repeated/older frames, rejects a foreign session that did not
   start at 0, counts gaps, and keeps playing after a gap. ADPCM blocks now reset predictor/index
   per 20 ms block, so one lost block does not change the next one. Tests: 7 stream-rule tests and
   a codec loss-isolation test.
6. **AudioRecord/AudioTrack cleanup.** Each capture/playback run has one session object with an
   atomic release-once guard. Release happens in the worker's `finally` block on normal stop,
   read/write error, failed start, and stop called from the capture callback. A playback write error
   clears the playing state so a later frame can reopen the track. `VoiceCaptureEngineTest` (6) and
   `VoicePlaybackEngineTest` (5) use fake recorder/track wrappers. They do **not** prove Android
   audio hardware cleanup.
7. **Concurrent shutdown and reconnect.** Both transports now track sockets that are still in the
   handshake, close them on stop/teardown, and refuse to register a peer if the transport stopped.
   Wi-Fi Direct now closes a replaced duplicate link instead of leaking the old one. Wi-Fi Direct
   tracks the socket before the TCP connect, so stop can unblock it. `PeerLinkConcurrencyTest`
   covers close/reconnect and concurrent close. Transport code itself is Android-only and was not
   run on hardware.
8. **Regression risk to encrypted text.** `FrameCodec`, `SecureSession`, envelope format, router,
   outbox and database code were not changed. DATA still uses the same seal-and-write path under
   `sendLock`; existing `SecureSessionTest` and `FrameCodecTest` pass. Risk: voice frames share
   `sendLock` with text, so a stalled socket can delay a text frame by up to the 5 s write timeout;
   the text stays in the outbox for retry. This was not measured on a link.

### Exact checks in this pass

- `./gradlew :app:assembleDevDebug :app:assembleProdDebug :app:testDevDebugUnitTest :app:lintDevDebug :app:lintProdDebug --no-daemon`
  exited 0 (BUILD SUCCESSFUL, log `final-build7.log`).
- Unit tests: **309 tests, 0 failures, 0 errors, 0 skipped** across 38 XML result files. This is 280
  previous tests plus 29 new tests.
- New tests: `PeerLinkConcurrencyTest` 6/6, `VoiceSendQueueTest` 3/3,
  `VoiceStreamReceiverTest` 7/7, `VoiceCaptureEngineTest` 6/6, `VoicePlaybackEngineTest` 5/5,
  plus 1 new codec loss test and 1 new timeout-rule test = 29/29 passing.
- Dev and Prod lint: **0 errors**, 52 warnings and 1 hint each.
- Instrumentation tests: **PASS — 23 of 23** on the emulator `resqnet-test(AVD) - 13`
  (Android 13 / API 33) in the separate device-verification pass below. This is an emulator result,
  not a phone result.
- Physical-device tests: **NOT TESTED**.

### Outstanding risks

- **No physical verification.** Chat on Phone 1, Bluetooth, Wi-Fi Direct, two-phone text delivery,
  SOS, live location, real voice audio and restart recovery remain NOT TESTED.
- **No read timeout after handshake.** The read loop blocks until data, EOF or socket error. A
  silently dead peer may stay listed until the OS reports an error or the user disconnects; the 5 s
  timeout covers writes only.
- **Sender backlog delay.** A voice send already in progress can occupy the single send worker for
  up to the 5 s write timeout. New frames are bounded and dropped oldest, so the start of a new
  press can lose audio while an old write finishes.
- **Voice quality and codec.** ADPCM is narrow-band and was never heard on two phones. Resetting the
  predictor every 20 ms improves loss isolation but may add slight block-boundary noise; this was
  not listened to.
- **Audio cleanup is test-fake verified only.** Real `AudioRecord`/`AudioTrack` behaviour on a busy,
  revoked or broken audio device is unverified. The fallback release after a 500 ms join timeout
  can still overlap a kernel-blocked read/write.
- **Transport races are not covered by JVM tests.** Handshake socket tracking and late-registration
  guards compile but were not exercised on Bluetooth or Wi-Fi Direct radios.
- **Chat crash root cause still unconfirmed.** No Phone 1 Logcat or Diagnostics report was supplied;
  `CrashReporter` has not been exercised by a real crash.

---

## M. Physical-device verification attempt (15 December 2026)

### Physical phones found

**None.** `adb devices -l` returned `List of devices attached` with no entries before the emulator was
started. No physical Android phone was connected, so I could not record a phone model, Android
version or ADB serial, could not install the Dev APK on a phone, and could not run any two-phone test.
No app data, database or key on any phone was touched.

### Result for each requested check

| # | Check | Result | Evidence / reason |
|---|---|---|---|
| 1 | Detect both connected physical phones | **NOT TESTED** | `adb devices -l` empty; no physical serial present. |
| 2 | Record model, Android version, serial for each phone | **NOT TESTED** | No physical phone connected. |
| 3 | Install latest Dev APK on both phones without clearing data | **NOT TESTED** | No phone connected. APK not installed on any physical phone. |
| 4 | Chat opens repeatedly on both phones | **NOT TESTED** | No phone connected. |
| 5 | Bidirectional encrypted text messaging | **NOT TESTED** | Two physical phones unavailable. |
| 6 | Bluetooth discovery and connection | **NOT TESTED** | No physical Bluetooth radios available. Emulator result is not counted. |
| 7 | Wi-Fi Direct discovery and connection | **NOT TESTED** | No physical Wi-Fi Direct radios available. |
| 8 | Offline SOS delivery and acknowledgement | **NOT TESTED** | Two physical phones unavailable. |
| 9 | Location sharing and map rendering | **NOT TESTED** | No phone connected. |
| 10 | Live location | **NOT TESTED** | Two physical phones unavailable. |
| 11 | Walkie-Talkie audio in both directions | **NOT TESTED** | No phone connected; emulator was started with `-no-audio`. |
| 12 | Mixed simultaneous voice and data traffic | **NOT TESTED** | Two physical phones unavailable. |
| 13 | Disconnect, reconnect and application restart | **NOT TESTED** | No phone connected. |
| 14 | Capture Logcat for every failure | **NOT TESTED** | No physical test ran, so there was no physical failure to capture. |
| 15 | Run instrumentation tests if device or emulator is available | **PASS (emulator only)** | 23 of 23 tests passed on `resqnet-test(AVD) - 13`, model `sdk_gphone_x86_64`, Android 13 (API 33), ADB serial `emulator-5554`; log `final-instr.log`. |

### Emulator instrumentation evidence

- Command: `./gradlew :app:connectedDevDebugAndroidTest --no-daemon`, exit code 0,
  `BUILD SUCCESSFUL in 4m 5s`.
- Output: `Starting 23 tests on resqnet-test(AVD) - 13`; `Tests 23/23 completed. (0 skipped) (0 failed)`.
- Result file: `TEST-resqnet-test(AVD) - 13-_app-dev.xml`: 23 tests, 0 failures, 0 errors, 0 skipped.
- Emulator serial `emulator-5554`, model `sdk_gphone_x86_64`, Android `13`, API `33`.
- The emulator was shut down after the run with `adb -s emulator-5554 emu kill`.
- This result covers the database, encryption, migration and map-pack instrumentation tests. It does
  **not** verify any item 1–14 on physical phones.

### Defects reproduced and fixed

**None.** No physical-device test ran, so no physical defect was reproduced or fixed in this pass.
The code and APKs are unchanged from the final static audit build.

---

## N. Fourth pass: repair and polish (18 December 2026)

This pass changed code and rebuilt both APKs. No physical phone was connected: `adb devices -l`
returned no entries before the emulator was started. Every physical-phone and two-phone item remains
**NOT TESTED**. Emulator results below are labelled as emulator results.

### N.1 Original problems, root causes and fixes

| Problem | Root cause found in the source | Fix implemented |
|---|---|---|
| Map did not work reliably on the phone | `OfflineMapsScreen` called `setUseDataConnection(online)`; `OfflineMapTiles.mapView` defaulted to `fallbackToOnlineTiles = true` and set `TileSourceFactory.MAPNIK`; the map could try an online tile source. | Removed the MAPNIK fallback and the online flag. Every map view now calls `setUseDataConnection(false)`. The tile provider is created only from real installed MBTiles files. |
| Approximate location was treated as denied | `rememberPermissionRequest` accepted only a precise grant; a coarse-only grant was read as a denial. | Added `rememberLocationPermissionRequest`, which accepts any location grant. Map, SOS and Safety screens use it. |
| No location after a GPS failure or timeout | `LocationProvider.currentLocation()` asked only GPS and had no fallback. | `LocationRequestRules.providerSequence()` now gives GPS then network when fine permission exists, and network only when only approximate permission exists. `currentLocation()` tries each provider inside one 10 s total timeout and falls back to a cached fix. |
| Main-thread location reads | Several `lastKnownLocation()` calls ran on the caller thread (Main). | Cached reads moved to `Dispatchers.IO` in Map, Home, Offline Maps, SOS, Safety and Location Detail. |
| Blank map with no pack, a corrupt pack or a non-covering pack | The map tried to draw a tile grid even with no usable tile data. | Map, Location Detail and the Offline Maps picker use an exact coordinate fallback when no real pack covers the point. `installedFiles()` rejects files without a SQLite header. `MapPackCoverage` is a pure coverage rule (complete pack, zoom range and bounds). No `GeoPoint(0.0, 0.0)` fallback remains. |
| Stale and out-of-order locations were not clear | The map did not show a stale marker state or a last-fix time in the selected-marker card. | Live markers carry `stale`; the selected card shows coordinates, accuracy, last update and a stale warning. Live updates keep one marker per sender and reject older updates in the existing tracker. Expired markers are hidden by the map. |
| Chat location took several minutes or showed no status | `MeshNetworkManager.sendToPeer` did blocking socket writes on the caller thread (Chat ViewModel). ACK envelopes went into the retry outbox with its backoff and stayed pending. `PeerConnected` and manual retry used the backoff-filtered queue instead of all pending messages. `sendLocation` waited up to 10 s for GPS before showing any card. | Socket writes run on `Dispatchers.IO`. ACK envelopes bypass the outbox and are sent directly; a duplicate original still gets a fresh ACK. `PeerConnected` and manual retry force all pending messages, ignoring old backoff. Chat shows a pending location card immediately while GPS is acquired, uses a bounded request, and keeps the queued message in the existing outbox. |
| Chat status words were vague | Labels used "Queued" and "Handed to peer" without saying whether a peer was connected or an ACK had arrived. | Added `chatDeliveryLabel`: queued shows "Waiting for connection" or "Queued · sending"; sent shows "Sent to connected peer · awaiting acknowledgement"; only an ACK produces "Delivered · acknowledged by peer". Failed shows "Failed". The card shows Preparing, Waiting for location, Sending, Failed with reason, Retry and Dismiss. Repeated taps are ignored while a share is active or pending. |
| Walkie-Talkie receive audio was too quiet | Playback used only `USAGE_VOICE_COMMUNICATION` (earpiece route) with app volume fixed at `0.65f`, and the remote level meter used a fake `0.65f`. | Added a loudspeaker toggle. Loudspeaker uses `USAGE_MEDIA` and earpiece uses `USAGE_VOICE_COMMUNICATION`. App track volume is 1.0 and does not change the phone's physical volume. Audio focus is requested and released. The remote level comes from the decoded PCM. |
| Walkie-Talkie transmit audio was too quiet | Capture used `VOICE_COMMUNICATION` and had no gain. | Capture uses the raw `MIC` source and a bounded `VoiceGain` (maximum 2x, target peak 0.55, clamped to 16-bit). Quiet speech is raised; loud speech is left unchanged; silence stays silent. ADPCM and half-duplex PTT are kept. |
| Home status was incomplete | Home did not show a location availability card or the discovered-device count. | Added a location availability card and discovered-device count. Bluetooth enabled is still separate from a real peer connection; internet is never shown as a requirement. |

Additional stability and security notes:
- No change was made to SQLCipher, field encryption, message encryption, keys, database migrations, package IDs or the signing keystore.
- No new permission was added. Voice routing uses the existing audio APIs without `MODIFY_AUDIO_SETTINGS`.
- No new log statement prints message contents, keys or coordinates.
- The Download button on Offline Maps still uses internet only when the user explicitly starts an authorised map download. Tile display and the selection map never contact an online tile server.

### N.2 Files modified

- `location/LocationRequestRules.kt`, `location/LocationProvider.kt`
- `ui/permissions/PermissionRequest.kt`
- `map/offline/OfflineMapTiles.kt`, `map/offline/MapPackRepository.kt`
- `ui/screens/map/MapScreens.kt`, `MapViewModel.kt`, `OfflineMapsScreen.kt`, `OfflineMapsViewModel.kt`
- `ui/screens/location/LocationDetailScreen.kt`, `LocationDetailViewModel.kt`
- `ui/screens/home/HomeViewModel.kt`, `HomeScreen.kt`
- `ui/screens/sos/SosViewModel.kt`, `ui/screens/safety/SafetyViewModel.kt`
- `data/database/dao/MessageDaos.kt`, `data/repository/OutboxRepository.kt`
- `mesh/MeshNetworkManager.kt`
- `ui/components/ResqComponents.kt`
- `ui/screens/chat/ChatViewModels.kt`, `ChatScreens.kt`, `ChatConversationRules.kt`
- `voice/VoiceCaptureEngine.kt`, `VoicePlaybackEngine.kt`, `VoiceSessionManager.kt`
- `ui/screens/voice/WalkieTalkieScreen.kt`, `WalkieTalkieViewModel.kt`
- Tests: `location/LocationRequestRulesTest.kt`, `voice/VoiceCaptureEngineTest.kt`, `voice/VoicePlaybackEngineTest.kt`, `ui/screens/chat/ChatConversationRulesTest.kt`

### N.3 New files created

- `app/src/main/java/com/resqnet/voice/VoiceGain.kt` — bounded input gain.
- `app/src/main/java/com/resqnet/map/offline/MapPackCoverage.kt` — pure installed-pack coverage rule.
- `app/src/test/java/com/resqnet/voice/VoiceGainTest.kt` — 3 tests.
- `app/src/test/java/com/resqnet/map/offline/MapPackCoverageTest.kt` — 4 tests.
- `app/src/test/java/com/resqnet/ui/components/ChatDeliveryLabelTest.kt` — 3 tests.

### N.4 Map fixes implemented

- Map opens on the exact coordinate view when no real installed pack covers the current position.
- The coordinate view shows latitude, longitude, accuracy, last-fix time and distance when available.
- Installed packs are used only when the pack is complete, the zoom is in range, the point is in bounds, and the file has a valid SQLite header.
- The Offline Maps selection map explains when no offline tiles are installed instead of showing an unexplained blank grid.
- Location Detail also checks pack coverage before showing tiles; otherwise it shows its coordinate panel and an explanation.
- Map refreshes on resume, handles coarse-only permission, handles permission revocation without a crash, and never invents a 0,0 position.
- Live location markers update in place; stale markers are labelled; expired markers are hidden.

### N.5 Chat location-sharing fixes implemented

- Immediate pending card while location is being acquired.
- Clear stages: Preparing, Waiting for location, Sending, Failed; message states: Waiting for connection, Queued · sending, Sent · awaiting acknowledgement, Delivered · acknowledged, Failed.
- Retry only after a real failure; Dismiss clears a failed card; repeated taps are blocked.
- ACK is sent directly and is not left in the retry queue; sender retries the original and receiver re-ACKs a duplicate.
- Peer connection and manual retry send all pending messages without old backoff.
- Socket writes are off the Main thread.
- Queued messages stay in the existing encrypted outbox when the app closes.

### N.6 Walkie-Talkie audio fixes implemented

- Raw `MIC` capture with bounded 2x maximum gain and clipping protection.
- Loudspeaker / earpiece selector. Loudspeaker uses media usage; earpiece uses voice-communication usage.
- Track volume stays at 1.0; the user's physical volume keys remain in control.
- Audio focus requested for voice use and released on stop, idle or failed playback start.
- Remote level meter uses the real decoded PCM level, not a fixed value.
- Existing half-duplex PTT, ADPCM codec, sequence checks, bounded send queue and release-once audio cleanup are kept.

### N.7 UI/UX improvements

- Map and Location Detail have a coordinate-first fallback with clear warnings and a working route to Offline Maps.
- Offline Maps selection card has an empty-tile explanation.
- Chat has pending location progress, retry/dismiss, delivery wording and failure reason.
- Walkie-Talkie has a loudspeaker control and real remote level meter.
- Home has location availability and discovered-device count.
- Existing white background, grey cards, SOS red, Bluetooth blue and Wi-Fi Direct teal palette is preserved.

### N.8 Exact checks in this pass

- Command:
  `./gradlew :app:assembleDevDebug :app:assembleProdDebug :app:testDevDebugUnitTest :app:lintDevDebug :app:lintProdDebug --no-daemon`
- Result: exit code 0, `BUILD SUCCESSFUL in 5m 54s`; log `/tmp/polish-build2.log`.
- Unit tests: **325 tests, 0 failures, 0 errors, 0 skipped** across 41 XML result files. This is 16 new tests over the 309 of the third pass.
- New/changed tests: `LocationRequestRulesTest` 10/10, `MapPackCoverageTest` 4/4,
  `ChatDeliveryLabelTest` 3/3, `VoiceGainTest` 3/3, `VoicePlaybackEngineTest` 6/6,
  `VoiceCaptureEngineTest` 7/7, plus 2 new `ChatConversationRulesTest` cases.
- Dev and Prod lint: **0 errors**, 52 warnings and 1 hint each (from the XML reports).
- Instrumentation tests: **PASS — 23 of 23** on `resqnet-test(AVD) - 13`, Android 13 (API 33),
  `sdk_gphone_x86_64`. Command: `./gradlew :app:connectedDevDebugAndroidTest --no-daemon`,
  exit code 0, `BUILD SUCCESSFUL in 2m 17s`, log `/tmp/polish-instr.log`. Result XML:
  `app/build/outputs/androidTest-results/connected/debug/flavors/dev/TEST-resqnet-test(AVD) - 13-_app-dev.xml`
  (23 tests, 0 failures, 0 errors, 0 skipped). Emulator only, not a phone.
- Emulator launch smoke check: installed Dev APK with `adb install -r`, started `com.resqnet.dev/com.resqnet.MainActivity`, `topResumedActivity` confirmed the activity after 5 s, and `logcat -d -s AndroidRuntime:E` printed no crash. Emulator only.
- APK checks with `apksigner` and `aapt`: Dev `com.resqnet.dev` and Prod `com.resqnet`, both version 1.0.0 (1), minSdk 24, targetSdk 36; both signed with certificate SHA-256
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` (unchanged).

### N.9 Physical phone tests

**NOT TESTED** for every item 1–17 in the request. No phone was connected. Two-phone text, SOS,
Wi-Fi Direct, Bluetooth, live location, real voice audio and audio quality were not tested. Emulator
results are not counted as phone results.

### N.10 Remaining risks and limitations

- Voice gain and loudspeaker routing were chosen from the code and audio parameters; no one has listened to them on a phone yet. Device-specific tuning may still be needed.
- The speaker/earpiece change stops the current playback track so the next track uses the new route. This switch itself was not exercised on a phone.
- A direct ACK can still be lost with the link. The sender's retry then causes the receiver to re-ACK the duplicate; this was not measured on a real radio link.
- GPS fallback, approximate permission, offline MBTiles rendering and indoor/outdoor fix quality need real-phone checks.
- `LocationProvider` uses deprecated `requestSingleUpdate` on API 24–29. It compiles with warnings and was not run on an API 24–29 device.
- Existing lint warnings include deprecated osmdroid drawing methods and Kotlin annotation-target warnings. No lint errors remain.
- The map screens check the real file header, but the Room catalog and the file on disk can still differ if a file is changed outside the app. The coordinate fallback covers that case.

## What to do on the two phones (short)

1. Keep the existing app installed. Update it in place; do not uninstall and do not clear app data.
   Dev: `adb install -r app/build/outputs/apk/dev/debug/app-dev-debug.apk`
   Prod: `adb install -r app/build/outputs/apk/prod/debug/app-prod-debug.apk`
   Both APKs use the same signing certificate as before.
2. Phone 1: Settings → app permissions → Location → set **Approximate**, then open Map and Chats.
   Map must show the coordinate view and explain that precise location is not granted. Open a direct
   chat; it must open without closing.
3. Set **Precise** location on both phones. Open Map. With no map pack covering your position, you
   must see a clean map-unavailable panel with coordinates, accuracy and last-fix time, not a blank
   map. With a valid pack whose real tiles cover your position, the map must render. Test with
   mobile data and Wi-Fi off.
4. Open Map → Offline maps. Import an authorised MBTiles pack (TMS or XYZ) that covers your area.
   Confirm the Map screen renders tiles and the scale bar, zoom and recenter controls work.
5. Chat location: tap `+` → Share Location on Phone 1. A preview sheet must appear with coordinates,
   accuracy and a map thumbnail or coordinate fallback. Cancel must send nothing. Tap Send Location
   once; exactly one bubble must appear. Check Waiting for connection, Queued · sending,
   Sent — awaiting acknowledgement, and Delivered — acknowledged on Phone 2. Repeat disconnected to
   confirm the queued message survives an app restart and sends on reconnect. Tap View Location on
   the received bubble to check the sender, time, accuracy and marker.
6. Walkie-Talkie: test both earpiece and loudspeaker on Phone 1 while Phone 2 transmits. Speak
   quietly and loudly. Check that quiet speech is louder, loud speech is not distorted, and the
   remote level meter moves with real audio.
7. If anything closes, Settings → Diagnostics → *Copy crash report* and send it.
8. Run `DEVICE_TEST_CHECKLIST.md` for Bluetooth, Wi-Fi Direct, text, SOS, live location and voice.

### Current APK files

| Build | Path | Size | SHA-256 |
|---|---|---|---|
| Dev Debug | `app/build/outputs/apk/dev/debug/app-dev-debug.apk` | 23,537,547 B | `bb09f3daa02072bc97fe06335bbc4048bb66ee48fb477c00a754422e92949f89` |
| Prod Debug | `app/build/outputs/apk/prod/debug/app-prod-debug.apk` | 23,857,877 B | `81e1b68acc3217211f9a9facf75076b3b420a22b35b56e3242e19b30ece65e4b` |

## P. Coimbatore offline map data integration (19 December 2026)

### P.1 Delivered map pack

| Item | Value |
|---|---|
| File | `offline_maps/coimbatore-osm-z10-16.mbtiles` |
| Size | 144,736,256 bytes (138.03 MB) |
| SHA-256 | `068bb3d392116304e4c5c44131e0d0ac7dc6dda3228ca3417d839953a13bf7f8` |
| Name | `Coimbatore OSM (z10-16)` |
| Format | PNG raster MBTiles 1.3 (SQLite), TMS rows, 256x256 tiles |
| Bounds (W, S, E, N) | 76.80, 10.88, 77.20, 11.18 |
| Zoom levels | 10 to 16 |
| Tile count | 5,645 (z10: 4, z11: 12, z12: 30, z13: 80, z14: 285, z15: 1,073, z16: 4,161) |
| Attribution / licence | © OpenStreetMap contributors / Open Database License (ODbL) 1.0 |
| Complete marker | `resqnet_complete=1` |

Source data: OpenStreetMap Tamil Nadu extract from Geo2Day, downloaded 19 December 2026,
130,576,197 bytes, SHA-256 `d5461fcdf5d6a0979a5fc7a1f3add7d7ab9defeca8ac4e3615eddb46c3cd8912`
(server Last-Modified `Fri, 18 Dec 2026 13:34:46 GMT`). Only the configured Coimbatore
bounding box was extracted; the whole India/South India dataset was not rendered. The source PBF is
not stored in the project. No public OSM tile server, Google Maps tile, or cloud map service was used.

Inside the bounds the extract contains 230,861 features: 165,820 building footprints, 63,144 road
ways, 567 green areas, 206 water areas, 376 waterway lines, 364 railway lines, 75 airport
runway/taxiway lines, 4 airport areas, 248 education areas and 57 hospital areas, plus 1,286 place,
area, road, rail, water and POI labels (including city, towns, suburbs, neighbourhoods and villages).

### P.2 Reproducible builder and verifier

- `tools/coimbatore_map/render_coimbatore_mbtiles.py` — reads a PBF with pyosmium, clips to
  configurable bounds, draws the light raster style with Pillow (2x supersampling, 256x256 PNG),
  writes TMS rows and complete MBTiles metadata, writes to `.part`, checks the tile count, then
  renames. Bounds and zoom range are command-line options for future districts/regions.
- `tools/coimbatore_map/verify_coimbatore_mbtiles.py` — checks schema, metadata, ODbL attribution,
  TMS ranges, complete tile coverage, decodes every tile, checks representative locations and writes
  a JSON report and preview contact sheet.
- `tools/coimbatore_map/requirements.txt` — pinned `osmium==4.4.0`, `shapely==2.2.0`,
  `mercantile==1.2.1`, Pillow.
- `offline_maps/README.md` — pack facts, import steps and licence; `tools/coimbatore_map/README.md` —
  rebuild and verification instructions.
- `offline_maps/coimbatore-map-verification.json` — full verification result; 
  `offline_maps/coimbatore-preview.png` — contact sheet of z16 previews (preview only, not used by app).

Full build took about 192 seconds with 16 threads. Style: warm white background, green parks,
blue water, light warm grey buildings (z15-16), orange/amber/yellow/white road hierarchy with
casings, grey dashed railway, hospital red cross, school blue icon, airport purple icon, landmark
orange diamond, dark labels with white halos, Latin and Tamil text via Nirmala UI.

### P.3 Verification result

`verify_coimbatore_mbtiles.py` result: **PASS**. All checks true: SQLite header, size/tile limits,
tables, required metadata, PNG format, complete marker, TMS scheme, ODbL attribution, bounds,
zoom range, zoom grid, complete coverage for every zoom, all zooms present, all 5,645 tiles decode
as valid 256x256 images, and all 10 representative locations have real non-blank tiles:
Coimbatore city centre/Gandhipuram, R.S. Puram, Peelamedu, Ukkadam lake, Coimbatore International
Airport, Perur, Thudiyalur, Madukkarai, Annur and Marudhamalai. Preview images were visually checked:
streets, street names, building footprints, parks, lakes, railway, airport runway and POI icons render.

### P.4 App integration change and device tests

- `MapPackArchive.normalizeOrientation` now checks orientation read-only first. An already-TMS pack
  (like this Coimbatore pack) is not opened read-write during import, so the imported copy stays
  byte-for-byte identical (same 144,736,256-byte size and SHA-256). XYZ packs are still converted.
- New `app/src/androidTest/java/com/resqnet/map/offline/CoimbatoreMapPackTest.kt` (5 tests):
  RESQNET verification of the real pack; coverage probe at 6 Coimbatore points and rejection of
  Chennai/Delhi outside points; osmdroid archive read + BitmapFactory decode (256x256, >=6 colours)
  at 6 points; offline provider opens the whole pack; full `MapPackRepository.import` of the real
  pack through the existing Offline Maps flow, checking entity name/bounds/zooms/tile count/size,
  copied file verification, city coverage at zoom 15 and outside-area rejection.
- The test stages the pack from `/data/local/tmp/coimbatore-osm-z10-16.mbtiles` when the app map
  folder does not exist yet, and is skipped if no pack is staged. Import for normal users stays
  through Offline maps → Import a map pack file.
- **Instrumentation: PASS — 33 of 33** on `resqnet-test` API 33 emulator (28 previous + 5 new),
  0 failures, 0 errors, 0 skipped. Log `/tmp/map2-instr.log`. The test imported the 138 MB file in
  the app and verified the real tiles offline. Emulator only.
- **Unit tests: PASS — 358 tests, 0 failures, 0 errors, 0 skipped.**
- **Build: PASS** — `./gradlew :app:assembleDevDebug :app:assembleProdDebug :app:testDevDebugUnitTest :app:lintDevDebug :app:lintProdDebug --no-daemon`, exit 0, `BUILD SUCCESSFUL in 5m 34s`.
- **Lint: PASS (no errors)** — 0 errors, 56 warnings, 1 hint each flavor.
- **APKs** — Dev `com.resqnet.dev` 23,537,547 B `bb09f3daa02072bc97fe06335bbc4048bb66ee48fb477c00a754422e92949f89`;
  Prod `com.resqnet` 23,857,877 B `81e1b68acc3217211f9a9facf75076b3b420a22b35b56e3242e19b30ece65e4b`;
  version 1.0.0 (1), minSdk 24, targetSdk 36; signing certificate SHA-256
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` unchanged.

### P.5 Physical phone status and limits

**NOT TESTED / BLOCKED on physical phones** — no phone connected. The map pack was not visually
tested inside the Map screen on a phone, and GPS marker/shared marker rendering with this pack on a
phone remains unverified. Emulator device tests prove offline import, verification, coverage and
tile decoding. The map is raster with horizontal road labels; roads/features not mapped in OSM are
not drawn; the pack is a fixed snapshot and must be rebuilt for newer OSM data; source PBF is not
stored in the project.

## O. Fifth pass — map-first redesign and preview-before-send location sharing

### O.1 Exact cause of the blank Coordinate View

- The phone had **no complete, verified MBTiles pack covering 11.037508, 76.924873** in the app's
  `map_packs` directory. The old Map screen required `hasInstalledTiles && hasMapData && areaCovered`
  to draw a map; when that was false it deliberately fell back to the coordinate list. The old
  Location Detail screen used the same coverage check and fell back to coordinates.
- The old coverage check was also too weak: it used only pack metadata bounds and required the exact
  preferred zoom (15) to be inside the pack's zoom range. It did not check that a real tile existed
  for the position. A pack with matching bounds but missing tiles, or with a lower maximum zoom,
  could be rejected or could still show a blank map.
- osmdroid's MBTiles reader expects TMS rows. A pack stored as XYZ (the common MBTiles default)
  would be read with flipped rows and render blank or wrong tiles unless normalized.
- The screenshots show Coimbatore coordinates. With no pack covering that area, the app cannot draw
  streets without fabricating data or using an online tile server; both are forbidden.

### O.2 Map changes implemented

- **Map-first Map screen**: real offline osmdroid canvas, current-location marker, accuracy circle,
  heading cone only when heading is reliable, zoom +/−, recenter, scale bar, loading indicator,
  offline availability pill, compact cards, marker bottom sheet, live-sharing active/stop indicator.
- **Real coverage verification**: `MapPackArchive.verify` checks SQLite/tables/metadata, tile count,
  zoom 0..22, tile grid coordinates, declared zoom overlap, geographic tile-in-bounds using detected
  orientation, and sampled tile images. `probeTileZoom` checks an actual tile for the position at a
  clamped zoom. `MapPackRepository.availability` combines complete DB packs, real file headers and
  the tile probe.
- **TMS/XYZ handling**: `MapPackTileRules` provides grid validation, TMS/XYZ conversion, tile bounds
  and orientation inference. `MapPackArchive.normalizeOrientation` converts XYZ packs to TMS on
  import/read; import rejects packs that cannot be normalized.
- **Zoom bounds**: `MapPackCoverage.candidates` clamps the preferred zoom into each pack's range;
  existing `covers` semantics are preserved for existing tests.
- **No online fallback**: map uses offline files only, `setUseDataConnection(false)`; no tile
  download and no fabricated coordinates or roads.
- **Location Detail redesign**: compact bottom-sheet style with real map preview when covered,
  clean coordinate fallback otherwise, latitude/longitude, accuracy, recorded time, source,
  freshness, owner, straight-line distance with non-road explanation, compact relevant notices,
  and actions (copy, external map, refresh).
- **GPS/heading**: `LocationProvider` captures GPS bearing as `headingDegrees`; cone is drawn only
  when heading is finite and accuracy is at most 30 m. Accuracy circle uses the exact reported
  accuracy; poor accuracy uses amber treatment.
- **Live location**: distinct explicit start/stop control and active indicator on the Map screen;
  `LiveLocationSharer` exposes `lastSentTime`; existing tracker expiry/one-marker rules are kept.

### O.3 Map data and geographic coverage status

- The app ships **no MBTiles pack** and does not download tiles. A map is shown only when an
  authorised imported pack is complete, verified, normalized to TMS, and has a real tile covering
  the current position at a zoom inside the pack range.
- On a phone with no covering pack, the Map screen now shows a clean map-unavailable panel with
  coordinates, accuracy, last-fix time and a route to Offline Maps; it does not show a blank map.
- Metadata bounds alone are no longer accepted as proof of coverage. Missing tiles, invalid tile
  coordinates, invalid images and tiles outside the declared area are rejected.

### O.4 Chat preview workflow changes

- Attachment `+` opens a bottom sheet with **Share Location** only (no fake attachment options).
- Flow: OPEN → ACQUIRING (no message) → PREVIEW (map thumbnail or clean coordinate fallback,
  coordinates, accuracy, time, optional note) → user taps **Send Location** → one message is
  created through the existing encrypted outbox and mesh transport → bubble appears in Chat.
- **Cancel** closes the preview, cancels the GPS job, and creates/enqueues/transmits nothing.
- **Send** is guarded by the pure `LocationShareRules` state machine; repeated taps and a busy
  sheet cannot create a second message. A failure shows a retry action; retry starts a new
  acquisition and still sends nothing until the user confirms.
- Location bubbles show sender ownership (received locations are not shown as the receiver's own),
  optional real map thumbnail, coordinates, accuracy, shared time, distance when available,
  **View Location**, delivery status and retry. View Location opens Location Detail with the
  correct target, sender, time, accuracy and marker.
- Live Location remains separate: it is never started by Share Location and requires explicit
  start and stop.

### O.5 Delivery status and ACK behaviour

- Wording: `Waiting for connection` (queued, peer disconnected), `Queued · sending` (queued, peer
  connected), `Sent — awaiting acknowledgement`, `Relayed — awaiting acknowledgement`,
  `Delivered — acknowledged`, `Failed · not delivered`.
- `Delivered` is shown only for `DeliveryStatus.DELIVERED`, which comes from the existing receiver
  ACK path. Saving locally or sending to a peer never shows Delivered.
- Existing encryption, message IDs, sender/receiver IDs, timestamps, accuracy, sequence, duplicate
  suppression, TTL/hop limits, outbox persistence and ACK/retry logic are preserved. No schema
  migration, backend, cloud map or online location sharing was added.

### O.6 Files modified in this pass

- `location/LiveLocationSharer.kt`, `location/LocationProvider.kt`, `location/LocationTarget.kt`
- `map/offline/MapPackArchive.kt`, `map/offline/MapPackCoverage.kt`, `map/offline/MapPackRepository.kt`
- `ui/components/ResqComponents.kt`, `ui/navigation/ResqRoot.kt`
- `ui/screens/chat/ChatConversationRules.kt`, `ui/screens/chat/ChatScreens.kt`,
  `ui/screens/chat/ChatViewModels.kt`
- `ui/screens/location/LocationDetailScreen.kt`, `ui/screens/location/LocationDetailViewModel.kt`
- `ui/screens/map/MapScreens.kt`, `ui/screens/map/MapViewModel.kt`
- Tests: `map/offline/MapPackCoverageTest.kt`, `ui/components/ChatDeliveryLabelTest.kt`,
  `ui/screens/chat/ChatConversationRulesTest.kt`

### O.7 Files created in this pass

- `map/offline/MapPackTileRules.kt`, `map/offline/MapAvailability.kt`, `map/MapScaleRules.kt`
- `location/MapOverlayMath.kt`, `ui/components/OfflineMapComponents.kt`,
  `ui/screens/chat/LocationShareFlow.kt`
- Drawables: `ic_map_me.xml`, `ic_map_me_poor.xml`, `ic_map_marker_shared.xml`,
  `ic_map_marker_live.xml`, `ic_map_marker_sos.xml`
- Unit tests: `map/offline/MapPackTileRulesTest.kt`, `location/MapOverlayMathTest.kt`,
  `map/MapScaleRulesTest.kt`, `ui/screens/chat/LocationShareFlowTest.kt`
- Instrumentation test: `androidTest/.../map/offline/MapPackValidationTest.kt`

### O.8 Exact checks in this pass

- Command:
  `./gradlew :app:assembleDevDebug :app:assembleProdDebug :app:testDevDebugUnitTest :app:lintDevDebug :app:lintProdDebug --no-daemon`
- Result: exit code 0, `BUILD SUCCESSFUL in 7m 45s`; log `/tmp/final-map-build2.log`.
- Unit tests: **358 tests, 0 failures, 0 errors, 0 skipped** across 45 XML result files.
  New/changed: `MapPackTileRulesTest` 7, `MapOverlayMathTest` 8, `MapScaleRulesTest` 4,
  `LocationShareFlowTest` 10, `MapPackCoverageTest` 6, `ChatDeliveryLabelTest` 6,
  `ChatConversationRulesTest` 10.
- Dev and Prod lint: **0 errors**, 56 warnings and 1 hint each. Warning IDs include
  `GradleDependency` 20, `UseKtx` 9, `NewerVersionAvailable` 7, `ModifierParameter` 6,
  `UnusedResources` 5, `MonochromeLauncherIcon` 2, `ObsoleteSdkInt` 2, and one each of
  `AndroidGradlePluginVersion`, `ClickableViewAccessibility`, `KaptUsageInsteadOfKsp`,
  `KtxExtensionAvailable`, `OldTargetApi`, `QueryPermissionsNeeded`.
- Instrumentation tests: **PASS — 28 of 28** on `resqnet-test(AVD) - 13`, Android 13 (API 33),
  `sdk_gphone_x86_64`; command `./gradlew :app:connectedDevDebugAndroidTest --no-daemon`,
  exit code 0, `BUILD SUCCESSFUL in 3m`; log `/tmp/map-instr.log`. Includes the 5 new
  `MapPackValidationTest` cases (coverage mismatch, invalid grid coordinates, invalid tile image,
  probe/zoom clamp, XYZ normalization and osmdroid read). Emulator only, not a phone.
- Emulator smoke check: installed Dev APK with `adb install -r`, started
  `com.resqnet.dev/com.resqnet.MainActivity`, `topResumedActivity` confirmed the activity after
  6 s, and `logcat -d -s AndroidRuntime:E` printed no crash. Emulator only.
- APK checks with `apksigner` and `aapt`: Dev `com.resqnet.dev` and Prod `com.resqnet`, both
  version 1.0.0 (1), minSdk 24, targetSdk 36; both signed with certificate SHA-256
  `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` (unchanged).

### O.9 Physical phone tests

**NOT TESTED / BLOCKED** — no physical phone was connected (`adb devices -l` showed only the
emulator). Real-phone map rendering with an imported MBTiles pack, real GPS/heading/accuracy,
permission flows, two-phone chat location delivery and ACK, live location, audio and all other
phone checks remain unverified. Emulator results are not counted as phone results.

### O.10 Remaining warnings and limitations

- No MBTiles pack is shipped; the user must import an authorised pack covering their area. Without
  one, the app intentionally shows the clean map-unavailable state.
- The redesigned Map, Location Detail and Chat preview UI was compiled, unit-tested and launched on
  the emulator, but I did not visually inspect the new screens or tap through them. Visual layout,
  spacing and marker rendering need a device/emulator visual check.
- Map screen lifecycle is implemented (pause/resume/detach, cancel requests on dispose) and covered
  by compile and camera tests, but there is no dedicated UI lifecycle instrumentation test.
- Live-location stop is implemented and its rules are unit-tested; it was not exercised on a phone.
- Existing lint warnings remain (56 warnings, 1 hint, 0 errors), including dependency-version
  suggestions and unused-resource warnings. Kotlin deprecation warnings (for example
  `NetworkInfo`) and kapt option warnings remain.
- Physical-phone GPS accuracy, indoor/outdoor fixes, heading reliability and two-phone ACK timing
  still need real-device verification.
