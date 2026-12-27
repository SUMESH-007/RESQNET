# RESQNET — physical-device test report

Date: 2026-12-20
Build tested: `app/build/outputs/apk/universal/debug/app-universal-debug.apk`

Only **one** physical phone was attached to this computer during this session:

| Phone | Model | Android | Serial | State |
| --- | --- | --- | --- | --- |
| Phone A | Nothing A142 | 17 (API 37) | `adb-00055342L003063-9aEbmC._adb-tls-connect._tcp` | Connected, USB/Wi-Fi ADB |
| Phone B | — | — | — | **Not connected** (`adb devices` and `adb mdns services` showed no second device) |

Because Phone B was not available, no two-phone radio test and no outdoor GPS test was run.
Every item that needs two phones or real movement is marked **NOT TESTED**. It is not marked
PASS and it is not marked FAIL.

## Result summary

| # | Test | Status | Evidence |
| --- | --- | --- | --- |
| 1 | Verify universal APK and SHA-256 | **PASS** | See "APK verification" below |
| 2 | Install on two different physical phones | **NOT TESTED** (Phone A: PASS, Phone B: not connected) | Phone A install succeeded; Phone B could not be tested |
| 3 | Outdoor GPS fix and actual accuracy | **NOT TESTED** | No outdoor test was done |
| 4 | SOS from Phone A to Phone B without internet | **NOT TESTED** | Phone B not connected |
| 5 | Phone B receives updated coordinates when Phone A moves | **NOT TESTED** | Phone B not connected |
| 6 | Victim and rescuer markers on the offline map | **NOT TESTED** | Phone B not connected; no live fix on a physical phone |
| 7 | Bluetooth and Wi-Fi Direct reconnection | **NOT TESTED** | Phone B not connected |
| 8 | Background tracking with screen locked | **NOT TESTED** | No outdoor GPS fix and no physical tracking run |
| 9 | GPS disabled and poor GPS accuracy | **NOT TESTED** | No physical tracking run |
| 10 | Emergency cancellation and tracking termination | **NOT TESTED** | No physical SOS tracking run |

No test in this report is marked **FAIL**. No two-phone or outdoor test was attempted.

## 1. APK verification — PASS

| Item | Value |
| --- | --- |
| File | `app/build/outputs/apk/universal/debug/app-universal-debug.apk` |
| Size | 168,589,177 bytes |
| SHA-256 | `e58bde34f8a30b26ed68b7315a1b45d6d73dab8aa73797f56290765e6277a4d8` |
| Package | `com.resqnet.release` |
| Version | 1.0.0 (versionCode 1) |
| minSdk / targetSdk | 24 / 37 |
| Signing certificate SHA-256 | `f6fd27b062b78c5720664c4269b5fdd3325d67173c00f873ff2a91125b7d1762` (project debug key) |
| Signature check | `apksigner verify --print-certs` succeeded |

This hash is for the rebuild that contains the fused-provider timeout fix described below.
The earlier APK (`bd27df19…`) was replaced by this build.

Declared permissions checked on the installed app:

- `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `FOREGROUND_SERVICE_LOCATION`
- `ACCESS_BACKGROUND_LOCATION` is **not** requested

## 2. Install on physical phones

### Phone A — PASS

- `adb -s <Phone A> install app-universal-debug.apk` → `Success` (exit code 0).
- `com.resqnet.release` version 1.0.0 is installed next to the existing `com.resqnet.dev`.
  `com.resqnet.dev` and its data were not touched.
- App launched to `com.resqnet.release/com.resqnet.MainActivity`, process stayed alive, and the
  crash log buffer was empty. The app was then force-stopped.

### Phone B — NOT TESTED

No second physical phone was connected. Connect Phone B and run:

```bash
adb -s <phone-B-serial> install app/build/outputs/apk/universal/debug/app-universal-debug.apk
adb -s <phone-B-serial> shell dumpsys package com.resqnet.release | grep versionName
```

Expected: `Success`, version 1.0.0, same certificate as Phone A.

## Fused-location inspection and GPS fallback

The app does **not** use the Google Play Services fused-location API. There is no
`play-services-location` dependency.

- On Android 12+ (API 31+), `LocationProvider` checks whether `LocationManager` lists a provider
  named `fused`. If yes, it asks that platform provider first through `LocationManager`.
  On the attached phone, `dumpsys location` shows this provider is backed by Google Play Services
  (`com.google.android.gms[fused_location_provider]`).
- If the `fused` provider is absent (for example a phone without Google services), or the app does
  not have precise location, or the fused request fails or times out, the app asks the standard
  Android `LocationManager` providers: `gps`, then `network`.
- Approximate-only permission never asks `gps` or `fused` (avoids a `SecurityException`).
- Every fix request has a bounded timeout, and the newest cached fix is returned when no request
  answers. No position is invented.

Change made during this inspection: the fused provider used to get the entire timeout window.
If it never answered, the GPS fallback was never asked. The fused provider now gets at most half
of the remaining window while another provider is still waiting, and the last provider gets the
rest. This is implemented in `LocationRequestRules.providerBudgetMs` and used by
`LocationProvider.currentLocation`.

Checks run:

- `LocationRequestRulesTest`: 13 tests, 0 failures — includes fused-first order, fused rejected
  with approximate permission, and the timeout split.
- All `com.resqnet.location.*` unit tests: 127 tests, 0 failures, 0 skipped.
- `:app:assembleUniversalDebug`: BUILD SUCCESSFUL.

**NOT TESTED on a physical phone:** actual fix capture through `fused`, fallback to `gps` when
fused does not answer, and accuracy values outdoors. Unit tests cover the rules only. The phone
was not taken outdoors and the app was not granted location permission during this session.

## How to finish the remaining tests

1. Connect Phone B (USB or wireless ADB) and confirm it with `adb devices -l`.
2. Install the same APK on both phones (hash above).
3. Grant Nearby devices, Notifications, and precise Location on both phones.
4. Follow `TWO_PHONE_TEST_GUIDE.md` sections 2–9 and `DEVICE_TEST_CHECKLIST.md` sections 5–9
   for items 3–10. Use airplane mode with Bluetooth and Wi-Fi turned on manually for item 4.
5. For item 3, go outdoors with a clear sky view and record the shown accuracy in metres.
6. For item 8, raise SOS on Phone A, lock the screen, walk about 50 m, and check the update on
   Phone B plus the foreground notification on Phone A.
7. For item 9, switch GPS off during tracking, then move Phone A to a spot with poor sky view.
   Expected: "GPS signal lost — last known location is kept"; last coordinates stay shown.
8. For item 10, cancel SOS on Phone A. Expected: tracking notification disappears, updates stop,
   and Phone B shows the alert as cancelled.

Record the observed values, times, phone models, and any error text. A test is PASS only when it
was seen on the phones.
