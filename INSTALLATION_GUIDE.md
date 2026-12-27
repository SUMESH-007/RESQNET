# RESQNET — Simple installation guide

RESQNET works phone to phone over Bluetooth and Wi-Fi Direct. It does not need internet, a
mobile network, an account or a server.

**Safety notice:** RESQNET is not an emergency service and cannot call for help. If any phone
network is available, call your local emergency number first. SOS delivery needs another phone
in range with RESQNET installed and running.

## 1. Files in this project

| What | Exact location |
|---|---|
| Development app (package `com.resqnet.dev`) | `app/build/outputs/apk/dev/debug/app-dev-debug.apk` |
| Production app (package `com.resqnet`) | `app/build/outputs/apk/prod/debug/app-prod-debug.apk` |
| Coimbatore offline map | `offline_maps/coimbatore-osm-z10-16.mbtiles` |

Both apps use the same signing certificate as before. You can install an update over the top of
the same app; your database, encryption keys and settings stay in place. Do not uninstall the
app and do not clear its data.

The two packages are separate apps. Install only one on a phone (use the Production APK for
normal use, the Development APK for testing).

## 2. What you need

- Android 7.0 (API 24) or newer phone with Bluetooth and/or Wi-Fi Direct.
- For phone-to-phone tests: two Android phones with RESQNET installed.
- To copy the map: the `coimbatore-osm-z10-16.mbtiles` file (about 138 MB) and free space on the
  phone (the app keeps its own copy, so about 300 MB free is comfortable).

## 3. Install the APK on a phone (no computer needed)

1. Copy `app-prod-debug.apk` (or `app-dev-debug.apk`) to the phone, for example into `Download`.
2. On the phone open **Files** and tap the APK.
3. If Android asks, allow **Install unknown apps** for Files, then go back and tap **Install**.
4. Open **RESQNET**.

To update an existing installation, run the same steps and install the new APK without
uninstalling the old one. Android keeps the existing data.

With a computer and USB debugging, an in-place update is:

```bash
adb install -r app/build/outputs/apk/prod/debug/app-prod-debug.apk
# or for the Dev app
adb install -r app/build/outputs/apk/dev/debug/app-dev-debug.apk
```

`-r` means replace and keep data. Do **not** use `adb uninstall` or `pm clear`.

## 4. First start

1. Read the three introduction pages and tap **Create local profile**.
2. Enter a display name and a 4–8 digit PIN. The profile and PIN stay on this phone only.
3. When the Home screen asks for permissions, tap **Grant** and allow:
   - **Nearby devices** (Bluetooth scan/connect/advertise, Nearby Wi-Fi devices);
   - **Location** — **Approximate** is enough to open Chat and Map; choose **Precise** for a GPS
     fix to attach to SOS and live location;
   - **Notifications** — needed for SOS alerts when the app is in the background or the screen is
     locked;
   - **Microphone** — only for Walkie-talkie.
4. Android 13 and newer: if the notification prompt does not appear, open
   **Home → bell icon → Allow**. For the strongest SOS alert keep the channel
   **SOS emergency alerts** at Urgent (high importance). Android mute, Do Not Disturb and
   restricted notification settings still apply and are never bypassed.

## 5. Add the Coimbatore offline map

1. Copy `offline_maps/coimbatore-osm-z10-16.mbtiles` to the phone, for example into `Download`.
2. In RESQNET open **Home → Tools → Situation map**, then tap **Import map pack**, or open
   **Map → Import map pack**.
3. On **Offline maps**, scroll down and tap **Import a map pack file (.mbtiles)**.
4. Pick `coimbatore-osm-z10-16.mbtiles` and wait a few seconds.
5. The pack must appear as **Coimbatore OSM (z10-16) · Ready offline · Tiles 5645 of 5645**.
6. Tap **Open map**. Inside the Coimbatore area the map draws real streets, buildings, parks,
   water and labels from the file. Outside the pack area the app says that no offline map covers
   the position and still shows the exact coordinates. No map tile is downloaded from the
   internet.

The map data is © OpenStreetMap contributors, under the Open Database License (ODbL) 1.0.

## 6. Connect two phones

1. Install RESQNET on both phones and create a profile on each.
2. **Bluetooth:** pair the two phones once in Android Settings → Bluetooth. In RESQNET open
   **Nearby**, allow **Make this phone discoverable · 5 min** on the phone you want to find, then
   tap **Scan now** on the other phone and tap **Connect**.
3. **Wi-Fi Direct:** open **Nearby** on both phones and tap **Search again**; connect to the
   RESQNET phone that appears.
4. When the link is up, the phone shows **Connected now / Linked** and queued messages and SOS
   alerts are sent automatically. Details for each radio are under **Nearby → Radio details**.

## 7. Try SOS between two phones

1. On Phone A open **SOS**, pick an emergency category, optionally add details, and tap
   **SEND SOS NOW**. Confirm **Send SOS**.
2. Phone A shows a red **SOS SENT** card. If no phone is connected it says
   **SOS SAVED — WAITING FOR CONNECTION** and keeps the alert in the encrypted outbox. A real
   acknowledgement from Phone B is required before it can show delivered.
3. Phone B must vibrate in the pattern short–pause–longer–pause–short, play the short built-in
   alert tone, show a red **RESQNET — SOS EMERGENCY** notification, and show a red emergency
   screen if the app is open. Tap **View Emergency** to open the alert details.
4. The same SOS sent again does not alert a second time. An old SOS does not alert again after
   the app restarts.

If the phone is muted, in Do Not Disturb, or has notifications restricted, Android blocks sound
or vibration and RESQNET follows that setting.

## 8. Keep your data safe

- Update the app in place. Do not uninstall it and do not clear app storage.
- The database is encrypted with a key held by this phone's Android Keystore. If the app is
  uninstalled, the data is cleared, or the phone is factory reset, the database cannot be
  opened again.
- **Settings → Erase local profile** removes the local profile and preferences. Use it only when
  you mean to start again.
- If the app closes unexpectedly, open **Home → Settings (crossed-arrows icon) → Diagnostics**
  and tap **Copy crash report** before sending it for support.

## 9. What is still unverified on real phones

This build was verified by automated tests and on an Android 13 emulator. No physical phone was
connected during the build. Bluetooth and Wi-Fi Direct links between two phones, SOS vibration
and sound on real hardware, locked-screen alerts, GPS accuracy, live location and Walkie-talkie
voice must still be tested on two real phones. See `RESQNET_FINAL_AUDIT_REPORT.md` and
`KNOWN_LIMITATIONS.md` for the full list.
