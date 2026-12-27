# Interview Arena — Android app

A native Android client for Interview Arena, built with **React Native + Expo (SDK 58),
TypeScript and Expo Router**. It talks to the existing Cloudflare Worker API and D1
database — the same backend as the website. There is no second database and no
separate user system.

The product is **subscription-only**: practice, mock interviews, aptitude, coding
reasoning, communication labs, quests, achievements, leaderboards and analytics all
require an active Arena Pro subscription, enforced by the API. The app contains **no
advertising of any kind** — no ad SDK, no ad units, no consent flow.

```
mobile/
├── app.json                 # Android package, icons, expo-iap plugin, build properties
├── eas.json                 # development / preview / production build profiles
├── scripts/
│   ├── generate-assets.mjs  # icon, adaptive icon, splash mark and favicon (no deps)
│   ├── prepare-android.mjs  # local.properties + long-path-safe ninja for Windows
│   └── api-contract.mjs     # end-to-end check of the endpoints the app reads
└── src/
    ├── app/                 # Expo Router routes (file-based navigation)
    │   ├── (tabs)/          # Home · Practice · Arena · Leaderboard · Profile
    │   ├── session/[id].tsx # practice session runner
    │   ├── results/[id].tsx # results, report and review
    │   ├── arena/           # mock interview, aptitude, coding, communication
    │   ├── library/[category].tsx
    │   ├── login.tsx · signup.tsx · forgot-password.tsx · onboarding.tsx
    │   ├── subscribe.tsx    # paywall + Google Play purchase
    │   ├── quests.tsx · achievements.tsx · analytics.tsx
    │   └── settings.tsx · support.tsx · privacy.tsx
    ├── components/          # ui primitives, charts, shared arena panel
    └── lib/                 # api client, auth, billing, theme, formatting
```

## 1. Prerequisites

| Tool | Version used | Notes |
| --- | --- | --- |
| Node.js | 24.x | The unit tests run on `node --test` |
| JDK | 21 | Required to build the Android app |
| Android SDK | platform 37, build-tools 37, NDK 27.1 | Set `ANDROID_HOME` |
| The API | `npm run worker:dev` in the repository root | The app is useless without it |

## 2. Configure the API URL

The Android emulator reaches the host machine at `10.0.2.2`, the default in
`src/lib/api.ts`. Copy the example file and adjust it for your situation:

```bash
cd mobile
cp .env.example .env
```

| Where the app runs | `EXPO_PUBLIC_API_URL` |
| --- | --- |
| Emulator, API on this computer | `http://10.0.2.2:8787` |
| Physical device on the same Wi-Fi | `http://<your-lan-ip>:8787` |
| Deployed Worker | `https://your-worker.workers.dev` |

Everything in `.env` is public — it is inlined into the bundle. Never put secrets there;
Play credentials belong in the Worker.

Android blocks cleartext HTTP by default when `targetSdk` is 28 or higher. Rather than
allowing plain HTTP app-wide, `plugins/withDevNetworkSecurityConfig.js` installs a
network security config that permits cleartext **only** for `10.0.2.2`, `10.0.3.2`,
`127.0.0.1` and `localhost`. A production Worker URL must be HTTPS; every other host
stays TLS-only even in a debug build.

## 3. Run the app

```bash
cd mobile
npm install
npm start              # Expo dev server; press "a" for the connected device/emulator
npm run android        # builds and installs a development build (expo run:android)
```

This app needs a **development build**, not Expo Go: Google Play Billing is a native
module (`expo-iap`). `npm run android` compiles the native project (`expo prebuild`
output in `android/`) and installs it.

## 4. Authentication model

The website uses an HTTP-only cookie. React Native has no dependable cookie jar across
app restarts, so the app uses tokens from the same `auth_sessions` table:

| Token | Lifetime | Storage |
| --- | --- | --- |
| Access token (`Authorization: Bearer`) | 15 minutes | Android keystore (`expo-secure-store`) |
| Refresh token | 30 days, rotated on every use | Android keystore |

Server behaviour (see `worker/mobile.ts`):

- only SHA-256 hashes of both tokens are stored;
- a refresh rotates both tokens and retires the previous access token immediately;
- replaying an already-rotated refresh token revokes the whole device session;
- a password reset or account deletion revokes web and mobile sessions together;
- suspension revokes access and refresh on the next request;
- the CSRF Origin rule is skipped only for Bearer requests and the three bootstrap
  calls (`/api/mobile/auth/signup|login|refresh`), which never read cookies. An
  `Authorization` header never falls back to a cookie session.

The client (`src/lib/api-core.ts`) refreshes proactively before expiry, retries a 401
once, and shares a single in-flight refresh so parallel requests cannot trigger a
second rotation (which the server would read as token theft). Losing the network keeps
the session; only a rejected refresh signs the user out.

## 5. Subscriptions and Google Play Billing

`expo-iap` (Play Billing under the hood) is the only purchase path. Products:

| Plan | Product id | Price |
| --- | --- | --- |
| Monthly | `interview_arena_monthly` | ₹250 / month, recurring from the first month |
| Yearly | `interview_arena_yearly` | ₹1,999 / year (about ₹167 / month) |

Product ids and prices live in D1 `app_config` (`play.monthly_product_id`,
`play.yearly_product_id`, `plan.pro_price_inr`, `plan.pro_intro_price_inr`,
`plan.pro_yearly_price_inr`), so they can change without an app release. The app shows
the **Play-localised price** returned by the store when it is available and never
promises the introductory price — Play decides eligibility.

Purchase flow:

1. `POST /api/billing/verify` receives the Play purchase token from the app.
2. The Worker calls the Google Play Developer API (`purchases.subscriptionsv2.get`)
   with a service-account token (`worker/play.ts`).
3. Only a verified, entitled token writes the D1 entitlement; the purchase token is
   stored as a SHA-256 hash plus a 6-character tail.
4. The app acknowledges the transaction (`finishTransaction`) **after** the server
   confirms it, and refreshes the entitlement.
5. Renewals, holds, cancellations, expiries and refunds arrive on
   `POST /api/billing/rtdn`, are authenticated with `RTDN_SHARED_SECRET`, are
   de-duplicated by Pub/Sub `messageId`, and are re-verified with Google before they
   change anything.

One Play purchase can back exactly one account (unique index on the token hash), and
one account holds one entitlement row. Verifying the same token twice is idempotent.

The paywall is enforced twice: the router sends unsubscribed accounts to `/subscribe`,
and every premium endpoint answers `402 SUBSCRIPTION_REQUIRED`. Hiding a screen is not
access control.

**Local testing without Google credentials:** set `PLAY_FAKE_VERIFIER=true` in the
repository `.dev.vars` (already done for this workspace). Tokens matching
`fake-<state>-<monthly|yearly>[-suffix]` then produce deterministic verification
results (`fake-active-monthly-dev`, `fake-pending-monthly-dev`, …). The flag is ignored
when `ENVIRONMENT=production`, so a deployment can never accept a made-up purchase.

### Play Console setup (required before a real sale)

1. Create the app with application id `com.interviewarena.app` (or change
   `expo.android.package` in `app.json` before the first upload).
2. Monetise → Subscriptions → create `interview_arena_monthly` (base plan monthly,
   ₹250) and `interview_arena_yearly` (base plan yearly, ₹1,999). No introductory
   offer: the monthly plan charges ₹250 from the first month.
3. Settings → API access → link a Google Cloud project, create a service account with
   **Financial data → View financial data** and Play Console **View app information**
   permissions, and paste its JSON into the Worker secret
   `wrangler secret put PLAY_SERVICE_ACCOUNT_JSON`.
4. Configure Real-time Developer Notifications: Pub/Sub topic
   `play-subscriptions`, push subscription to
   `https://your-worker.workers.dev/api/billing/rtdn?secret=<RTDN_SHARED_SECRET>`
   (or use the `x-rtdn-secret` header), and grant Play the publish permission.
5. Upload the signed AAB to a testing track and use Play licence test accounts. The
   purchase flow cannot be verified until this is done — a locally built APK with a
   debug keystore cannot buy real products.

## 6. What a subscription unlocks

Everything interactive: all nine categories, the full question library (including
premium questions), mock interviews, aptitude, coding reasoning, communication labs,
practice sessions and scoring, quests, achievements, leaderboards and analytics.

A signed-in account without a subscription can still reach: the paywall and pricing,
account settings (including sign out and account deletion), the privacy and legal
pages, and the support form. Those endpoints never require a subscription.

There are no ad-free upsells and no advertising: Arena Pro is the only revenue path,
and entitlement is always server-side.

## 7. Tests and checks

```bash
cd mobile
npm run typecheck     # tsc --noEmit (app + unit tests)
npm run test:unit     # token refresh, offline handling, timeout behaviour
npm run check:api     # end-to-end contract check against a running API
npm run export:android# Metro production bundle for Android
```

`npm run check:api` needs the API running (`npm run worker:dev` in the repository
root) and the fake verifier enabled for the local purchase check. It creates a
throwaway account, verifies the paywall blocks it, completes a test purchase, then
drives the real flows — onboarding, session, answers, completion, review, quests,
achievements, leaderboard, analytics, billing, support, refresh rotation, replay
detection and logout — asserting the exact fields each screen reads.

## 8. Android build

### Local build (the verified path in this repository)

```bash
cd mobile
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"   # or your SDK path
npm run prebuild:android                          # generates android/ and prepares the toolchain
npm run build:apk                                 # installable release APK
npm run build:aab                                 # Play Store app bundle
```

Keep the checkout on a short path (for example `C:\arena`). React Native's codegen mirrors
the absolute `node_modules` path under `android/app/.cxx`, and Windows refuses paths
over 260 characters unless long paths are enabled machine-wide; deeper checkouts fail in
the middle of the native build with `clang++: error: no such file or directory: ...RNSStackHeaderSubviewShadowNode.cpp.o`.
`scripts/prepare-android.mjs` measures the longest generated path and warns before the
build starts.

`prebuild:android` runs `expo prebuild --platform android --clean` followed by
`scripts/prepare-android.mjs`, which writes `android/local.properties` and, on Windows,
points the build at a ninja that supports paths longer than 260 characters. That
matters here: React Native mirrors absolute codegen paths under
`android/app/.cxx/.../C_/...`, and the SDK's own CMake 3.22.1 ships ninja 1.10, which
fails with `mkdir(...): No such file or directory`. The script copies the SDK CMake
into `.android-tools/cmake` (git-ignored), drops ninja 1.12.1 beside it and sets
`cmake.dir` — the SDK installation itself is not modified.

Tooling actually used for the verified build:

| Component | Version |
| --- | --- |
| JDK | 21.0.12 |
| Android SDK platform / build-tools | 37 / 37.0.0 (`compileSdk 37`, `targetSdk 36`, `minSdk 24`) |
| NDK | 27.1.12297006 |
| Gradle / AGP | 9.4.1 (Gradle wrapper generated by prebuild) |
| Node.js | 24.x |

Outputs:

```
mobile/android/app/build/outputs/apk/release/app-release.apk
mobile/android/app/build/outputs/bundle/release/app-release.aab
```

Install and launch the APK on a connected device or emulator:

```bash
adb install -r mobile/android/app/build/outputs/apk/release/app-release.apk
adb shell am start -n com.interviewarena.app/.MainActivity
```

The release build type is **not minified** (`enableMinifyInReleaseBuilds: false`, the
React Native template default). R8 shrinking currently breaks WorkManager's Room
database during startup; turning it back on needs `extraProguardRules` for
`androidx.room` / `androidx.work` and a device test before shipping.

The generated `android/` project uses a **debug keystore** when no release keystore is
configured, so a locally built APK is installable for testing but must not be published.
For a store release, create a keystore and either configure `android/app/build.gradle`
signing or use EAS (below).

### EAS build (recommended for delivery)

```bash
cd mobile
npm install -g eas-cli
eas login
eas init                     # links the project to your Expo account
eas build --platform android --profile development   # dev client APK
eas build --platform android --profile preview       # installable APK
eas build --platform android --profile production    # .aab for Play Console
```

`eas.json` defines all three profiles. `applicationId` is `com.interviewarena.app`
(change it in `app.json` before the first Play upload if you want a different id).

## 9. Release readiness

From the repository root, run the read-only audit (pricing, product ids, the
production guard on the fake verifier, signing, build profile and legal pages):

```bash
npm run release:check
```

It reports blocking failures, outstanding items and passes, and exits non-zero on a
blocker so it can gate a release pipeline. It never writes files, never contacts
Google Play, Cloudflare or EAS, and never prints a secret.

### Ready today (verified)

- Pricing and products: ₹250/month recurring and ₹1,999/year (intro offer removed);
  product ids `interview_arena_monthly` / `interview_arena_yearly`, all in D1.
- The app is subscription-only and has no advertising; the Worker verifies every
  purchase against the Play Developer API and fails closed without credentials.
- The fake verifier is hard-refused when `ENVIRONMENT=production`, and this guard has
  unit coverage (`tests/unit/play-verifier.test.ts`).
- Non-dev traffic is TLS-only (cleartext is limited to emulator/loopback hosts).
- `eas.json` production profile builds a signed `.aab` and auto-increments
  `versionCode`; no keystore is committed or hard-wired, so EAS managed signing is the
  safest path — it cannot overwrite local credentials that do not exist in the repo.

### Before an internal testing release

1. Deploy the Worker over HTTPS and point `EXPO_PUBLIC_API_URL` at it for the build.
2. Create the Play app (application id `com.interviewarena.app`) and the two
   subscription products with their base plans (₹250/month, ₹1,999/year — no
   introductory offer).
3. Set the Worker secrets `PLAY_SERVICE_ACCOUNT_JSON` and `RTDN_SHARED_SECRET`, and
   point the Pub/Sub push subscription at `/api/billing/rtdn`.
4. Build the AAB (`eas build --platform android --profile production`) and upload it
   to the **Internal testing** track; add licence test accounts in Play Console.
5. Confirm the entitlement gates and a licensed test purchase on the track before
   widening the audience. No real payment is required for this.
6. Optional: configure Continue with Google (section 10). It is independent of
   billing — a Google login never grants Arena Pro.

### Before a public release

- Replace the 13 `{PLACEHOLDER}` fields in the legal pages (operating entity,
  registered address, support email, grievance officer, governing-law jurisdiction)
  with reviewed text; the Play listing needs a privacy policy URL and a data-safety
  declaration.

## 10. Continue with Google

The login and sign-up screens show Google's official button next to the email form.
It uses the native Google Sign-In SDK
(`@react-native-google-signin/google-signin`), so it works in a development build or a
release APK, **not in Expo Go** and not in an APK built before this dependency was
added. The app only forwards Google's ID token; the Worker verifies it and issues the
app's normal rotating access/refresh pair.

### What the server enforces (`worker/google.ts`)

- RS256 signature against Google's published JWKS (`kid` lookup, cached, refetched once
  on rotation with a cooldown so forged key ids cannot amplify outbound traffic).
- `iss` is `accounts.google.com` or `https://accounts.google.com`.
- `aud` (and `azp` when present) is the configured OAuth client id — tokens minted for
  any other app are rejected.
- `exp`/`iat` with one minute of clock skew.
- `sub` and `email` must be present, and `email_verified` must be true.
- Any failure answers `401 INVALID_GOOGLE_TOKEN`; the specific reason stays server-side.

### Account rules

| Situation | Result |
| --- | --- |
| Google identity already linked | Signs into that account (same `users` row) |
| No account with that email | Creates one: verified email, no usable password, free plan |
| Existing **verified** account with the same email | Links automatically (Google proved the same mailbox) |
| Existing **unverified** account with the same email | `409 ACCOUNT_EXISTS_LINK_REQUIRED`; the owner must sign in with their password and link from Settings |
| Google identity already linked to another account | `409 GOOGLE_ALREADY_LINKED` |
| Suspended account | `403 SUSPENDED` |

Linking from Settings requires an authenticated session, so only the account owner can
attach an identity. The unique index on `users.google_sub` (migration `0005`) is the
database-level guard against duplicates. A Google sign-in reads the subscription from
D1 exactly like a password sign-in: no purchase means the paywall, always.

### Google Cloud console setup (you must do this once)

1. Pick (or create) a Google Cloud project and configure the OAuth consent screen
   (External; scopes `email` and `profile` only).
2. **Credentials → Create credentials → OAuth client ID → Android**
   - Package name: `com.interviewarena.app`
   - SHA-1: the signing certificate of the build you install. Add one client per
     certificate (debug, Play App Signing/EAS upload).
3. **Create credentials → OAuth client ID → Web application** (no redirect URI
   needed). This is the client id the app requests its ID token for, and the value the
   Worker verifies.
4. Set `EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID=<web client id>` in `mobile/.env`, and the
   Worker variable `GOOGLE_CLIENT_ID=<the same web client id>` (optionally also
   `GOOGLE_ANDROID_CLIENT_ID=<android client id>`).
5. Rebuild the app (`npx expo run:android --variant release`, or EAS) so the native
   module and the client id are compiled in, then install it.

Getting SHA-1 fingerprints:

```bash
# Local debug keystore (used by `expo run:android` debug builds)
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey \
  -storepass android -keypass android | grep SHA1

# Release builds signed with your own keystore
keytool -list -v -keystore /path/to/upload-keystore.jks -alias <alias> | grep SHA1

# EAS-managed credentials
eas credentials --platform android
```

With Play App Signing, the certificate that ships is Google's re-signed one: copy the
SHA-1 from Play Console → App integrity → App signing key certificate as well.

### Local development and tests

`.dev.vars` (never committed) points the Worker at a stub key set for the API tests:

```
GOOGLE_CLIENT_ID=test-web-client.apps.googleusercontent.com
GOOGLE_JWKS_URL=http://127.0.0.1:8799/oauth2/v3/certs
```

`GOOGLE_JWKS_URL` is ignored when `ENVIRONMENT=production`. The suite in
`tests/api.test.mjs` starts that stub server and covers a successful sign-in, a repeat
sign-in (no duplicate), forged/expired/wrong-audience/unverified tokens, automatic
linking of a verified account, the explicit link flow for an unverified account, and
refusal to link one Google identity to two accounts.

### Failure handling in the app

- Picker dismissed → nothing is shown (a normal outcome).
- Play services missing/outdated → the user is told to use email and password.
- No client id, or an older APK without the native module → the button is disabled with
  a short explanation instead of crashing.
- `INVALID_GOOGLE_TOKEN` / network failure → the server/ApiError message is shown and
  the user can retry or use their password.
