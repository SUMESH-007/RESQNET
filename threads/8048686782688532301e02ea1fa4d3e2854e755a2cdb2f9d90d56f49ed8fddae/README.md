# Interview Arena

A gamified placement-preparation platform for students and fresh graduates in India.
Practise HR, technical, aptitude, coding and communication questions; earn XP, build a
streak, unlock achievements, compete on a fair leaderboard and track a documented
readiness indicator.

The whole product is real and playable: accounts, sessions, scoring, XP, quests,
achievements, analytics, admin tooling and legal pages all run against a database.
Access is sold as an **Arena Pro subscription** through Google Play Billing, with
server-side purchase verification; there is no advertising and no paid AI service.

Two clients share the same API and database:

| Client | Stack | Where |
| --- | --- | --- |
| Web app | React 19 + TypeScript + Tailwind, served by the Worker | repository root |
| **Android app** | React Native + Expo SDK 58 + Expo Router + TypeScript | [`mobile/`](mobile/) |

The Android app is a native client, not a wrapper around the website: it has its own
bottom-tab navigation, screens, token authentication and Google Play subscriptions.
The product is subscription-only and contains no advertising. See
[mobile/README.md](mobile/README.md).

---

## 1. Stack and architecture

| Layer | Implementation |
| --- | --- |
| Frontend | React 19 + TypeScript (strict) + Tailwind CSS 4, Vite, React Router |
| Backend | Cloudflare Worker (Hono) — one API, same-origin, no separate server to run |
| Database | Cloudflare D1 (SQLite) with SQL migrations in `db/migrations` |
| Auth | First-party email + password, PBKDF2-SHA256 (210k iterations); HTTP-only cookies on web, rotating access/refresh tokens on Android |
| Tests | Vitest for pure scoring/date logic, a Node HTTP suite that drives the running Worker |
| AI | None required. Rubric/keyword scoring, template recommendations, browser speech APIs only |

There is **no Supabase project connected** in this build. The spec allowed an equivalent
supported stack; Cloudflare Workers + D1 is that equivalent here (server-side auth,
SQL database, server-authoritative authorization). All Supabase-specific requirements are
met by counterparts: RLS-style ownership checks live in the Worker (every query is scoped
to the authenticated user), privileged operations are server-only, and secrets stay in
Wrangler variables rather than the browser bundle.

```
worker/          Hono API: auth, practice, gamification, stats, profile, billing, admin,
                 mobile token auth (mobile.ts), Play verification (play.ts)
mobile/          React Native + Expo Android app (own README)
shared/          Scoring, levels, streaks, readiness — imported by API *and* tests
src/             React app (pages, components, lib/api client, auth context)
db/migrations/   Schema (0001_init.sql, 0002_mobile_auth.sql, 0003_play_billing.sql) — versioned
db/seed.sql      56 original questions, 9 categories, 10 achievements, quests, config
db/reset.sql     Local-only reset (drops tables) used by `npm run db:reset`
tests/           unit/ (Vitest) + api.test.mjs (end-to-end HTTP suite)
```

---

## 2. Quick start (local)

Requires Node 20+ and npm.

```bash
npm install
npm run db:migrate        # create local D1 and apply db/migrations
npm run db:seed           # load categories, question bank, achievements, quests
npm run build             # typecheck + build the frontend into dist/
npm run worker:dev        # serve API + built app on http://127.0.0.1:8787
```

Open <http://127.0.0.1:8787>. The Worker serves the API and the built SPA from one origin,
so cookies and CSRF checks behave exactly as they will in production.

For UI work with hot reload, run both, and use the Vite proxy:

```bash
npm run worker:dev        # terminal 1 — API on 8787
npm run dev               # terminal 2 — Vite on 5173, proxies /api to 8787
```

Optional demo account with real practice history, created through the public HTTP API
(never by writing to the database directly) so every number on screen is a genuine record:

```bash
npm run demo:seed     # demo@interviewarena.test / Demo12345
```

The simplest path is to sign up in the UI: on a local build the verification token is
returned by the API and consumed automatically, so the account is usable immediately.

---

## 3. Commands

| Command | What it does |
| --- | --- |
| `npm run dev` | Vite dev server with `/api` proxied to `127.0.0.1:8787` |
| `npm run worker:dev` | Wrangler dev: API + built assets on port 8787 |
| `npm run build` | Typecheck (app + worker) then production build to `dist/` |
| `npm run typecheck` | TypeScript checks for the React app and the Worker |
| `npm run test:unit` | Vitest: levels, IST date policy, accuracy, rubric scoring, readiness |
| `npm run test:api` | 48 end-to-end API tests against a running local Worker (web + mobile auth) |
| `npm run demo:seed` | Create a local demo account with real practice history (via the public API) |
| `npm run db:migrate` | Apply migrations to the local D1 database |
| `npm run db:seed` | Insert seed content into the local D1 database |
| `npm run db:reset` | Drop all tables, re-migrate and re-seed (local only) |
| `npm run preview` | Build then serve with `wrangler dev` |

### Running the API suite

```bash
npm run db:reset                      # clean database first
npm run worker:dev                    # separate terminal
npm run test:api                      # 36 tests, must print "36 passed, 0 failed"
```

The suite covers signup/login/logout/session restore, expired-session rejection and cleanup,
password change and reset, onboarding, session scoring and duplicate-answer rejection,
XP awarded exactly once, abandoned sessions, quest claims once per period, achievements,
leaderboard privacy, premium gating, cross-user data isolation, admin authorization,
account deletion, support validation and payment-disabled behaviour. Two of its tests temporarily promote a user through `wrangler d1 execute`
(the trusted path) because the API cannot grant roles — this is intentional.

---

## 4. Environment variables and secrets

Configuration lives in `wrangler.jsonc` (`vars`) for local/dev and in the Cloudflare
dashboard (or `wrangler secret put`) for production. See [.env.example](.env.example).

| Name | Required | Value | Notes |
| --- | --- | --- | --- |
| `DB` | yes | D1 binding | Configured in `wrangler.jsonc`; not a secret |
| `ASSETS` | yes | static asset binding | Serves the built SPA |
| `ENVIRONMENT` | yes | `development` \| `production` | `production` disables every dev-only token path |
| `PAYMENTS_ENABLED` | yes | `"false"` | Must stay `false` until a provider is configured and tested |

Optional, only for future integrations — the app runs fully without them:
`PAYMENT_PROVIDER`, `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RESEND_API_KEY`,
`TRANSACTIONAL_EMAIL_FROM`.

Rules kept in this codebase:

- No secrets in the frontend bundle, in `dist/`, or in git (`.env*` is ignored,
  `.env.example` is the only tracked file).
- No raw card data is ever collected or stored.
- Emails are not sent in this build: verification/reset tokens are surfaced **only** when
  `ENVIRONMENT=development`, so a production deployment cannot leak them.

---

## 5. Database

### Local

```bash
npm run db:migrate     # wrangler d1 migrations apply DB --local
npm run db:seed        # wrangler d1 execute DB --local --file=./db/seed.sql
npm run db:reset       # wrangler d1 execute DB --local --file=./db/reset.sql && migrate && seed
```

`db:reset` drops tables instead of deleting `.wrangler/state`, because Windows keeps those
SQLite files locked while `wrangler dev` runs. It never touches remote data.

### Production (Cloudflare D1)

```bash
npx wrangler d1 create interview-arena
# copy the returned database_id into wrangler.jsonc -> d1_databases[0].database_id
npx wrangler d1 migrations apply DB --remote
npx wrangler d1 execute DB --remote --file=./db/seed.sql   # question bank + categories + achievements
```

### Maintenance

Add questions, categories, quests and achievements through the admin dashboard, or with
SQL files that follow `db/seed.sql`. The frontend never hardcodes content, so new
questions appear without a deploy. Schema changes go in a new file under
`db/migrations/` — never edit `0001_init.sql` after it has been applied anywhere.

### Tables

`users`, `profiles`, `auth_sessions`, `email_tokens`, `rate_limits`, `categories`,
`questions`, `practice_sessions`, `question_attempts`, `xp_ledger`, `achievements`,
`user_achievements`, `quests`, `user_quests`, `user_streaks`, `plans`, `subscriptions`,
`payment_events`, `support_requests`, `question_reports`, `announcements`, `app_config`,
`audit_logs`.

Integrity is enforced in the database, not only in code: unique indexes on
`xp_ledger.idempotency_key`, `user_achievements (user_id, achievement_id)`,
`user_quests (user_id, quest_id, period_start)`, `questions`, `categories.slug`,
`users.email` and more.

---

## 6. How the product works

**Sessions.** A user picks a category, difficulty, length and optional topic. Questions are
served one at a time without answers, explanations, sample answers or rubrics in the
payload — those are released only after a submission. Sessions can be flagged, skipped and
resumed; completing requires at least one answer, and abandonment never awards XP.

**Scoring.** Multiple choice is exact-match against the stored key (100 or 0). Written
answers are scored deterministically from the stored rubric: keyword coverage, length,
clarity and structure — normalised 0–100, with covered points, missing points and a sample
answer. Every written result is labelled automated practice feedback, not a professional or
AI-certified evaluation.

**XP and levels.** XP is appended to `xp_ledger` by the server, keyed by an idempotency key,
inside the same D1 batch as the session update — so a repeated completion request finds the
existing event and awards 0. Levels use `1 + floor(totalXp / 250)`. Amounts live in
`app_config` and are editable by an admin.

**Streaks.** One IST calendar day with at least one *completed* session. Opening the
dashboard, starting a session or abandoning one never extends a streak.

**Quests and achievements.** Quest progress is recalculated server-side from persisted
attempts and sessions for the current daily/weekly period; rewards are claim-once.
Achievements are evaluated from stored records and inserted with a unique
`(user_id, achievement_id)` constraint.

**Readiness.** Documented weights — accuracy 40%, category coverage 25%, consistency 20%,
recent performance 15% — with the recent component redistributed when there is no recent
data. Below 10 attempts or 2 categories the UI shows "Not enough data yet" rather than a
number. It is described everywhere as a preparation indicator, not a prediction.

**Leaderboard.** Weekly and all-time boards over valid `xp_ledger` entries only, with
private profiles excluded, no emails or account IDs in the payload, stable tie-breaking
(earliest reward, then display name) and pagination.

**Admin.** Aggregate counts, question CRUD, category and quest/badge management, XP config,
support requests, content reports, payment events, announcements, user overview and audit
log. Every admin endpoint re-checks the role server-side; the UI hiding is cosmetic.

---

## 7. Security and privacy

- Passwords: PBKDF2-SHA256, 210,000 iterations, per-user salt, constant-time comparison.
  Sessions are random 256-bit tokens stored only as SHA-256 hashes, in HTTP-only,
  SameSite=Lax cookies (`Secure` on HTTPS), 30-day expiry, revoked on password change/reset.
- CSRF: all non-GET API calls require an `Origin` header matching the request origin and are
  rejected with `403 BAD_ORIGIN` otherwise. Combined with SameSite=Lax cookies this blocks
  cross-site form and fetch submissions.
- Authorization: every user-owned query is scoped by the authenticated user id; other
  users' sessions return 404. Protected fields (XP, achievements, plan, role) are not
  writable through any user-facing endpoint — several tests assert this.
- Rate limiting: fixed-window counters in `rate_limits` for signup, login (per IP *and* per
  account), verification, reset, resend and support submission.
- Headers: `X-Content-Type-Options`, `Referrer-Policy`, `X-Frame-Options`, `Permissions-Policy`,
  HSTS on HTTPS, `Cache-Control: no-store` on all API responses.
- Input: every endpoint validates with Zod, rejects unknown fields, trims and length-caps
  text, and binds all SQL parameters.
- Email enumeration: login and forgot-password responses do not reveal whether an account
  exists.

---

## 8. Deployment (Cloudflare Workers)

Nothing has been deployed from this workspace; these are the steps to do it.

```bash
npx wrangler login
npx wrangler d1 create interview-arena            # paste database_id into wrangler.jsonc
npm run db:migrate                                 # local check first
npx wrangler d1 migrations apply DB --remote
npx wrangler d1 execute DB --remote --file=./db/seed.sql
npm run test:unit && npm run build
npx wrangler deploy
```

Set production variables before or after the first deploy:

```bash
npx wrangler secret put PLAY_SERVICE_ACCOUNT_JSON   # service account JSON, Play Developer API
npx wrangler secret put RTDN_SHARED_SECRET          # secret Pub/Sub push sends
# ENVIRONMENT=production belongs in wrangler.jsonc "vars" or the dashboard, NOT development
```

Checklist after deploying:

1. `GET https://<your-domain>/api/health` returns `{"ok":true}`.
2. `ENVIRONMENT` is `production`, so signup responses contain no `devVerificationToken`.
3. Buy a test subscription in the app, confirm `/api/billing/entitlement` reports
   `premium: true`, then finish a session — XP and streak persist.
4. An account without a subscription gets `402 SUBSCRIPTION_REQUIRED` from premium
   endpoints, and the paywall shows the ₹250 / ₹1,999 pricing.
5. Admin role is granted only via `wrangler d1 execute DB --remote --command
   "UPDATE profiles SET role='admin' WHERE id='<user-uuid>'"`.

Static assets come from `dist/` (a fresh `npm run build` must run before `wrangler deploy`).

### Isolated development deployment (test account, no purchase)

Device-test builds use a **separate** Worker and a **separate** database, so the production
paywall and production user data are never touched (`wrangler.dev.jsonc`):

```bash
npx wrangler d1 create interview-arena-dev        # paste the returned id into wrangler.dev.jsonc
npx wrangler d1 migrations apply interview-arena-dev --remote -c wrangler.dev.jsonc
npx wrangler deploy -c wrangler.dev.jsonc         # https://interview-arena-dev.<subdomain>.workers.dev
npx wrangler secret put DEV_TEST_ACCOUNTS -c wrangler.dev.jsonc   # comma-separated immutable user ids
```

`DEV_OPEN_ACCESS=true` in that config only takes effect for an authenticated session whose
user id is in `DEV_TEST_ACCOUNTS`, and only while `ENVIRONMENT=development`. Every other
account still gets `402 SUBSCRIPTION_REQUIRED`, and the real subscription lookup is
unchanged, so a bypassed test account keeps `premium: false`.

The allowlist is a Worker **secret**, never a `var`, so it cannot end up in the APK. To test
your own account, create it on the dev Worker, read its id with
`npx wrangler d1 execute interview-arena-dev --remote -c wrangler.dev.jsonc --command "SELECT id,email FROM users"`,
and re-run the `secret put` with that id.

`mobile/.env` points at the dev Worker (`EXPO_PUBLIC_API_URL=https://interview-arena-dev...`)
and sets `EXPO_PUBLIC_DEV_OPEN_ACCESS=1`; the app then shows the orange
`DEV BUILD — SUBSCRIPTION CHECKS BYPASSED` banner.

`npm run release:check:prod` blocks a release build that still points at the dev Worker,
carries the dev flag, reuses the production `database_id`, or enables the bypass in
`wrangler.jsonc`.

---

## 9. Known limitations (honest list)

- **Play Console setup is still required for real sales.** The verification code path,
  entitlement storage, RTDN handling and paywall are implemented and tested with a
  local fake verifier, but a real purchase needs the two Play subscription products, a
  service account (`PLAY_SERVICE_ACCOUNT_JSON`), RTDN credentials and a signed build on
  a testing track. No real payment has been taken.
- **The web client cannot purchase.** Subscriptions are bought in the Android app
  through Google Play; the web app shows pricing and the entitlement state and sends
  unsubscribed accounts to `/billing`.
- **No email delivery.** Verification and reset links are generated and stored, but not
  emailed. In development the token is returned so the flow can be tested; production
  returns nothing until a transactional email provider is configured.
- **Coding exercises are reasoning-based.** No code is executed on the server; problems are
  graded against rubrics. The UI says so, and the design allows a sandbox to be added later.
- **Voice is browser-native and optional.** Speech recognition/synthesis are used if the
  browser supports them, and the UI states that no audio is stored and no confidence,
  accent, personality or emotion analysis is performed.
- **No paid AI.** Feedback is rubric/keyword based, deliberately labelled as such. There is
  no AI provider integration to enable.
- **Session recovery is per-question, not autosave-mid-answer.** Answers persist on submit;
  a draft in the text box is not saved.
- **Admin areas beyond questions/config are read-mostly** (support, reports, payments,
  users, audit are view/annotate rather than full CRUD).
- **Windows + `wrangler dev` lock files.** `db:reset` drops tables instead of deleting
  state for this reason.

---

## 10. Legal and content notes

Practice content in `db/seed.sql` was written for this project — no third-party question
bank was copied. Legal pages (Terms, Privacy, Refund, Disclaimer, Contact) contain clearly
flagged `[TO BE SUPPLIED BY THE BUSINESS OWNER]` values for company name, address,
contact email and jurisdiction; the business owner must supply real details before launch. The product is
described throughout as an independent preparation tool with no guarantee of employment,
interview success or placement.
