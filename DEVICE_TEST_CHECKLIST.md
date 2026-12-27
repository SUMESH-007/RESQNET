# RESQNET — Two-phone test checklist

Status: **NOT RUN on two phones**. One physical phone (Nothing A142, Android 17) was connected on
2026-12-20: the universal APK installed and launched on it. No second phone and no outdoor GPS
test was available. See `PHYSICAL_DEVICE_TEST_REPORT.md` for the PASS / FAIL / NOT TESTED report.
The steps below are prepared, not passed. Fill in the result column with what you see, and put the
date and time.

Use the APK `app/build/outputs/apk/universal/debug/app-universal-debug.apk` (package
`com.resqnet.release`) for this checklist.

Use two real Android phones with Bluetooth, Wi-Fi Direct and GPS. Do not use the emulator: it has
no Bluetooth radio, no Wi-Fi Direct and no real GPS.

Phones: A = ______________, B = ______________  Date: ____________

## 1. Install the build

| # | Step | Expected | Result |
|---|------|----------|--------|
| 1.1 | Copy `app/build/outputs/apk/dev/debug/app-dev-debug.apk` to both phones and install it. | The app starts and shows the RESQNET start screen. | |
| 1.2 | Build the same commit on both phones (same APK file). | Both phones show version 1.0.0. | |
| 1.3 | Check that the certificate is the same on both: `apksigner verify --print-certs app-dev-debug.apk`. | SHA-256 starts with `f6fd27b062b78c57…`. | |

Both phones must run the same package id (`com.resqnet.dev`) and the same signing certificate,
or the encrypted handshake fails.

## 2. Permissions (Settings → Apps → RESQNET → Permissions)

| # | Step | Expected | Result |
|---|------|----------|--------|
| 2.1 | Allow Nearby devices (Bluetooth, API 31+), Location, and Notifications on both phones. | All three are allowed. | |
| 2.2 | Allow precise location ("Use precise location"), not only approximate. | The location screen shows accuracy in metres. | |
| 2.3 | Turn Bluetooth on and turn location (GPS) on, on both phones. | The home screen status is not "Bluetooth off" or "Location off". | |
| 2.4 | Open Home → Walkie-talkie and allow the microphone when asked. | The screen shows a peer selector and no permission warning. | |

## 3. Profiles and trust

| # | Step | Expected | Result |
|---|------|----------|--------|
| 3.1 | Create a profile on each phone with a different name ("Phone A", "Phone B"). | Both profiles are created. | |
| 3.2 | Bring both phones within 5 m and wait up to 2 minutes. | Each phone lists the other under nearby devices. | |
| 3.3 | Connect them and check the trust prompt. | The safety number matches on both phones. | |
| 3.4 | Accept trust on both phones. | Both peers show as trusted. | |

## 4. Bluetooth messaging

| # | Step | Expected | Result |
|---|------|----------|--------|
| 4.1 | Turn Wi-Fi off on both phones. Keep Bluetooth on. | Bluetooth link stays up. | |
| 4.2 | Send a chat message from A to B. | B shows the message with A's name. | |
| 4.3 | Send a message from B to A. | A shows the message. | |
| 4.4 | Repeat with Bluetooth off and Wi-Fi Direct on. | Messages still arrive (Wi-Fi Direct). | |

## 5. GPS fix

| # | Step | Expected | Result |
|---|------|----------|--------|
| 5.1 | Go outside with a clear view of the sky. Open the map screen on A and press refresh. | A shows its own marker and an accuracy value in metres. | |
| 5.2 | Check the accuracy band (Good ≤10 m, Moderate ≤30 m, Poor >30 m). | The band matches the shown accuracy. | |
| 5.3 | Wait 2 minutes with no new fix. | The screen says the fix is the last known fix, with its age. | |

## 6. Offline map: import and render

| # | Step | Expected | Result |
|---|------|----------|--------|
| 6.1 | Copy a valid `.mbtiles` file (for example a regional OpenStreetMap extract) to phone A. | The file is on the phone. | |
| 6.2 | Open Offline Maps → "Import a map pack file (.mbtiles)" and pick the file. | The screen says the pack was imported and checked. | |
| 6.3 | Look at the pack card. | Status is "Ready offline", tiles are "N of N", and "Checked and ready to use offline" is shown. | |
| 6.4 | Turn Wi-Fi and mobile data **off**. | The phone is offline. | |
| 6.5 | Press "Open map" on the pack. | Map tiles are visible at the pack's zoom levels. | |
| 6.6 | Pan outside the imported area. | The map says "Offline map data is unavailable for this area…". No invented streets appear. | |
| 6.7 | Check the bottom of the map screen. | Attribution and licence text is visible. | |
| 6.8 | Delete the pack. | The pack disappears from the list and its file is gone. | |
| 6.9 | Try to import the same file again after importing it once. | The app refuses it with "This map pack is already installed." | |
| 6.10 | Try to import a text file renamed to `.mbtiles`. | The app refuses it and keeps the installed packs. | |

There is no working download button in this build. The button reads "Download unavailable" and the
screen explains why: OpenStreetMap community tile servers do not allow offline or bulk downloads.

## 7. Live location

| # | Step | Expected | Result |
|---|------|----------|--------|
| 7.1 | On A, open the map and turn live location sharing on. | A says live sharing is on. | |
| 7.2 | On B, open the map. | B shows one marker labelled with A's name. | |
| 7.3 | Walk 30 m with A. | A's marker on B moves. No second marker for A appears. | |
| 7.4 | Stand still for 3 minutes on A, then look at B. | A's marker on B is labelled "no recent update" after 2 minutes. | |
| 7.5 | Turn live sharing off on A. | A stops sending; A's marker on B stays until it ages out. | |
| 7.6 | Wait 10 minutes with sharing off. | A's marker is removed from B's map. | |
| 7.7 | Check B's chat list. | No "Live location" chat rows appear. | |

## 8. SOS location sharing

| # | Step | Expected | Result |
|---|------|----------|--------|
| 8.1 | On A, raise a test SOS with a location and a description. | A shows the red SOS screen. | |
| 8.2 | On B, look at the map and the SOS list. | B shows the SOS marker at A's position, with the category and A's name. | |
| 8.3 | On B, acknowledge the SOS. | A shows the acknowledgement. | |
| 8.4 | On A, cancel the SOS. | B marks it cancelled. The marker does not claim a current position afterwards. | |

## 9. Disconnection and stale markers

| # | Step | Expected | Result |
|---|------|----------|--------|
| 9.1 | Turn B off (or turn off Bluetooth and Wi-Fi on B). Wait 2 minutes. | A shows the peer as disconnected and its live marker as stale. | |
| 9.2 | Wait 10 minutes. | B's live marker disappears from A's map. | |
| 9.3 | Queue a message on A while B is off, then start B. | The queued message is delivered when the link returns. | |

## 9A. Walkie-talkie voice (live, one hop)

Use the same two phones, already linked in Nearby devices. Keep both within 5 m.

| # | Step | Expected | Result |
|---|------|----------|--------|
| 9A.1 | Open Home → Walkie-talkie on A. | "No device connected" if no link; the status never says Ready without a link. |
| 9A.2 | Connect A and B first, then open Walkie-talkie on both. | Each phone lists the other and shows "Ready" with the transport name. |
| 9A.3 | Press and hold PTT on A and speak for 5 seconds. | A shows "Transmitting" and a moving audio level. B shows "Receiving" and you hear A. |
| 9A.4 | Release PTT on A. | A stops transmitting at once; B stops receiving within about 1 second. |
| 9A.5 | Hold PTT on A and, at the same time, hold PTT on B. | Only one phone transmits; the other is refused with "… is talking". The two voices never overlap. |
| 9A.6 | Press PTT on B and speak. | A hears B. |
| 9A.7 | Walk 10 m away with B. | Voice still plays or the phone reports the frames dropped; no crash. |
| 9A.8 | Turn B's Bluetooth/Wi-Fi off during a transmission. | A stops transmitting and shows "Connection lost, transmission stopped". |
| 9A.9 | Turn the microphone permission off for the app, then open Walkie-talkie. | The screen explains the permission and offers "Allow". No transmission starts. |
| 9A.10 | Leave the Walkie-talkie screen while holding PTT, then check the microphone indicator. | The microphone is released; no recording continues in the background. |
| 9A.11 | Check the chat list on both phones after using voice. | No voice entries appear in chat. Voice is never stored as a message. |
| 9A.12 | Put a third phone 100 m away with no link to A or B, then talk. | No voice arrives on the third phone. Voice is one direct hop and is never relayed. |

Voice is expected to work over Wi-Fi Direct and over Bluetooth Classic RFCOMM. If Bluetooth voice is
choppy on a phone, note the phone model and the transport used: RFCOMM throughput varies by device.

## 9B. The Phone 1 defects (chat crash, location, map)

Run these first on Phone 1, the phone where chat crashed. They need one phone only.

| # | Step | Expected | Result |
|---|------|----------|--------|
| 9B.1 | Settings → Apps → RESQNET → Permissions → Location → choose **Approximate only**. Then open Chats → Broadcast, then open a direct chat. | The chat opens. The app does not close. | |
| 9B.2 | In that chat, tap the location button with no message typed. | Either a location message is sent, or a red banner explains the exact reason. The app never freezes and never closes. | |
| 9B.3 | Wait 15 seconds after tapping it. | The button works again. The screen never stays on "Locating…" for more than about 15 seconds. | |
| 9B.4 | Without any map pack installed, open Home → SOS → Situation map. | You see a coordinate view, the text "Offline map data is unavailable for this area", and no empty grey grid. | |
| 9B.5 | In list mode, check the top of the screen. | The banner and the rows do not overlap. No text is drawn on top of other text. | |
| 9B.6 | Tap a shared location in a chat. | The location screen opens on the coordinates (no blank map) and the last line is above the gesture bar. | |
| 9B.7 | Give the app precise location and go outside, then send a location message. | The coordinates match the real place, with accuracy and "Fresh". | |
| 9B.8 | Turn the phone's internet off (airplane mode plus Wi-Fi off is not needed; just disable mobile data and Wi-Fi). Repeat 9B.4 and 9B.7. | Same result. The map never contacts a tile server. | |
| 9B.9 | If the app closes at any point, open Settings → Diagnostics. | A report is listed. Tap "Copy crash report" and send the text. It names the class and the line. | |

## 10. Record the outcome

| # | Item | Result |
|---|------|--------|
| 10.1 | Any crash or error message (with the screen name) | |
| 10.2 | Logcat file: `adb logcat -d > phone-log.txt` from each phone | |
| 10.3 | Live events in the app log: `LIVE_LOCATION_RECEIVED`, `LOCATION_REJECTED` | |

Do not mark an item as passed if you did not see the expected result on a real phone.
