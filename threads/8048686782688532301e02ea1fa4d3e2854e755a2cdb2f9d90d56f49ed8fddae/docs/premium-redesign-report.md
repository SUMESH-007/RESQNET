# Interview Arena — premium redesign & functional upgrade

Delivery report for the Android app, its Expo Router screens, and the Cloudflare
Worker/D1 API they run on. Everything below was verified in this repository; the
screenshots are real frames from the installed development build.

## 1. Status at a glance

| Area | State |
| --- | --- |
| Design system (tokens, components, motion) | Rebuilt and used by every screen |
| Screens redesigned | Home, Practice, Arena, Leaderboard, Profile, Session runner, Results, Analytics, Quests, Achievements, Settings, Library, Help/Privacy |
| Session flow | Resumed, answered, scored, finished, reported — verified on device |
| Backend contracts | 63 API tests + 54 mobile contract checks, all passing |
| Development APK | Rebuilt, points at the dev Worker only ([details](#8-apk)) |
| Production Worker / billing / pricing | Untouched |

## 2. Root causes found (and what changed)

1. **The dev banner covered the bottom navigation.** It was an absolute overlay
   pinned to the bottom of the root view, so in a development build the five tabs
   were painted over and their touches were swallowed — which made whole practice
   modes look missing. It now sits in normal flow under the navigator:
   `mobile/src/app/_layout.tsx:100`. Verified by pixels: the amber band occupies
   y 2212–2339 while the tab bar ends at 2138, and the view keeps
   `pointerEvents="none"`.
2. **Every "Start" created another session.** `POST /api/sessions` always inserts
   a new row, so repeatedly opening a mode produced piles of in-progress sessions.
   The Arena now groups open sessions into one *Continue training* block and a mode
   with an open session shows **Resume** plus an explicit **Start another anyway**
   (   `mobile/src/app/(tabs)/arena.tsx:185`, `mobile/src/components/arena-setup.tsx:81`).
3. **The session clock reset after every answer.** `startedAt` was reassigned
   after each submit, so a session open for minutes flipped to `0:08` — it looked
   broken and made "time spent" meaningless. The visible clock is now the session
   elapsed time, while a separate per-question stopwatch feeds
   `timeSpentSeconds`: `mobile/src/app/session/[id].tsx:43`. On device the clock
   read `0:32` before submitting and `0:42` after (not `0:0x`).
4. **The "Any category" control rendered as a giant circle.** The pill shared a
   wrapping row with the category cards and stretched to the tallest card. It now
   has its own row and the cards sit in their own grid:
   `mobile/src/app/(tabs)/practice.tsx:147`.
5. **Settings could imply Google Sign-In works when it is not configured.** The
   screen states the real connected-account status instead of offering a fake
   button, and the API is the source of truth for verification state.
6. **Dead ends in the library.** Unattempted questions keep answers hidden and
   premium questions stay gated by the server; no screen renders a blank body.

## 3. Design system

Tokens live in `mobile/src/lib/theme.ts`: charcoal-navy night background
(`#0B0D17`), layered indigo surfaces, electric violet primary, mint secondary,
amber rewards, coral communication accent, and seven accent pairs (`tint`, `fill`,
`border`) so categories are visually distinct instead of one repeated card.

Reusable primitives in `mobile/src/components/ui.tsx` — `Card` (tone-aware),
`Badge`, `Button` (5 variants, loading and disabled states), `Chip`,
`Segmented`, `StatTile`/`StatGrid`, `SectionHeader`, `ProgressBar`, `Callout`,
`EmptyState`, `ErrorState`, `KeyValue`, `Divider`, `Heading`/`Body`/`Caption` —
give every screen the same spacing scale, radii, type ramp and touch target
(`HIT_TARGET = 48`). Gradients are confined to hero surfaces, and the marketing
copy avoids neon clutter.

## 4. Screens

* **Home** — greeting, real streak pill, level/XP bar, one primary CTA (Resume
  when a session is open, otherwise Start practising), Today's plan built from
  actual results, practice shortcuts, and a clear beginner state when there is no
  history. No invented numbers.
* **Practice** — search across categories and topics, cards with real question
  counts, Pro counts and attempts, a configuration block (category description,
  free questions, topic chips, difficulty, length estimate), start action, in-
  progress resume card, and the user's own session history.
* **Arena** — four distinct long-form modes (mock interview, aptitude, coding,
  communication) with per-mode history, a single *Continue training* group, and a
  one-line explanation of how Arena differs from standard practice.
* **Leaderboard** — weekly and all-time views, a rank tile for the viewer,
  empty-state copy for a one-player database, and no emails, tokens or account ids
  anywhere in the payload or UI.
* **Profile** — avatar initials, display name, plan, level, XP and streak, plus
  links to analytics, achievements, quests, the question library and settings.
* **Session runner** — Focus mode, question navigator, flagging, per-question
  feedback (score, correct option, explanation, covered/missing points, model
  answer), and an explicit finish confirmation.
* **Results** — score, XP/level/streak tiles, action plan, XP breakdown, new
  achievements, and the full practice report (strong answers, areas to improve,
  model answers).
* **Analytics** — interview readiness map with *Not enough data* instead of a
  guessed score; **Quests** — claim state driven by quest progress; **Settings** —
  profile save, leaderboard visibility, password change, connected accounts,
  privacy and delete-account danger zone.

Screenshots: [home](screenshots/home.png) ·
[practice](screenshots/practice.png) · [session](screenshots/session.png) ·
[scored feedback](screenshots/session-scored.png) ·
[resume after restart](screenshots/resume-persisted.png) ·
[finish confirmation](screenshots/finish-confirm.png) ·
[results](screenshots/results.png)

## 5. Differentiating features (all deterministic, no paid AI)

* **Daily training plan** — `mobile/src/lib/insights.ts` builds a short sequence
  from real completed sessions and the weakest categories; with no history it
  shows a beginner plan and says so.
* **Interview readiness map** — topic-level scores from stored attempts; a topic
  with too few answers reads *Not enough data*.
* **Smart session resume** — the most recent unfinished session with its category,
  progress and start time; resume opens that id rather than creating a new one.
* **Personal bests and milestones** — best scores, streak, level and earned
  badges, from the server's ledger (no duplicate claims: `complete` is idempotent).
* **Focus mode** — distraction-free runner with its own progress and answer state.
* **Post-session action plan** — headline, what held up, fix-these-first, next
  step, generated from the real report payload.
* **Daily challenge / quests** — requirements, progress, reward eligibility and
  claim status come from the existing quest APIs.

## 6. Interaction inventory

A static audit of the mobile screens classifies 129 interactive elements and
reports **0 without a handler** (script: `.tmp/audit-controls.mjs`). Buttons use a
single `Button` primitive, so every action has a loading state, a disabled state
and a visible error path; lists have empty and error states with retry, and
network failures never discard unsaved answers (the draft stays local until the
submit succeeds).

## 7. Data integrity and security

* The server remains authoritative for scores, XP, achievements and entitlements;
  answers are scored once per question and `complete` awards rewards once.
* Submitted answers cannot be edited; the runner reflects the stored attempt on
  resume (verified on device: question 2 of 5 reopened with "1 answered").
* Finishing a session routes to its final report and the session disappears from
  resume prompts.
* No billing code or price changed. Production subscription enforcement is intact;
  the development bypass stays limited to the dev Worker and its allowlisted
  account (nine isolation checks passed in this engagement).

## 8. APK

* Path: `mobile/android/app/build/outputs/apk/release/app-release.apk`
  (identical copy at `C:\ia\mobile\android\app\build\outputs\apk\release\app-release.apk`).
* Size 90,743,769 bytes · md5 `1117c926dcff37a5baba71002b8d4fa8` · built 28 Oct 2026.
* Build: `./gradlew assembleRelease -PreactNativeArchitectures=x86_64,arm64-v8a,armeabi-v7a`
  in `C:\ia\mobile\android` (short path, ninja ≥ 1.11 via `scripts/prepare-android.mjs`).
* Embedded API origin: `https://interview-arena-dev.sumeshr2007.workers.dev`
  (the production origin is **not** present in the bundle, and no test email,
  allowlist or token literal is bundled).

## 9. Verification

| Check | Result |
| --- | --- |
| Root TypeScript (`npm run typecheck`) | pass |
| Mobile TypeScript (`npm run mobile:typecheck`) | pass |
| Root unit tests | 41/41 |
| Mobile unit tests | 35/35 |
| API tests against local Worker | 63 passed, 0 failed |
| Mobile ↔ API contract | 54 checks passed, 0 failed |
| Release gate, dev target | 29 passed, 2 outstanding, 0 blocking |
| Emulator control pass (earlier run) | 27/27 |
| Emulator session pass (this build) | resume → answer → score → cold restart → finish → results, all observed |

A note on tooling: Android's `uiautomator dump` cannot read the session runner —
the per-second clock keeps the window out of the idle state and the dump fails
with `ERROR: could not get idle state`. The runner was therefore driven with
screenshot-derived coordinates and every state claim was confirmed against the
server and by comparing frames (clock `0:32` → `0:42`, "0 answered" → "1 answered",
score card appearing). This is a test-harness limitation, not an app defect.

## 10. Known limitations / recommended next steps

* Multiple unfinished sessions can still exist in the database (the dev test
  account carries a few from earlier testing). The UI now groups them per screen
  and never creates one on a repeated tap, but a server-side rule in
  `POST /api/sessions` ("reuse the open session with the same type and category
  unless `fresh: true`") would remove the possibility entirely.
* The dev account's Home resume card and Practice resume card can point at
  different open sessions (one is a mock interview, the other a practice run).
  Both are real; a shared "most recent open session" helper would make the copy
  consistent.
* Release checks list two outstanding items for a public release (dev-bypass env
  and signing), both intentionally unresolved for this test build.
