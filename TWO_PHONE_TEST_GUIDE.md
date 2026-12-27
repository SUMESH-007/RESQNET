# RESQNET — two-phone test guide

This guide tests RESQNET between two real Android phones, with no internet.
Every step tells you what you must see. Do not write "works" unless you saw it.

The app has four destinations only: **Home**, **Nearby**, **Chat**, **SOS**.
Bluetooth and Wi-Fi Direct are inside **Nearby**. Profile and Settings are the icons in the
Home header.

## 0. What you need

| Item | Value |
| --- | --- |
| Two Android phones | Android 7.0 (API 24) or newer, both **Android** (iOS cannot join) |
| App build | `app/build/outputs/apk/universal/debug/app-universal-debug.apk` (package `com.resqnet.release`) |
| Same network passphrase | Home → gear icon (**Settings**) → "Mesh network passphrase", identical on both phones |
| Optional | A third phone for relay tests |

Install on both phones:

```
adb -s <phone-A-serial> install app/build/outputs/apk/universal/debug/app-universal-debug.apk
adb -s <phone-B-serial> install app/build/outputs/apk/universal/debug/app-universal-debug.apk
```

`com.resqnet.dev` installs next to `com.resqnet`. It has its own database and its own
Android Keystore key. The production app and its data are not touched.
`com.resqnet.release` (the universal APK) installs next to both and uses its own data too.

## 1. First run on each phone

1. Open **RESQNET** (`com.resqnet.release`).
2. Read the onboarding pages, then create a local profile: name, role, 4–8 digit PIN.
3. Log in with the PIN.
4. Grant the nearby-device permissions when the banner asks. On Android 13 and newer these are
   "Nearby devices" permissions only; location is separate and optional.
5. Grant location permission only if you want SOS coordinates.

Expected: white background, dark text, red SOS button on Home, and four tabs at the bottom.
With no peer, the mesh pill says **Searching** and the queue is empty.

## 2. Make both phones ready

1. Both phones: turn **Bluetooth on** in Android settings.
2. Pair the two phones once in Android settings (PIN or "pair" dialog). Bluetooth Classic needs
   pairing before RESQNET can open its socket.
3. Both phones: open RESQNET and stay on the **Nearby** tab.

## 3. Bluetooth test (phone A ↔ phone B)

Preparation: a Bluetooth scan only sees a phone that is **discoverable**. Android keeps phones
hidden by default.

1. Phone B: **Nearby** → **Make this phone discoverable · 5 min** → allow it.
2. Phone A: **Nearby** → **Scan now**.
3. Look at phone A under **Discovered nearby**.

Expected:
- Phone B appears once, with a Bluetooth badge and "Found · handshake not completed".
- Phone B is **not** listed under "Connected now" yet.
- Earbuds, speakers, keyboards and iPhones do not appear as connectable devices.
- If phone B was not discoverable, it does not appear. That is the expected, honest result.

4. Phone A: tap **Connect**.
5. Wait up to 15 seconds.

Expected on success:
- The device moves to **Connected now** and shows "Connected", a device id and a handshake time.
- Phone B sees phone A as a connected peer within a few seconds.
- If the passphrases differ, the link fails with a handshake message and no device is shown as
  connected.

If Bluetooth does not find the other phone, use Wi-Fi Direct (section 4) and write down the exact
message the Bluetooth card shows.

## 4. Wi-Fi Direct test

1. Both phones: leave Bluetooth connected or turn Bluetooth off — either is valid.
2. Phone A: **Nearby** → **Wi-Fi Direct** card → **Search again**.
3. Phone B: the same.
4. Phone A: **Scan now**, then tap **Connect** on the phone that appears with a Wi-Fi Direct badge.
5. Accept the system group-formation dialog if it appears.

Expected:
- The Wi-Fi Direct card moves through "Forming a group with …" → "Connecting to group owner …"
  → **Connected**.
- A formed group alone is never shown as connected: the row only moves to "Connected now" after
  the handshake.

## 5. Message test, both directions

1. Phone A: **Chat** tab → tap phone B (or the **Broadcast message** card) → send "A to B test 1".
2. Expected on A: the bubble shows **Sent** (handed to a peer) and changes to **Delivered** only
   after phone B acknowledges.
3. Expected on B: the message arrives within a few seconds with sender name and time.
4. Repeat from B to A: "B to A test 1".
5. Reopen the conversation and rotate the phone. Expected: the history is still there and the app
   does not close.

Broadcast test:

1. Phone A: **Chat** tab → **Broadcast message** → send "all stations".
2. Expected: phone B shows it in the Chat tab under "Broadcast channel" and in Notifications.

## 6. SOS test

1. Phone A: **Home** or **SOS** tab → pick a category → tap **Send SOS**.
2. Expected: a confirmation dialog opens first. Nothing is sent before you confirm.

Expected on A:
- A message says the alert was saved and either sent or is pending in the outbox.
- The **Active SOS** card shows the alert id, status, **Delivery** ("Sent" or "Pending in the
  outbox"), and the position line.

3. Expected on B: the SOS appears at once as a notification and in the **SOS** tab / SOS history,
   with coordinates when A had a fix.
4. On A, the delivery line changes to **Delivered** only after B's acknowledgement arrives.
5. Cancel test: tap **Cancel SOS** on A. Expected: B marks the alert **Cancelled** and keeps it in
   history. Nothing is deleted.

## 7. Disconnect, queue, reconnect

1. Turn Bluetooth off on phone B, or walk out of range.
2. On phone A: Chat → send "queued while offline".
3. Expected on A: the bubble shows **Queued**, and Home shows a queued count above zero.
4. Bring phone B back and connect again.
5. Expected: the queued message is delivered automatically within about 15 seconds (retry
   interval), and becomes **Delivered** only after the acknowledgement.
6. Expected: the message appears exactly once on B (no duplicate).

## 8. Discovery and stale-device test

1. Both phones: **Nearby** → **Scan now**. Note that both see each other.
2. Turn phone B's Bluetooth off, or walk more than ~15 m away with doors between you.
3. Wait about 90 seconds. Press **Scan now** again on phone A.

Expected:
- Phone B does not appear under **Discovered nearby**.
- If B had been connected, it moves to **Verified RESQNET devices**, or to **Previously known**.
- Old records never show up as "Discovered nearby".

4. Turn phone B on again and scan: it reappears once (no duplicate row for Bluetooth and
   Wi-Fi Direct for the same phone).

## 9. Airplane-mode test

1. Both phones: enable **Airplane mode**.
2. Then switch **Bluetooth** on manually, and **Wi-Fi** on manually (Android permits both).
3. Do not join any Wi-Fi network. Do not insert a SIM.
4. Repeat sections 3, 5 and 6.

Expected: discovery, chat, SOS and acknowledgements all work, because the transports never use
the internet. Home shows the "OFFLINE MODE" banner and the mesh still reports links.

## 10. What to write down

For each test write:

- Date, phone models, Android versions.
- Which transport (Bluetooth / Wi-Fi Direct).
- What you saw on each phone (a screenshot is best).
- Any failure text shown in the app (it names the reason).
- Whether the message became Delivered, and how long it took.

Unit tests are separate evidence. They prove the routing and crypto rules, but they do not prove
radio behaviour on your phones. Only the steps above do.
