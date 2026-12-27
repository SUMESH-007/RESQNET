# KNOWN_LIMITATIONS

Last updated: 7 December 2026. This file says what RESQNET does **not** do, so nothing here has to be
inferred from the feature list. It is deliberately blunt: any statement below means "not proven",
regardless of how the code reads.

## 1. Nothing has run on a real phone

No Android device is attached to this workspace. Every radio behaviour is unverified on hardware:

- Bluetooth pairing, RFCOMM connect/disconnect, discovery timing, OEM power management;
- Wi-Fi Direct group formation, group-owner IP discovery, the TCP socket on port 8988;
- throughput, reconnect after screen-off, and behaviour when the app is backgrounded.

The Android 13 x86_64 emulator used in earlier passes has no Bluetooth Classic radio and cannot form
a real Wi-Fi Direct group, so it cannot substitute for a phone here.

## 2. iPhone and iPad cannot join a RESQNET mesh

Bluetooth Classic RFCOMM is not available to third-party iOS apps, and RESQNET has no iOS transport.
The Bluetooth screen lists such devices as **unsupported** and offers no Connect action; this is a
platform limit, not a bug that a later build can fix without writing a separate iOS app with a
different transport (for example MultipeerConnectivity over Wi-Fi).

## 3. Mesh relay has never been demonstrated

No message has ever travelled from one device to another through RESQNET, and no three-device relay
has been executed. The routing engine (TTL, hop limit, path loop prevention, duplicate suppression,
store-and-forward outbox, signed acknowledgements) is unit-tested, but "Phone C receives Phone A's
message via Phone B" has **not** been observed. The mesh counters on the Mesh screen are truthful,
which is exactly why they read zero without peers: the queue holds envelopes, and nothing is ever
reported as sent or delivered without a real transmission and a real signed ACK.

## 4. Delivery states are only as good as the link

*Delivered* requires a signed acknowledgement from the destination device. If the destination never
returns one, the message stays *Sent*/*Queued* and eventually *Failed* on expiry. There is no
read receipt for broadcasts, and no per-peer delivery tracking beyond the acknowledgement row.

## 5. Connection state is not liveness-checked

A link that goes silent without closing (a phone leaving Wi-Fi range, an RFCOMM socket that reports no
error) is only detected when a write fails. `MeshConstants.PEER_STALE_AFTER_MS` is declared but no
sweep uses it, because the frame protocol has no ping/pong reply and adding one would change the
on-wire contract. Until that is designed, a peer can appear connected for longer than it really is.

## 6. Map data is imported, not downloaded, in this build

No map pack is bundled with the app. A region must be imported as an MBTiles file, or downloaded
from a provider that allows offline use. The public OpenStreetMap tile servers are not used for bulk
downloads, because their tile usage policy forbids offline and bulk fetching. Without a pack for the
area, the map shows no invented streets, the screen says that map data is unavailable, and the
"Coordinates" view lists the stored positions.

A configured download source is only read from the build (`OFFLINE_TILE_*` fields in
`app/build.gradle.kts`). No source is configured, so the download button is disabled. Turning it on
requires a licence decision, not just an URL.

## 7. Location depends on the device

No fabricated or fallback coordinate is ever used. Without permission, with GPS off, or with no fix,
the map shows nothing for the user's position and says why. A stale fix is labelled as last known.

## 8. Database key loss is unrecoverable

`resqnet.db` is encrypted with a key wrapped by a non-exportable Android Keystore key. If that key is
lost (uninstall, `pm clear`, factory reset, some OEM backup/restore paths), the database cannot be
opened. There is deliberately no recovery secret, because one would defeat the encryption. See R8 in
`SECURITY.md`.

## 9. Trust is a manual, prototype model

Rescue instructions are only applied from a device whose key was enrolled locally by fingerprint.
There is no certificate authority, no revocation list and no identity verification beyond comparing
fingerprints out of band. `PeerRepository.clearPins()` exists but is not wired to any screen.

## 10. Security residuals (unchanged by the last pass)

The mesh passphrase is stored in plaintext in DataStore; rotating it leaves already-queued envelopes
undecryptable; the content KDF is PBKDF2-SHA256 with 60k iterations and a fixed salt; there is no
StrongBox backing or key attestation. Details and reasoning are in `SECURITY.md` (R1–R8).

## 11. Test coverage is not what "all tests pass" suggests

66 JVM unit tests and 10 instrumentation tests pass. They cover routing rules, crypto primitives,
framing, migrations and database encryption. They do **not** cover any socket, any permission flow,
any Compose screen, or any of the four defects fixed on 7 December beyond the pure helpers that were
extracted from them (`BluetoothPeerFilter`, `MapCamera`).

## 12. UI has never been looked at

No screen has been rendered and inspected in this workspace. Layout, contrast, small-screen overflow
and accessibility labels were reviewed from source only. The map camera fix in particular was
verified as logic (unit tests), not as a picture.

## 13. Hardware checklist is still the gate

`DEVELOPMENT_STATUS.md` ends with a 12-step physical-device checklist. Until those steps have been
executed on at least two (ideally three) Android phones, RESQNET should be treated as a prototype for
field trials, not as an emergency tool.

## Limitations added with the 2026-12-09 UI and detection pass

- **Same-name candidates.** Two unverified phones with the identical, non-generic Bluetooth name can
  be merged into one row until a handshake separates them by device id. Generic names ("Bluetooth
  device") are never merged.
- **Map tiles.** The tile map still comes from OpenStreetMap and downloads tiles when a network
  happens to exist. The coordinate list is the offline presentation and is the default when the
  phone reports no internet. Messaging never depends on the map.
- **`INTERNET` permission.** Kept on purpose: Android requires it to open any socket, including the
  local TCP socket inside a Wi-Fi Direct group. It grants no server access; the app has no HTTP
  client.
- **Bonded Bluetooth devices.** They appear under "Paired phones · range not confirmed" and can be
  dialled, but their presence is not evidence that they are nearby. Only a completed handshake makes
  them verified.
- **Two-phone behaviour is still untested in this round.** The Bluetooth and Wi-Fi Direct broadcasts
  are now received (Android 13+ was dropping them), the engine now restarts a stopped transport on
  "Scan now", and Bluetooth re-enable now reopens the listening socket. None of that has been run
  against a second real phone yet: no phone was attached (`adb devices` empty). Discovery, handshake,
  relay, acknowledgement and stale-device expiry over the air remain unverified until the two-phone
  guide is run.
- **Chat crash on the user's phone is not reproduced.** The chat screens were driven on an Android 13
  emulator (empty list, broadcast conversation, send, rotation) without a crash, and no phone was
  attached to capture the real stack trace. The crash-capable paths were removed anyway: the route
  argument is encoded and has a default, a database read error becomes a banner, the scroll index is
  clamped, and a peer outside the local directory is labelled. If a crash still happens, the logcat
  stack trace from the phone is needed to find the remaining cause.

## Limitations added on 10 December 2026

- **Bluetooth discovery needs discoverable mode.** A scan only sees a phone that is discoverable.
  The Nearby screen can request it for 300 seconds (Android's maximum), and the other phone must
  allow it. There is no background discoverable mode: it can not be renewed automatically.
- **Location is optional now.** The mesh starts with the nearby-device permissions only. SOS and
  location messages still need location permission and a GPS fix, and they say so when it is
  missing.
- **Five screens are unreachable.** Map, Rescue, Safety, Broadcast and Mesh status are no longer in
  the navigation. The code and the services stay in the project, so they can be restored, but a
  feature behind them can not be reached from the UI.
- **Two-phone behaviour is still untested.** No phone was attached for this round.

## Limitations added on 11 December 2026

- **Wi-Fi Direct BUSY is recovered, not eliminated.** The framework still allows one operation at a
  time. The app now waits, cancels and retries once, and tells the user what is running; a device with
  a persistent group left by another app can still refuse a new search until Wi-Fi is toggled.
- **Bluetooth pairing needs both users.** An unpaired phone now triggers a pairing request, but the
  other person must accept it. Until then no RFCOMM link is possible.
- **Discoverable mode is still limited to 5 minutes.** Android does not allow a longer window or a
  background renewal, so the receiving phone must tap "Make this phone discoverable · 5 min" again
  after it expires.
- **No second phone was available on 11 December 2026.** Everything that needs two radios on two
  phones — discovery of one RESQNET phone from another, handshake, message delivery, ACK, queued
  retry after reconnect, SOS delivery and A→B→C relay — is NOT VERIFIED.

## Limitations added later on 11 December 2026 (online/offline round)

- **Online delivery does not exist.** No backend, API, push service or cloud dependency is in the
  project, and none was invented. Internet is detected and shown honestly, but messages always
  travel over Bluetooth or Wi-Fi Direct. `ONLINE_BACKEND.md` lists what a backend would need and the
  three options that need the owner's approval.
- **A validated internet connection does not make the mesh better.** It is reported only. That is a
  product decision, not a bug, and it is visible on Home.
- **Radio recovery is periodic, not instant.** A radio that comes back is retried at most once per
  60 s by the scheduler loop, so a link can restart up to a minute after the permission or adapter
  returns.
- **Lost-ACK repair is bounded.** A duplicate is acknowledged again, but the acknowledgement row for
  one envelope is only queued once at a time; if several ACKs are lost in a row the sender still
  fails the message at its expiry time (12 h for chat, 24 h for SOS) and the user sees FAILED.
- **No second phone was available for the online/offline round either.** Automatic switching between
  transports, store-and-forward after a disconnect, ACK handling and relay are NOT VERIFIED on real
  radios. Only unit tests and one-phone checks exist.

## Limitations added later on 11 December 2026 (Option A pass)

- **Internet is never used for delivery.** Option A is final for this build: there is no backend and
  no online client. A working internet connection adds no path, no speed and no range. It is measured
  for diagnostics only and no longer shown on Home.
- **Wi-Fi Direct range is not guaranteed.** The app does not promise a distance. Real range depends on
  the phones, obstacles and radio interference, and it was not measured without two devices.
- **Home "Last activity" covers this app session only.** The counter is in memory, so an app restart
  shows "No message activity yet" even when older messages exist in the database.
- **Two-phone and three-phone behaviour is still untested.** No phone was attached on 11 December
  2026. Discovery, handshake, delivery, ACK, queued retry, SOS reception and relay are NOT VERIFIED.
- **Discoverable mode still expires after 5 minutes** on Android, and the app cannot renew it in the
  background.

## Limitations added on 13 December 2026 (device-report pass)

- **No new physical verification.** The one attached adb transport stayed `offline` during the whole
  pass. The discovery-count fix, the accessory filter, the Wi-Fi-off state, the mesh mode label and
  the Home banner were compiled and unit-tested, but not seen on a phone.
- **Bluetooth Classic still needs OS-level pairing.** Android does not let an app open an RFCOMM
  socket to an unpaired phone. The app starts the pairing request itself and waits up to 25 s, but
  the user must accept the prompt on both phones, and Android may refuse pairing to a phone that is
  not discoverable.
- **A bonded device is not a nearby device.** The paired list is kept separate and now contains only
  devices that can run RESQNET; range is never implied by it.
- **Name-based accessory filtering is a heuristic.** An accessory with an unusual name and a
  Bluetooth class of MISC can still be listed as a candidate. The authenticated handshake still
  decides whether a link is a RESQNET peer, so such a device cannot become a peer.
- **Wi-Fi Direct needs the Wi-Fi radio on.** The app now says so, but it does not switch Wi-Fi on
  for the user. On some phones Wi-Fi Direct also needs location services for discovery.
- **Wi-Fi Direct BUSY can still occur.** One retry is made after the framework finishes its previous
  operation; on a very slow stack the user may have to press Search again.

## Limitations added on 13 December 2026 (location map stage)

- **Not yet seen on a phone.** The map screen, the map pin, the distance block, the SOS actions and
  the clipboard/intent behaviour compile and their rules are unit-tested, but no screen was viewed
  and no tap was performed on a device.
- **No packaged offline tile store yet.** The map draws only tiles that osmdroid already cached on
  this phone. There is no "download this area" button and no bundled map archive; that is Stage 2.
  With no cached tiles the screen shows the coordinate view, which needs no map data.
- **Distance is straight-line only.** No road or walking route, no turn-by-turn guidance and no
  terrain or obstacle correction. Walking distance would need offline road data, which the app does
  not have.
- **Bearing is the initial great-circle bearing.** It is a compass direction, not a live compass
  reading, and it is hidden when the two positions are within a few metres.
- **Both fixes must exist for a distance.** If the receiver has no permission, no GPS fix or
  location services off, the distance says it cannot be calculated. It is never estimated.
- **Freshness uses the reported fix time.** If the two phones' clocks disagree, a fresh fix can be
  shown as old; a fix stamped in the future is reported as "Fix time unknown" instead of current.
- **External map apps may need internet.** RESQNET hands the coordinates over as a `geo:` intent. If
  the chosen map app downloads its own tiles, that app needs a connection; RESQNET does not.

## Limitations added on 13 December 2026 (offline map packs)

- **Not yet seen on a phone.** The Offline Maps screen, the area-selection map, the download
  progress, the import/export pickers and the MBTiles rendering compile and their pure logic is
  unit-tested, but no screen was viewed and no file was downloaded on a device.
- **Map data comes from the public OpenStreetMap tile service.** A download needs internet and is
  deliberately slow (one request at a time, about 10 per second, with a `User-Agent`). It is limited
  to 25,000 tiles and about 500 MB per pack. Respect the OpenStreetMap tile usage policy: download
  only the area you need.
- **Downloads run only while the app process is alive.** Progress and the partial file are kept, so
  a paused or interrupted download can resume, but there is no background download service. If
  Android kills the app, the pack stays incomplete until the user resumes it.
- **Only MBTiles and osmdroid SQLite archives are used.** Tiles are stored as downloaded PNG/JPEG
  images in an MBTiles file. There is no vector map, no routing data and no terrain data.
- **An imported pack is trusted only after checks.** The app checks the SQLite header, tables,
  metadata, bounds, zoom range, tile count and a sample of image headers. It cannot prove that the
  map content itself is correct or current.
- **A missing area stays blank.** With a pack installed the map shows only tiles inside that pack and says
  "Offline map data is unavailable for this area". It never draws invented streets or labels.
- **Live location sharing is a prototype.** Updates go over the existing encrypted chat envelope at
  most once a minute and only after about 25 m of movement. It stops when sharing is switched off.
  It has not been tested on real radios, and it needs a connected peer or relay.
- **Distance and direction are still straight-line only.** Uncertainty is the sum of the two
  reported accuracies, shown as a warning, not a statistical confidence interval.

## Limitations added on 13 December 2026 (Stage 2 audit)

- **Tile download is off in this build.** The public OpenStreetMap tile servers forbid offline and
  bulk downloads, so the downloader no longer uses them. Map packs come from the import path until a
  provider with an offline licence is configured in the build.
- **No provider is configured.** `MapProviders.downloadSource` is null, so a new download cannot
  start. The screen says this and points to import. Choosing a paid provider is a licensing decision
  that has not been made.
- **Live markers are held in memory.** `LiveLocationTracker` keeps the latest fix per device only
  while the process lives. After a restart the markers are gone until the other device sends again.
- **A live update cannot be recalled.** Turning sharing off stops further updates. The last marker
  on the other phone becomes "no recent update" after 2 minutes and disappears after 10. Nothing is
  sent to delete it at once.
- **Migration and offline-tile tests ran on an emulator, not on a phone.** On 13 December 2026 all
  23 instrumented tests passed on the `resqnet-a33` emulator (Android 13). That proves the database
  and the tile reading. It proves nothing about Bluetooth, Wi-Fi Direct, GPS or battery use.
- **The map zoom range is not limited to the pack range.** osmdroid reports the platform range
  (0 to 29) for an offline provider. The app shows and checks the pack's own range, but the user can
  zoom past it and see a scaled tile or a blank area.
- **A pack damaged outside the app is not deleted.** If a file is corrupted after import, the map
  refuses it (SQLite header check) and shows the no-data message, but the catalog row stays until
  the user deletes the pack and imports it again.
- **An interrupted import was not tested.** The copy goes to a `.part` file and is renamed only after
  the checks pass; a process death in the middle should leave only a partial file, but this was not
  exercised on a device.
