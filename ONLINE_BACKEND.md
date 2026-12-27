# Online transport — decision and finding

Status: **DECIDED — Option A: fully offline, no backend.** The project owner selected this option
on 11 December 2026. No online transport is implemented, and none will be added. RESQNET must work
the same with or without public internet. The rest of this document is kept as the record of the
finding and of the infrastructure that would be needed if that decision is ever reversed.

## What the code review found

The whole application is local-first and offline-first:

- The only two `MeshTransport` implementations are `BluetoothTransport` (RFCOMM) and
  `WifiDirectTransport` (TCP inside a Wi-Fi Direct group).
- `app/build.gradle.kts` has no HTTP, WebSocket, push or cloud dependency. There is no Retrofit,
  OkHttp, Ktor, Firebase or Google Play Services messaging client.
- No source file contains a server URL, an API key, an account id or a socket endpoint.
- `MeshConstants.WIFI_DIRECT_PORT` (8988) is a local peer port inside a P2P group, not a server.

So RESQNET has no backend to integrate, and its messages cannot travel over the internet today.
That is a product gap, not a bug. The app must not pretend otherwise: Home says "no online backend
is configured" when internet is present, and the mesh banner never shows an online route.

## What would be required to add online delivery

1. **A message relay service** that accepts an authenticated envelope, stores it until the
   recipient fetches it, and returns an acknowledgement. RESQNET already has the message format:
   `MeshEnvelope` with an Ed25519 origin signature, an X25519 session identity and AES-GCM content
   protection. The service must treat the envelope as opaque and verify the signature; it must not
   hold the content key.
2. **Device registration and lookup.** A stable device id (`DeviceIdentity.deviceId`) and public
   key already exist on each phone. The backend needs a directory from device id to public key, and
   a per-device authentication token. This is not implemented and cannot be invented locally.
3. **A TLS endpoint with a pinned certificate or a public CA**, plus a queue with a TTL that
   matches `MeshEnvelope.expiresAt`.
4. **A push or poll path** so a phone learns about a waiting envelope. Polling is simpler and needs
   no Google account; push (FCM) is faster but adds a Google dependency and is unavailable without
   Google Play Services.
5. **A retry and dedupe contract.** The outbox already retries with backoff and the receivers
   already suppress duplicate envelope ids, so the online client only has to be idempotent on
   `envelope.id`.
6. **A privacy decision.** A relay sees metadata: who talks to whom and when. This must be accepted
   explicitly, because the offline design exposes no such metadata to a third party.

## Decision recorded

| Option | Meaning | Status |
| --- | --- | --- |
| **A. No backend** | RESQNET stays a local mesh application. Internet is not used for delivery. | **SELECTED** |
| B. Self-hosted relay | The owner provides a server and URL; the client sits behind `MeshTransport`. | Not selected |
| C. Third-party messaging service | Owner-chosen provider and credentials. | Not selected |

Consequences of Option A, as implemented:

- No HTTP, WebSocket, push, cloud or hosting dependency exists in the project.
- No endpoint, key, account or "online delivered" state exists in the app.
- The `INTERNET` permission stays because Android local sockets and Wi-Fi Direct need it. It does not
  authorise internet messaging.
- Internet availability is measured for diagnostics only. It does not enable, disable or change any
  message, SOS, acknowledgement or relay operation.
- Home shows the mesh state only. A working internet connection adds no delivery path and changes no
  wording, so the screens look and behave the same offline and online.
