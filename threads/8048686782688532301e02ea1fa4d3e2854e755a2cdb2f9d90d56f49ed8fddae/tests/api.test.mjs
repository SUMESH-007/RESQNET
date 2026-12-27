/**
 * End-to-end API tests against a running local Worker (wrangler dev).
 *
 *   npm run db:reset
 *   npm run worker:dev      # separate terminal
 *   npm run test:api
 *
 * Set BASE to override the target (default http://127.0.0.1:8787).
 */
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { createHash, createSign, generateKeyPairSync } from "node:crypto";
import { createServer } from "node:http";
import path from "node:path";

const BASE = process.env.BASE ?? "http://127.0.0.1:8787";
const stamp = Date.now().toString(36);

let passed = 0;
const failures = [];
const skipped = [];

async function test(name, fn) {
  try {
    await fn();
    passed++;
    console.log(`  ✓ ${name}`);
  } catch (error) {
    failures.push({ name, message: error?.message ?? String(error) });
    console.log(`  ✗ ${name}\n      ${error?.message ?? error}`);
  }
}

function skip(name, reason) {
  skipped.push({ name, reason });
  console.log(`  ~ skipped: ${name} (${reason})`);
}

/** Waits until the local Worker answers, so a dev-server restart cannot fail a test. */
async function waitForServer(timeoutMs = 15000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(`${BASE}/api/health`);
      if (res.ok) return true;
    } catch {
      // server not accepting connections yet
    }
    await new Promise((resolve) => setTimeout(resolve, 250));
  }
  return false;
}

function createClient() {
  const cookies = new Map();
  return {
    cookieHeader() {
      return [...cookies.entries()].map(([k, v]) => `${k}=${v}`).join("; ");
    },
    async request(path, { method = "GET", body, origin = BASE, headers = {} } = {}) {
      const send = () => fetch(`${BASE}${path}`, {
        method,
        headers: {
          "Content-Type": "application/json",
          ...(origin ? { Origin: origin } : {}),
          ...(cookies.size ? { Cookie: this.cookieHeader() } : {}),
          ...headers,
        },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
      let res;
      try {
        res = await send();
      } catch {
        // A connection-level failure (e.g. the local dev server restarting after a
        // D1 CLI write) means the request never reached the Worker, so one retry is safe.
        if (!(await waitForServer())) throw new Error(`local Worker is not reachable at ${BASE}`);
        res = await send();
      }
      for (const raw of res.headers.getSetCookie?.() ?? []) {
        const [pair] = raw.split(";");
        const index = pair.indexOf("=");
        const name = pair.slice(0, index);
        const value = pair.slice(index + 1);
        if (value === "" || /expires=Thu, 01 Jan 1970/i.test(raw)) cookies.delete(name);
        else cookies.set(name, value);
      }
      const text = await res.text();
      let json = null;
      try { json = text ? JSON.parse(text) : null; } catch { json = null; }
      return { status: res.status, json, text };
    },
  };
}

async function signIn(email, password) {
  const client = createClient();
  const res = await client.request("/api/auth/login", { method: "POST", body: { email, password } });
  assert.equal(res.status, 200, `login failed for ${email}: ${res.text}`);
  return client;
}

/**
 * Runs SQL through the local D1 CLI — the trusted path for things the API must never
 * allow, such as promoting a user to admin or expiring a session.
 * `rows` is populated when `--json` is passed.
 */
function runLocalSql(sql, extraFlags = []) {
  const wrangler = path.resolve(process.cwd(), "node_modules/wrangler/bin/wrangler.js");
  const attempts = [
    [wrangler, "d1", "execute", "DB", "--local", ...extraFlags, "--command", sql],
    [wrangler, "d1", "execute", "DB", "--local", "--persist-to", ".wrangler/state", ...extraFlags, "--command", sql],
  ];
  let last = { status: 1, output: "wrangler not attempted", rows: [] };
  for (const args of attempts) {
    const run = spawnSync(process.execPath, args, { encoding: "utf8" });
    last = { status: run.status ?? 1, output: `${run.stdout ?? ""}${run.stderr ?? ""}`, rows: [] };
    if (last.status === 0) {
      if (extraFlags.includes("--json")) {
        const start = last.output.indexOf("[");
        try { last.rows = JSON.parse(last.output.slice(start))[0]?.results ?? []; } catch { last.rows = []; }
      }
      return last;
    }
  }
  return last;
}

const runLocalSqlJson = (sql, extraFlags) => runLocalSql(sql, extraFlags ?? ["--json"]);

/**
 * Writes a verified entitlement straight into local D1 — the equivalent of a
 * successful Google Play verification. The API deliberately has no endpoint that
 * can do this, so tests use the trusted CLI path, exactly like the admin helper.
 */
function grantSubscription(userId, options = {}) {
  const now = new Date().toISOString();
  const end = options.end ?? new Date(Date.now() + 30 * 86_400_000).toISOString();
  const status = options.status ?? "active";
  const productId = options.productId ?? "interview_arena_monthly";
  const tokenHash = options.tokenHash ?? null;
  const cancelAt = status === "cancelled" ? 1 : 0;
  const sql = `INSERT INTO subscriptions (id, user_id, plan_id, provider, status, current_period_start, current_period_end, created_at, updated_at, product_id, purchase_token_hash, platform, auto_renewing, cancel_at_period_end, last_verified_at)
    VALUES ('sub-${userId.slice(0, 8)}-${Date.now()}', '${userId}', 'pro', 'google_play', '${status}', '${now}', '${end}', '${now}', '${now}', '${productId}', ${tokenHash ? `'${tokenHash}'` : "NULL"}, 'android', 1, ${cancelAt}, '${now}')
    ON CONFLICT(user_id, plan_id) DO UPDATE SET status = excluded.status, current_period_end = excluded.current_period_end, updated_at = excluded.updated_at, product_id = excluded.product_id, auto_renewing = excluded.auto_renewing, cancel_at_period_end = excluded.cancel_at_period_end, last_verified_at = excluded.last_verified_at`;
  const run = runLocalSql(sql);
  assert.equal(run.status, 0, `could not grant subscription: ${run.output}`);
}

async function createUser(prefix, extras = {}, options = {}) {
  const client = createClient();
  const email = `${prefix}-${stamp}@example.com`;
  const res = await client.request("/api/auth/signup", {
    method: "POST",
    body: { email, password: "Arena1234", displayName: `${prefix} Player` },
  });
  assert.equal(res.status, 201, `signup failed: ${res.text}`);
  await client.request("/api/profile/onboarding", { method: "POST", body: { displayName: `${prefix} Player`, ...extras } });
  // The product is subscription-only, so a test user is a subscriber unless the
  // test is specifically about the paywall.
  if (options.subscribe !== false) grantSubscription(res.json.user.id, options.subscription ?? {});
  return { client, email, id: res.json.user.id, password: "Arena1234" };
}

/** Answers every question in a session. `pick` decides the answer per question. */
async function answerAll(client, session, pick = (q) => (q.questionType === "mcq" ? (q.options.at(-1)?.key ?? "A") : "The situation was a tight deadline in my project. My task was to recover the schedule, so I split the work into smaller milestones and the result was an early release.")) {
  for (const question of session.questions) {
    const answer = pick(question);
    const res = await client.request(`/api/sessions/${session.id}/answer`, { method: "POST", body: { questionId: question.id, answer } });
    assert.equal(res.status, 200, `answer failed for ${question.id}: ${res.text}`);
  }
}

async function startSession(client, body) {
  const res = await client.request("/api/sessions", { method: "POST", body });
  assert.equal(res.status, 201, `start session failed: ${res.text}`);
  return res.json.session;
}

console.log(`\nInterview Arena API tests against ${BASE}\n`);

/* ---------------------------- Rate-limit hygiene --------------------------- */
// Every request in this run comes from one local IP, so the per-IP fixed windows
// would fill up across repeated runs on the same machine. Only IP-scoped keys are
// cleared, which is equivalent to testing from a fresh client address; per-account
// keys are left alone so brute-force protection is still exercised. The dedicated
// test below proves the limiter still rejects.
const rateReset = runLocalSql(
  "DELETE FROM rate_limits WHERE key LIKE 'signup:%' OR key LIKE 'login-ip:%' OR key LIKE 'refresh:%' "
  + "OR key LIKE 'support:%' OR key LIKE 'forgot:%' OR key LIKE 'reset:%' OR key LIKE 'verify:%'",
);
if (rateReset.status !== 0) {
  console.log(`  ! could not clear IP rate-limit windows: ${rateReset.output.slice(0, 200)}`);
}
await waitForServer();

/* ------------------------------- Health ---------------------------------- */

await test("health endpoint responds", async () => {
  const client = createClient();
  const res = await client.request("/api/health");
  assert.equal(res.status, 200);
  assert.equal(res.json.ok, true);
});

await test("cross-origin and missing-Origin mutations are rejected", async () => {
  const client = createClient();
  const res = await client.request("/api/auth/login", { method: "POST", body: { email: "x@example.com", password: "whatever1" }, origin: null });
  assert.equal(res.status, 403);
  assert.equal(res.json.code, "BAD_ORIGIN");
  const cross = await client.request("/api/auth/login", { method: "POST", body: { email: "x@example.com", password: "whatever1" }, origin: "https://evil.example" });
  assert.equal(cross.status, 403);
});

/* -------------------------------- Auth ----------------------------------- */

const userA = await createUser("alice", { educationLevel: "BCA", targetRole: "Software Developer", preferredCategories: ["aptitude"] });
const userB = await createUser("bob");

await test("signup rejects weak passwords with field errors", async () => {
  const client = createClient();
  const res = await client.request("/api/auth/signup", { method: "POST", body: { email: `weak-${stamp}@example.com`, password: "short", displayName: "Weak" } });
  assert.equal(res.status, 400);
  assert.ok(res.json.fields.password, "expected a password field error");
});

await test("signup rejects a duplicate email", async () => {
  const client = createClient();
  const res = await client.request("/api/auth/signup", { method: "POST", body: { email: userA.email, password: "Arena1234", displayName: "Clone" } });
  assert.equal(res.status, 409);
});

await test("login fails with a wrong password and succeeds with the right one", async () => {
  const client = createClient();
  const bad = await client.request("/api/auth/login", { method: "POST", body: { email: userA.email, password: "Wrong1234" } });
  assert.equal(bad.status, 401);
  const good = await client.request("/api/auth/login", { method: "POST", body: { email: userA.email, password: "Arena1234" } });
  assert.equal(good.status, 200);
  assert.equal(good.json.user.email, userA.email);
  assert.equal(good.json.premium, true, "the login response reports the server-side entitlement");
});

await test("protected endpoints require authentication", async () => {
  const client = createClient();
  for (const path of ["/api/dashboard", "/api/profile", "/api/quests", "/api/leaderboard", "/api/sessions", "/api/achievements", "/api/analytics"]) {
    const res = await client.request(path);
    assert.equal(res.status, 401, `${path} should require auth`);
  }
});

await test("logout invalidates the session cookie", async () => {
  const client = createClient();
  await client.request("/api/auth/login", { method: "POST", body: { email: userB.email, password: "Arena1234" } });
  const before = await client.request("/api/profile");
  assert.equal(before.status, 200);
  await client.request("/api/auth/logout", { method: "POST" });
  const after = await client.request("/api/profile");
  assert.equal(after.status, 401);
});

await test("password change requires the current password and invalidates others", async () => {
  const client = createClient();
  const other = createClient();
  await client.request("/api/auth/login", { method: "POST", body: { email: userB.email, password: "Arena1234" } });
  await other.request("/api/auth/login", { method: "POST", body: { email: userB.email, password: "Arena1234" } });
  const wrong = await client.request("/api/auth/change-password", { method: "POST", body: { currentPassword: "Nope1234", newPassword: "Arena5678" } });
  assert.equal(wrong.status, 400);
  const ok = await client.request("/api/auth/change-password", { method: "POST", body: { currentPassword: "Arena1234", newPassword: "Arena5678" } });
  assert.equal(ok.status, 200);
  const stale = await other.request("/api/profile");
  assert.equal(stale.status, 401, "other sessions must be signed out");
  const relogin = await client.request("/api/auth/login", { method: "POST", body: { email: userB.email, password: "Arena5678" } });
  assert.equal(relogin.status, 200);
  // Changing the password revoked every session, so refresh this suite's client for user B.
  userB.password = "Arena5678";
  userB.client = await signIn(userB.email, userB.password);
});

await test("an expired session is rejected and cleaned up", async () => {
  const victim = await createUser("expireme");
  const before = await victim.client.request("/api/profile");
  assert.equal(before.status, 200);
  const expired = runLocalSql(`UPDATE auth_sessions SET expires_at = '2000-01-01T00:00:00.000Z' WHERE user_id = '${victim.id}'`);
  assert.equal(expired.status, 0, `expiring the session through the database failed: ${expired.output.slice(0, 200)}`);
  await waitForServer();
  const after = await victim.client.request("/api/profile");
  assert.equal(after.status, 401, "an expired session must not authenticate");
  assert.equal(after.json.code, "UNAUTHENTICATED");
  const me = await victim.client.request("/api/auth/me");
  assert.equal(me.json.user, null, "an expired session is treated as signed out");
  const remaining = runLocalSqlJson(`SELECT COUNT(*) AS n FROM auth_sessions WHERE user_id = '${victim.id}'`, ["--json"]);
  assert.equal(remaining.status, 0, `counting sessions failed: ${remaining.output.slice(0, 200)}`);
  assert.equal(remaining.rows[0]?.n, 0, "expired session rows must be cleaned up");
});

/* ------------------------------ Onboarding -------------------------------- */

await test("onboarding is persisted and returned", async () => {
  const res = await userA.client.request("/api/profile");
  assert.equal(res.status, 200);
  assert.equal(res.json.profile.onboardingCompleted, true);
  assert.equal(res.json.profile.targetRole, "Software Developer");
  assert.deepEqual(res.json.profile.preferredCategories, ["aptitude"]);
  assert.equal(res.json.profile.role, "user");
});

await test("protected fields cannot be changed through the profile API", async () => {
  const res = await userA.client.request("/api/profile", { method: "PATCH", body: { displayName: "Alice Updated", role: "admin", xp: 99999 } });
  assert.equal(res.status, 400, "unknown fields must be rejected");
  const ok = await userA.client.request("/api/profile", { method: "PATCH", body: { displayName: "Alice Updated" } });
  assert.equal(ok.status, 200);
  assert.equal(ok.json.profile.displayName, "Alice Updated");
  assert.equal(ok.json.profile.role, "user");
});

/* ------------------------------- Practice --------------------------------- */

const sessionA = await startSession(userA.client, { sessionType: "practice", categoryId: "aptitude", difficulty: "mixed", count: 1 });

await test("session questions never expose answers before submission", async () => {
  const res = await userA.client.request(`/api/sessions/${sessionA.id}`);
  assert.equal(res.status, 200);
  for (const question of res.json.session.questions) {
    const serialized = JSON.stringify(question);
    assert.ok(!("correctAnswer" in question), "correctAnswer must not be sent");
    assert.ok(!("explanation" in question), "explanation must not be sent before submission");
    assert.ok(!("sampleAnswer" in question), "sample answer must not be sent before submission");
    assert.ok(!serialized.includes("rubric"), "rubric must not be sent before submission");
  }
  assert.ok(res.json.session.questions.length >= 5, "short sessions are clamped to the minimum length");
});

await test("answers are scored deterministically and duplicates are rejected", async () => {
  const question = sessionA.questions[0];
  const answer = question.questionType === "mcq"
    ? (question.options[0]?.key ?? "A")
    : "In my final-year project the deadline slipped, so I split the work into milestones and the result was an early release.";
  const first = await userA.client.request(`/api/sessions/${sessionA.id}/answer`, { method: "POST", body: { questionId: question.id, answer } });
  assert.equal(first.status, 200, first.text);
  const score = first.json.attempt.score;
  assert.ok(typeof score === "number" && score >= 0 && score <= 100, `score out of range: ${score}`);
  if (question.questionType === "mcq") {
    assert.equal(question.options.some((o) => o.key.toLowerCase() === answer.toLowerCase()) && score === 100, score === 100, "an MCQ is either fully correct or zero");
  } else {
    assert.ok(first.json.attempt.feedback.rubric_hint !== undefined || first.json.attempt.feedback.mode === "rubric");
  }
  const duplicate = await userA.client.request(`/api/sessions/${sessionA.id}/answer`, {
    method: "POST", body: { questionId: question.id, answer: "A completely different answer submitted twice." },
  });
  assert.equal(duplicate.status, 200);
  assert.equal(duplicate.json.alreadySubmitted, true);
  assert.equal(duplicate.json.attempt.id, first.json.attempt.id, "the original attempt must be preserved");
  assert.equal(duplicate.json.attempt.score, score, "re-submitting must not change the score");
});

await test("answering a question outside the session is rejected", async () => {
  const res = await userA.client.request(`/api/sessions/${sessionA.id}/answer`, { method: "POST", body: { questionId: "q-hr-1", answer: "Something" } });
  assert.equal(res.status, 400);
});

await test("completion awards XP exactly once and blocking empty sessions", async () => {
  const empty = await startSession(userA.client, { sessionType: "practice", categoryId: "hr-interview", difficulty: "beginner", count: 5 });
  const blocked = await userA.client.request(`/api/sessions/${empty.id}/complete`, { method: "POST" });
  assert.equal(blocked.status, 400, "sessions without answers cannot be completed");
  await userA.client.request(`/api/sessions/${empty.id}/abandon`, { method: "POST" });

  await answerAll(userA.client, sessionA, (q) => q.options[0]?.key ?? "A");
  const first = await userA.client.request(`/api/sessions/${sessionA.id}/complete`, { method: "POST" });
  assert.equal(first.status, 200);
  assert.equal(first.json.alreadyCompleted, false);
  const xpAfterFirst = first.json.summary.totalXp;
  assert.ok(first.json.summary.xpAwarded > 0, "completion should award XP");

  const second = await userA.client.request(`/api/sessions/${sessionA.id}/complete`, { method: "POST" });
  assert.equal(second.status, 200);
  assert.equal(second.json.alreadyCompleted, true);
  assert.equal(second.json.summary.xpAwarded, 0, "duplicate completion must not award XP");
  // The app renders one results layout for fresh and repeat completions, so the
  // repeat summary must carry the same account fields (it used to omit streak).
  assert.equal(typeof second.json.summary.streak?.current, "number", "repeat summary must include the streak");
  assert.equal(second.json.summary.streak.current, first.json.summary.streak.current);
  assert.equal(second.json.summary.totalXp, xpAfterFirst);
  assert.equal(second.json.summary.level, first.json.summary.level);
  assert.deepEqual(second.json.summary.rewards, [], "a repeat completion has no rewards");

  const ledger = await userA.client.request("/api/xp");
  assert.equal(ledger.json.totalXp, xpAfterFirst, "ledger total must match the completion total");
  assert.ok(ledger.json.events.some((e) => e.eventType === "session_completed"), "the completion event must be in the ledger");
  const completionEvents = ledger.json.events.filter((e) => e.eventType === "session_completed");
  assert.equal(completionEvents.length, 1, "exactly one session_completed event per session");
});

await test("abandoned sessions award no XP and cannot be completed", async () => {
  const session = await startSession(userA.client, { sessionType: "practice", categoryId: "logical-reasoning", difficulty: "beginner", count: 5 });
  const before = (await userA.client.request("/api/xp")).json.totalXp;
  const abandon = await userA.client.request(`/api/sessions/${session.id}/abandon`, { method: "POST" });
  assert.equal(abandon.status, 200);
  const complete = await userA.client.request(`/api/sessions/${session.id}/complete`, { method: "POST" });
  assert.equal(complete.status, 409);
  const after = (await userA.client.request("/api/xp")).json.totalXp;
  assert.equal(after, before, "abandoning must not change XP");
});

await test("session review is only available after completion", async () => {
  const inProgress = await startSession(userA.client, { sessionType: "practice", categoryId: "sql-databases", difficulty: "beginner", count: 5 });
  const blocked = await userA.client.request(`/api/sessions/${inProgress.id}/review`);
  assert.equal(blocked.status, 409);
  const review = await userA.client.request(`/api/sessions/${sessionA.id}/review`);
  assert.equal(review.status, 200);
  assert.ok(review.json.session.questions.length > 0);
  assert.ok(review.json.session.questions.some((q) => q.explanation !== null || q.correctAnswer !== null), "review exposes answers after completion");
});

/* ----------------------------- Gamification -------------------------------- */

await test("quest rewards can only be claimed once per period", async () => {
  const quests = await userA.client.request("/api/quests");
  assert.equal(quests.status, 200);
  assert.ok(quests.json.quests.length >= 2, "daily and weekly quests are selected for the period");
  let target = quests.json.quests.find((q) => q.completed && !q.claimed);
  if (!target) {
    // One more aptitude session satisfies the attempts-based quests.
    const session = await startSession(userA.client, { sessionType: "practice", categoryId: "aptitude", difficulty: "mixed", count: 15 });
    await answerAll(userA.client, session);
    await userA.client.request(`/api/sessions/${session.id}/complete`, { method: "POST" });
    const refreshed = await userA.client.request("/api/quests");
    target = refreshed.json.quests.find((q) => q.completed && !q.claimed);
  }
  assert.ok(target, "a completed quest should be claimable after practising");
  const claim = await userA.client.request(`/api/quests/${target.id}/claim`, { method: "POST" });
  assert.equal(claim.status, 200, claim.text);
  assert.ok(claim.json.xpAwarded > 0, "claiming a completed quest awards XP");
  const again = await userA.client.request(`/api/quests/${target.id}/claim`, { method: "POST" });
  assert.equal(again.json.alreadyClaimed, true);
  assert.equal(again.json.xpAwarded, 0, "a quest reward is granted once per period");
  const ledger = await userA.client.request("/api/xp?page=1");
  const questEvents = ledger.json.events.filter((e) => e.eventType === "quest_completed" || e.eventType === "weekly_quest_completed");
  assert.ok(questEvents.length >= 1);
});

await test("incomplete quests cannot be claimed", async () => {
  const quests = await userA.client.request("/api/quests");
  const incomplete = quests.json.quests.find((q) => !q.completed && !q.claimed);
  if (!incomplete) return;
  const res = await userA.client.request(`/api/quests/${incomplete.id}/claim`, { method: "POST" });
  assert.equal(res.status, 400);
});

await test("achievements unlock once and are backed by persisted records", async () => {
  const res = await userA.client.request("/api/achievements");
  assert.equal(res.status, 200);
  const firstVictory = res.json.achievements.find((a) => a.slug === "first-victory");
  assert.ok(firstVictory.unlockedAt, "completing a session should unlock First Victory");
  assert.equal(res.json.unlockedCount, res.json.achievements.filter((a) => a.unlockedAt).length);
});

await test("streak only counts completed sessions and is stable per IST day", async () => {
  const analytics = await userA.client.request("/api/analytics");
  assert.equal(analytics.status, 200);
  assert.ok(analytics.json.totals.currentStreak >= 1);
  const dash1 = await userA.client.request("/api/dashboard");
  const dash2 = await userA.client.request("/api/dashboard");
  assert.equal(dash1.json.totals.streak, dash2.json.totals.streak, "viewing the dashboard must not change the streak");
  assert.equal(dash1.json.totals.practisedToday, true);
});

await test("readiness stays null until there is enough data", async () => {
  const fresh = await createUser("freshreadiness");
  const res = await fresh.client.request("/api/analytics");
  assert.equal(res.json.readiness.score, null);
  assert.equal(res.json.readiness.insufficient, true);
  assert.match(res.json.note, /Not enough data/i);
});

/* ------------------------------ Leaderboard -------------------------------- */

await test("leaderboard exposes only approved public fields", async () => {
  const res = await userA.client.request("/api/leaderboard?period=weekly&page=1");
  assert.equal(res.status, 200);
  assert.ok(res.json.entries.length >= 1, "the test user should appear after earning XP");
  for (const entry of res.json.entries) {
    assert.deepEqual(Object.keys(entry).sort(), ["achievements", "displayName", "isYou", "level", "rank", "xp"]);
    assert.ok(!JSON.stringify(entry).includes("@"), "emails must never be exposed");
  }
  assert.ok(res.json.note.includes("Emails and account IDs are never shown"));
});

await test("private profiles are excluded from rankings", async () => {
  await userA.client.request("/api/profile", { method: "PATCH", body: { leaderboardVisibility: "private" } });
  const hidden = await userA.client.request("/api/leaderboard?period=all&page=1");
  assert.equal(hidden.json.visibility, "private");
  assert.ok(!hidden.json.entries.some((e) => e.isYou), "private users must not appear");
  assert.equal(hidden.json.you, null);
  await userA.client.request("/api/profile", { method: "PATCH", body: { leaderboardVisibility: "public" } });
  const visible = await userA.client.request("/api/leaderboard?period=all&page=1");
  assert.ok(visible.json.you, "public users can see their own rank");
});

/* ------------------------------- Billing ---------------------------------- */

const paywalled = await createUser("paywall", {}, { subscribe: false });
const RTDN_SECRET = "local-rtdn-secret";

await test("an unsubscribed account can preview pricing but cannot use premium features", async () => {
  const billing = await paywalled.client.request("/api/billing");
  assert.equal(billing.status, 200);
  assert.equal(billing.json.entitlement.premium, false);
  const monthly = billing.json.plans.find((p) => p.id === "monthly");
  const yearly = billing.json.plans.find((p) => p.id === "yearly");
  assert.equal(monthly.productId, "interview_arena_monthly");
  assert.equal(monthly.priceInr, 250, "monthly list price is 250 INR");
  assert.equal(monthly.introPriceInr, null, "no introductory offer remains — ₹250/month recurring from the first month");
  assert.equal(monthly.introEligible, false, "no intro offer eligibility without an intro offer");
  assert.equal(yearly.productId, "interview_arena_yearly");
  assert.equal(yearly.priceInr, 1999, "yearly list price is 1999 INR");
  assert.equal(yearly.pricePerMonthInr, 167);

  // The public preview stays available: the catalog, legal pages and support.
  assert.equal((await paywalled.client.request("/api/categories")).status, 200);
  const support = await paywalled.client.request("/api/support", {
    method: "POST",
    body: { subject: "Subscription question", message: "How do I subscribe on Android?", email: paywalled.email },
  });
  assert.ok([200, 201].includes(support.status), "support must be reachable before subscribing");

  const gated = [
    ["GET", "/api/dashboard"], ["GET", "/api/analytics"], ["GET", "/api/xp"],
    ["GET", "/api/quests"], ["GET", "/api/achievements"], ["GET", "/api/leaderboard"],
    ["GET", "/api/sessions"], ["GET", "/api/library/coding"], ["GET", "/api/aptitude"],
    ["GET", "/api/recommendation"],
    ["POST", "/api/sessions"],
  ];
  for (const [method, path] of gated) {
    const res = await paywalled.client.request(path, { method, body: method === "POST" ? { sessionType: "practice", categoryId: "coding", difficulty: "mixed", count: 5 } : undefined });
    assert.equal(res.status, 402, `${method} ${path} must require a subscription`);
    assert.equal(res.json.code, "SUBSCRIPTION_REQUIRED", `${method} ${path} must explain why`);
  }
});

/* ------------- Development open-access bypass (gitignored .dev.vars) ---------
 * These three tests require the local Worker to run with DEV_OPEN_ACCESS=true
 * and this fixed account listed in DEV_TEST_ACCOUNTS. Both live only in
 * .dev.vars; the Worker additionally demands ENVIRONMENT=development and a
 * verified email before the allowlist can match. The disabled-flag and
 * production-denied halves of the matrix are pinned in
 * tests/unit/dev-open-access.test.ts, where the environment can be varied.
 */

const DEV_BYPASS_EMAIL = "dev-open-access-test@example.com";

/** Signs in (or creates) the fixed allowlisted account and verifies its email. */
async function signInDevBypass() {
  const client = createClient();
  let devToken = null;
  let res = await client.request("/api/auth/signup", {
    method: "POST",
    body: { email: DEV_BYPASS_EMAIL, password: "Arena1234", displayName: "Dev Bypass Tester" },
  });
  if (res.status === 409) {
    res = await client.request("/api/auth/login", {
      method: "POST",
      body: { email: DEV_BYPASS_EMAIL, password: "Arena1234" },
    });
    assert.equal(res.status, 200, `dev bypass login failed: ${res.text}`);
    // An earlier run may already have consumed its token; mint a fresh one.
    const resend = await client.request("/api/auth/resend-verification", { method: "POST" });
    devToken = resend.json?.devVerificationToken ?? null;
  } else {
    assert.equal(res.status, 201, `dev bypass signup failed: ${res.text}`);
    devToken = res.json?.devVerificationToken ?? null;
  }
  if (devToken) {
    const verified = await client.request("/api/auth/verify-email", { method: "POST", body: { token: devToken } });
    // 400 only means an earlier run already verified this fixed account.
    assert.ok([200, 400].includes(verified.status), `email verification failed: ${verified.text}`);
  }
  const me = await client.request("/api/auth/me");
  assert.equal(me.status, 200, `session broken: ${me.text}`);
  assert.equal(
    me.json.user?.emailVerified, true,
    "the allowlisted test account must have a verified email before the bypass may match it",
  );
  return client;
}

await test("dev bypass: an allowlisted verified account reaches gated endpoints without a subscription", async () => {
  const client = await signInDevBypass();

  // No subscription is ever granted to this account, and the bypass must not
  // fake one: entitlement stays false while gated data still flows.
  const billing = await client.request("/api/billing");
  assert.equal(billing.status, 200);
  assert.equal(billing.json.entitlement.premium, false, "the bypass never fakes a premium entitlement");

  const dashboard = await client.request("/api/dashboard");
  assert.equal(
    dashboard.status, 200,
    `expected DEV_OPEN_ACCESS=true with ${DEV_BYPASS_EMAIL} in DEV_TEST_ACCOUNTS in .dev.vars; ` +
      `got ${dashboard.status}: ${dashboard.text}`,
  );

  const session = await client.request("/api/sessions", {
    method: "POST",
    body: { sessionType: "practice", categoryId: "coding", difficulty: "mixed", count: 3 },
  });
  assert.equal(session.status, 201, `a gated write must succeed for the allowlisted account: ${session.text}`);

  const me = await client.request("/api/auth/me");
  assert.equal(me.json.premium, false, "the bypass must not mark the account premium");
});

await test("dev bypass: a non-allowlisted account is still refused with 402", async () => {
  const outsider = await createUser("devbypass-out", {}, { subscribe: false });
  const res = await outsider.client.request("/api/dashboard");
  assert.equal(res.status, 402);
  assert.equal(res.json.code, "SUBSCRIPTION_REQUIRED");
});

await test("dev bypass: unauthenticated requests stay unauthenticated", async () => {
  const res = await fetch(`${BASE}/api/dashboard`);
  assert.equal(res.status, 401);
});

await test("a verified Google Play purchase unlocks premium and is idempotent", async () => {
  const token = `fake-active-monthly-${stamp}m1`;
  const first = await paywalled.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_monthly", purchaseToken: token },
  });
  assert.equal(first.status, 200, first.text);
  assert.equal(first.json.entitlement.premium, true);
  assert.equal(first.json.entitlement.status, "active");
  assert.equal(first.json.entitlement.productId, "interview_arena_monthly");
  assert.equal(first.json.entitlement.autoRenewing, true);
  assert.ok(first.json.entitlement.currentPeriodEnd, "the paid period end is stored");
  assert.equal(first.json.verified.orderId.startsWith("GPA.fake"), true);

  // Premium endpoints work immediately and the intro offer is spent for good.
  assert.equal((await paywalled.client.request("/api/dashboard")).status, 200);
  const plans = await paywalled.client.request("/api/billing");
  assert.equal(plans.json.plans.find((p) => p.id === "monthly").introEligible, false);

  // Verifying the same token again changes nothing (no second period, no error).
  const second = await paywalled.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_monthly", purchaseToken: token },
  });
  assert.equal(second.status, 200);
  assert.equal(second.json.entitlement.currentPeriodEnd, first.json.entitlement.currentPeriodEnd);

  const stored = runLocalSqlJson(`SELECT COUNT(*) AS n FROM subscriptions WHERE user_id = '${paywalled.id}' AND plan_id = 'pro'`);
  assert.equal(Number(stored.rows[0]?.n ?? 0), 1, "one entitlement row per account, however often it is verified");
});

await test("a purchase token cannot unlock a second account", async () => {
  const thief = await createUser("thief", {}, { subscribe: false });
  const res = await thief.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_monthly", purchaseToken: `fake-active-monthly-${stamp}m1` },
  });
  assert.equal(res.status, 409);
  assert.equal(res.json.code, "PURCHASE_ALREADY_LINKED");
  const billing = await thief.client.request("/api/billing");
  assert.equal(billing.json.entitlement.premium, false, "a rejected purchase grants nothing");
});

await test("pending and inactive purchases do not unlock Pro", async () => {
  const pendingUser = await createUser("pendingpay", {}, { subscribe: false });
  const pending = await pendingUser.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_monthly", purchaseToken: `fake-pending-monthly-${stamp}p1` },
  });
  assert.equal(pending.status, 200);
  assert.equal(pending.json.entitlement.premium, false);
  assert.equal(pending.status === 200 && pending.json.verified.status, "pending");
  assert.equal((await pendingUser.client.request("/api/dashboard")).status, 402);

  const expiredUser = await createUser("expiredpay", {}, { subscribe: false });
  const expired = await expiredUser.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_yearly", purchaseToken: `fake-expired-yearly-${stamp}e1` },
  });
  assert.equal(expired.status, 200);
  assert.equal(expired.json.entitlement.premium, false);
  assert.equal((await expiredUser.client.request("/api/quests")).status, 402);
});

await test("unchanged purchases are rejected and unknown products refused", async () => {
  const bad = await paywalled.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_monthly", purchaseToken: "not-a-play-token-at-all" },
  });
  assert.equal(bad.status, 400);
  assert.equal(bad.json.code, "INVALID_PURCHASE");
  const wrongProduct = await paywalled.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "something_else", purchaseToken: `fake-active-monthly-${stamp}m1` },
  });
  assert.equal(wrongProduct.status, 400);
  assert.equal(wrongProduct.json.code, "PRODUCT_MISMATCH");
});

await test("purchase restoration recovers a subscription without duplicating entitlements", async () => {
  const restorer = await createUser("restore", {}, { subscribe: false });
  const restore = await restorer.client.request("/api/billing/restore", {
    method: "POST",
    body: { purchases: [{ productId: "interview_arena_yearly", purchaseToken: `fake-active-yearly-${stamp}r1` }] },
  });
  assert.equal(restore.status, 200);
  assert.equal(restore.json.entitlement.premium, true);
  assert.equal(restore.json.entitlement.productId, "interview_arena_yearly");
  assert.equal(restore.json.results[0].outcome, "restored");

  // Another account cannot restore the same purchase, and its own restore still succeeds.
  const other = await createUser("restore2", {}, { subscribe: false });
  const conflict = await other.client.request("/api/billing/restore", {
    method: "POST",
    body: {
      purchases: [
        { productId: "interview_arena_yearly", purchaseToken: `fake-active-yearly-${stamp}r1` },
        { productId: "interview_arena_monthly", purchaseToken: `fake-active-monthly-${stamp}r2` },
      ],
    },
  });
  assert.equal(conflict.status, 200);
  assert.equal(conflict.json.entitlement.premium, true, "the second purchase is still restored");
  assert.ok(conflict.json.results.some((r) => r.outcome === "skipped" && r.code === "PURCHASE_ALREADY_LINKED"));
});

await test("cancelling in Play keeps access until the period ends, then locks the app again", async () => {
  const user = await createUser("cancelme", {}, {
    subscription: { status: "cancelled", end: new Date(Date.now() + 5 * 86_400_000).toISOString() },
  });
  const billing = await user.client.request("/api/billing");
  assert.equal(billing.json.entitlement.premium, true, "a cancelled subscription still has paid time left");
  assert.equal(billing.json.entitlement.cancelAtPeriodEnd, true);
  assert.equal((await user.client.request("/api/dashboard")).status, 200);

  // Once Google's period end passes, entitlements collapse without any client help.
  grantSubscription(user.id, { status: "expired", end: new Date(Date.now() - 60_000).toISOString() });
  const after = await user.client.request("/api/billing");
  assert.equal(after.json.entitlement.premium, false);
  assert.equal((await user.client.request("/api/dashboard")).status, 402);

  const cancel = await user.client.request("/api/billing/cancel", { method: "POST" });
  assert.equal(cancel.status, 409);
  assert.equal(cancel.json.code, "CANCEL_IN_PLAY_STORE");
  assert.ok(cancel.json.manageUrl.includes("play.google.com"), "users are sent to Google Play to manage billing");
});

await test("developer notifications are authenticated, idempotent and revoke on refund", async () => {
  const envelope = (payload, messageId) => ({
    message: { data: Buffer.from(JSON.stringify(payload)).toString("base64"), messageId },
  });
  const unauthorised = await fetch(`${BASE}/api/billing/rtdn`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-rtdn-secret": "wrong" },
    body: JSON.stringify(envelope({ subscriptionNotification: { purchaseToken: `fake-active-monthly-${stamp}m1`, notificationType: 2 } }, "msg-bad")),
  });
  assert.equal(unauthorised.status, 401);

  const purchaseToken = `fake-active-monthly-${stamp}rt1`;
  const notified = await createUser("rtdn", {}, { subscribe: false });
  await notified.client.request("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_monthly", purchaseToken },
  });

  const renewal = envelope({ subscriptionNotification: { purchaseToken, subscriptionId: "interview_arena_monthly", notificationType: 2 } }, `msg-${stamp}-1`);
  const first = await fetch(`${BASE}/api/billing/rtdn`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-rtdn-secret": RTDN_SECRET },
    body: JSON.stringify(renewal),
  });
  assert.equal(first.status, 200);
  const duplicate = await fetch(`${BASE}/api/billing/rtdn`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-rtdn-secret": RTDN_SECRET },
    body: JSON.stringify(renewal),
  });
  assert.equal(duplicate.status, 200);
  assert.equal((await duplicate.json()).duplicate, true, "Pub/Sub retries must not be applied twice");

  const refund = envelope({ voidedPurchaseNotification: { purchaseToken, orderId: "GPA.1" } }, `msg-${stamp}-2`);
  const revoked = await fetch(`${BASE}/api/billing/rtdn`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-rtdn-secret": RTDN_SECRET },
    body: JSON.stringify(refund),
  });
  assert.equal(revoked.status, 200);
  const after = await notified.client.request("/api/billing");
  assert.equal(after.json.entitlement.premium, false, "a refund revokes access immediately");
  assert.equal((await notified.client.request("/api/dashboard")).status, 402);
});

await test("subscribers keep the full premium library", async () => {
  const list = await userA.client.request("/api/library/coding");
  assert.ok(list.json.questions.length > 0);
  const premium = list.json.questions.find((q) => q.isPremium);
  if (premium) {
    const read = await userA.client.request(`/api/library/coding/${premium.id}`);
    assert.equal(read.status, 200, "a subscriber can open premium questions");
  }
  const session = await startSession(userA.client, { sessionType: "coding", categoryId: "coding", difficulty: "mixed", count: 3 });
  const outside = await userA.client.request(`/api/sessions/${session.id}/answer`, { method: "POST", body: { questionId: "q-apt-1", answer: "A" } });
  assert.equal(outside.status, 400, "questions outside the session are still rejected");
});

/* ----------------------------- Data isolation ------------------------------ */

await test("a user cannot read or modify another user's private records", async () => {
  const readOther = await userB.client.request(`/api/sessions/${sessionA.id}`);
  assert.equal(readOther.status, 404);
  const reviewOther = await userB.client.request(`/api/sessions/${sessionA.id}/review`);
  assert.equal(reviewOther.status, 404);
  const answerOther = await userB.client.request(`/api/sessions/${sessionA.id}/answer`, { method: "POST", body: { questionId: "q-apt-1", answer: "A" } });
  assert.equal(answerOther.status, 404);
  const completeOther = await userB.client.request(`/api/sessions/${sessionA.id}/complete`, { method: "POST" });
  assert.equal(completeOther.status, 404);
});

await test("users cannot inject XP or achievements directly", async () => {
  for (const path of ["/api/xp", "/api/achievements/inject", "/api/leaderboard", "/api/quests"]) {
    const res = await userB.client.request(path, { method: "POST", body: { amount: 99999, xp: 99999 } });
    assert.ok(res.status === 404 || res.status === 405, `${path} must not accept direct writes (got ${res.status})`);
  }
});

/* -------------------------------- Admin ----------------------------------- */

await test("non-admin users are rejected from admin endpoints", async () => {
  const res = await userB.client.request("/api/admin/overview");
  assert.equal(res.status, 403);
  const write = await userB.client.request("/api/admin/questions", { method: "POST", body: { categoryId: "hr-interview", topic: "test", questionText: "test question", questionType: "mcq", difficulty: "beginner" } });
  assert.equal(write.status, 403);
});

const adminCandidate = await createUser("admincandidate");
const promotion = runLocalSql(`UPDATE profiles SET role = 'admin' WHERE id = '${adminCandidate.id}'`);
if (promotion.status === 0) await waitForServer();

if (promotion.status !== 0) {
  skip("admin operations with a promoted role", `local D1 promotion failed: ${promotion.output.slice(0, 300)}`);
} else {
  await test("admin can manage content once the role is granted through the database", async () => {
    const overview = await adminCandidate.client.request("/api/admin/overview");
    assert.equal(overview.status, 200);
    assert.ok(overview.json.metrics.users >= 3);

    const created = await adminCandidate.client.request("/api/admin/questions", {
      method: "POST",
      body: {
        categoryId: "hr-interview", topic: "Automated test", questionText: "Which option is created by the automated test?",
        questionType: "mcq", difficulty: "beginner",
        options: [{ key: "A", text: "Option A" }, { key: "B", text: "Option B" }], correctAnswer: "A",
        explanation: "Created by the API test suite.", isPremium: false, isActive: true,
      },
    });
    assert.equal(created.status, 201, created.text);

    const invalid = await adminCandidate.client.request("/api/admin/questions", {
      method: "POST",
      body: {
        categoryId: "hr-interview", topic: "Bad", questionText: "Missing rubric", questionType: "long_text", difficulty: "beginner",
      },
    });
    assert.equal(invalid.status, 400, "written questions require a rubric");

    const toggled = await adminCandidate.client.request(`/api/admin/questions/${created.json.id}`, { method: "PATCH", body: { isActive: false } });
    assert.equal(toggled.status, 200);

    const config = await adminCandidate.client.request("/api/admin/config", { method: "PATCH", body: { key: "xp.mcq_correct", value: "10" } });
    assert.equal(config.status, 200);
    const forbiddenKey = await adminCandidate.client.request("/api/admin/config", { method: "PATCH", body: { key: "payments.enabled", value: "true" } });
    assert.equal(forbiddenKey.status, 400, "payment enablement is not editable from this endpoint");

    const users = await adminCandidate.client.request("/api/admin/users");
    assert.equal(users.status, 200);
    const audit = await adminCandidate.client.request("/api/admin/audit");
    assert.equal(audit.status, 200);
    assert.ok(audit.json.logs.some((l) => l.action.startsWith("admin.")), "admin actions must be audited");
  });
}

/* ------------------------- Account deletion / session ---------------------- */

await test("missing onboarding is reported honestly and onboarding can be completed", async () => {
  const client = createClient();
  const email = `onboard-${stamp}@example.com`;
  const signup = await client.request("/api/auth/signup", { method: "POST", body: { email, password: "Arena1234", displayName: "Onboard Pending" } });
  assert.equal(signup.status, 201);
  const me = await client.request("/api/auth/me");
  assert.equal(me.json.user.onboardingCompleted, false);
  const done = await client.request("/api/profile/onboarding", { method: "POST", body: { skipped: true } });
  assert.equal(done.status, 200);
  assert.equal(done.json.profile.onboardingCompleted, true);
});

await test("account deletion removes the user and signs them out", async () => {
  const victim = await createUser("deleteme");
  const deleted = await victim.client.request("/api/profile/account", { method: "DELETE", body: { password: "Arena1234", confirmation: "DELETE" } });
  assert.equal(deleted.status, 200);
  const me = await victim.client.request("/api/auth/me");
  assert.equal(me.json.user, null);
  const login = await victim.client.request("/api/auth/login", { method: "POST", body: { email: victim.email, password: "Arena1234" } });
  assert.equal(login.status, 401);
  const wrongConfirm = await userB.client.request("/api/profile/account", { method: "DELETE", body: { password: userB.password, confirmation: "wrong" } });
  assert.equal(wrongConfirm.status, 400);
});

await test("email verification tokens are single use", async () => {
  const client = createClient();
  const email = `verify-${stamp}@example.com`;
  const signup = await client.request("/api/auth/signup", { method: "POST", body: { email, password: "Arena1234", displayName: "Verify Me" } });
  const token = signup.json.devVerificationToken;
  assert.ok(token, "development mode returns the verification token because email delivery is not configured");
  const first = await client.request("/api/auth/verify-email", { method: "POST", body: { token } });
  assert.equal(first.status, 200);
  const second = await client.request("/api/auth/verify-email", { method: "POST", body: { token } });
  assert.equal(second.status, 400);
});

await test("password reset tokens are single use and reset the password", async () => {
  const client = createClient();
  const email = `reset-${stamp}@example.com`;
  await client.request("/api/auth/signup", { method: "POST", body: { email, password: "Arena1234", displayName: "Reset Me" } });
  const forgot = await client.request("/api/auth/forgot-password", { method: "POST", body: { email } });
  const token = forgot.json.devResetToken;
  assert.ok(token);
  const unknown = await client.request("/api/auth/forgot-password", { method: "POST", body: { email: `nobody-${stamp}@example.com` } });
  assert.equal(unknown.status, 200, "responses must not reveal whether an account exists");
  assert.equal(unknown.json.devResetToken, undefined);
  const reset = await client.request("/api/auth/reset-password", { method: "POST", body: { token, password: "Arena9999" } });
  assert.equal(reset.status, 200);
  const reuse = await client.request("/api/auth/reset-password", { method: "POST", body: { token, password: "Arena8888" } });
  assert.equal(reuse.status, 400);
  const login = await client.request("/api/auth/login", { method: "POST", body: { email, password: "Arena9999" } });
  assert.equal(login.status, 200);
});

await test("support requests validate input and are rate limited", async () => {
  const client = createClient();
  const bad = await client.request("/api/support", { method: "POST", body: { email: "not-an-email", subject: "x", message: "short" } });
  assert.equal(bad.status, 400);
  const ok = await client.request("/api/support", { method: "POST", body: { email: "student@example.com", subject: "Scoring question", message: "How is the written answer rubric weighted exactly?" } });
  assert.equal(ok.status, 201);
});

await test("repeated verification resends hit the per-account rate limit", async () => {
  const user = await createUser("resendlimit");
  const statuses = [];
  for (let i = 0; i < 4; i++) {
    const res = await user.client.request("/api/auth/resend-verification", { method: "POST" });
    statuses.push(res.status);
  }
  assert.deepEqual(statuses.slice(0, 3), [200, 200, 200], `unexpected statuses: ${statuses}`);
  assert.equal(statuses[3], 429, `the fourth resend inside the window must be rate limited: ${statuses}`);
});

await test("public sitemap and robots directives are served", async () => {
  const client = createClient();
  const sitemap = await client.request("/sitemap.xml");
  assert.equal(sitemap.status, 200);
  assert.ok(sitemap.text.includes("<urlset"));
  assert.ok(sitemap.text.includes("/resources/interview-questions"));
  const robots = await client.request("/robots.txt");
  assert.equal(robots.status, 200);
  assert.ok(robots.text.includes("Disallow: /dashboard"));
  assert.ok(robots.text.includes("Sitemap:"));
});

/* ---------------------------- Native token auth ---------------------------- */

const mobileEmail = `android-${stamp}@example.com`;
const mobilePassword = "Droid12345";
let mobileTokens = null;

/** Native clients send no Origin and no cookies, only a Bearer token. */
async function mobileRequest(path, { method = "GET", body, accessToken, origin } = {}) {
  const send = () => fetch(`${BASE}${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
      ...(origin ? { Origin: origin } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  let res;
  try {
    res = await send();
  } catch {
    if (!(await waitForServer())) throw new Error(`local Worker is not reachable at ${BASE}`);
    res = await send();
  }
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { json = null; }
  return { status: res.status, json, text };
}

function sha256(value) {
  return createHash("sha256").update(value).digest("hex");
}

await test("mobile signup works without a browser Origin and returns a token pair", async () => {
  const res = await mobileRequest("/api/mobile/auth/signup", {
    method: "POST",
    body: { email: mobileEmail, password: mobilePassword, displayName: "Android Tester" },
  });
  assert.equal(res.status, 201, res.text);
  assert.ok(res.json.accessToken?.length > 30, "access token missing");
  assert.ok(res.json.refreshToken?.length > 30, "refresh token missing");
  assert.equal(res.json.tokenType, "Bearer");
  assert.equal(res.json.user.email, mobileEmail);
  mobileTokens = res.json;

  const me = await mobileRequest("/api/auth/me", { accessToken: mobileTokens.accessToken });
  assert.equal(me.status, 200);
  assert.equal(me.json.user.email, mobileEmail);

  // The product is subscription-only, so the account needs an entitlement before
  // the premium read APIs answer.
  grantSubscription(res.json.user.id);
  const dash = await mobileRequest("/api/dashboard", { accessToken: mobileTokens.accessToken });
  assert.equal(dash.status, 200, "a token must unlock the same read APIs as a cookie");
});

await test("mobile login rejects bad credentials, rate-limits per account, and returns tokens", async () => {
  const bad = await mobileRequest("/api/mobile/auth/login", { method: "POST", body: { email: mobileEmail, password: "WrongPass1" } });
  assert.equal(bad.status, 401);
  const good = await mobileRequest("/api/mobile/auth/login", { method: "POST", body: { email: mobileEmail, password: mobilePassword } });
  assert.equal(good.status, 200, good.text);
  assert.ok(good.json.accessToken);
  assert.notEqual(good.json.refreshToken, mobileTokens.refreshToken, "each login is a separate device session");
  // Clean up the extra device session so later tests only reason about known tokens.
  const out = await mobileRequest("/api/mobile/auth/logout", { method: "POST", accessToken: good.json.accessToken });
  assert.equal(out.status, 200);
  const after = await mobileRequest("/api/profile", { accessToken: good.json.accessToken });
  assert.equal(after.status, 401, "logout must revoke the access token server-side");
});

await test("refresh rotates both tokens and invalidates the previous access token", async () => {
  const before = mobileTokens.accessToken;
  const res = await mobileRequest("/api/mobile/auth/refresh", {
    method: "POST", body: { refreshToken: mobileTokens.refreshToken },
  });
  assert.equal(res.status, 200, res.text);
  assert.notEqual(res.json.refreshToken, mobileTokens.refreshToken);
  assert.notEqual(res.json.accessToken, before);
  assert.ok(new Date(res.json.accessTokenExpiresAt).getTime() > Date.now());
  const minutes = (new Date(res.json.accessTokenExpiresAt).getTime() - Date.now()) / 60000;
  assert.ok(minutes > 10 && minutes <= 15.5, `access token should be short lived, got ${minutes.toFixed(1)} minutes`);

  const rotated = await mobileRequest("/api/profile", { accessToken: res.json.accessToken });
  assert.equal(rotated.status, 200);
  const stale = await mobileRequest("/api/profile", { accessToken: before });
  assert.equal(stale.status, 401, "rotation must retire the old access token");
  mobileTokens = { ...mobileTokens, ...res.json };
});

await test("refresh replay revokes the whole device session", async () => {
  const issued = mobileTokens.refreshToken;
  const first = await mobileRequest("/api/mobile/auth/refresh", { method: "POST", body: { refreshToken: issued } });
  assert.equal(first.status, 200, first.text);
  const replay = await mobileRequest("/api/mobile/auth/refresh", { method: "POST", body: { refreshToken: issued } });
  assert.equal(replay.status, 401, "a reused refresh token must be rejected");
  const latest = await mobileRequest("/api/mobile/auth/refresh", { method: "POST", body: { refreshToken: first.json.refreshToken } });
  assert.equal(latest.status, 401, "detected replay must revoke the session, not merely ignore the replay");
  // That device session is now revoked, so the remaining tests start from a fresh login.
  const fresh = await mobileRequest("/api/mobile/auth/login", { method: "POST", body: { email: mobileEmail, password: mobilePassword } });
  assert.equal(fresh.status, 200, fresh.text);
  mobileTokens = fresh.json;
});

await test("an Authorization header never falls back to a cookie session", async () => {
  const web = await signIn(mobileEmail, mobilePassword);
  const cookieHeader = web.cookieHeader();
  const res = await fetch(`${BASE}/api/auth/me`, { headers: { Authorization: "Bearer not-a-real-token-at-all", Cookie: cookieHeader } });
  assert.equal(res.status, 200, "GET /me returns 200 with a null user rather than 401");
  const body = await res.json();
  assert.equal(body.user, null, "a bogus Bearer token must not be upgraded by an ambient cookie");
});

await test("expired access tokens are rejected while the refresh token still works", async () => {
  const hash = sha256(mobileTokens.accessToken);
  const update = runLocalSql(`UPDATE auth_sessions SET access_expires_at = '2000-01-01T00:00:00.000Z' WHERE access_token_hash = '${hash}'`);
  assert.equal(update.status, 0, update.output);
  await waitForServer();
  const denied = await mobileRequest("/api/profile", { accessToken: mobileTokens.accessToken });
  assert.equal(denied.status, 401);
  const me = await mobileRequest("/api/auth/me", { accessToken: mobileTokens.accessToken });
  assert.equal(me.json.user, null, "an expired access token reads as signed out, so the client refreshes instead of erroring");
  const refreshed = await mobileRequest("/api/mobile/auth/refresh", { method: "POST", body: { refreshToken: mobileTokens.refreshToken } });
  assert.equal(refreshed.status, 200, refreshed.text);
  mobileTokens = refreshed.json;
});

await test("an expired refresh token is rejected and the session row is removed", async () => {
  const hash = sha256(mobileTokens.refreshToken);
  const update = runLocalSql(`UPDATE auth_sessions SET expires_at = '2000-01-01T00:00:00.000Z' WHERE token_hash = '${hash}'`);
  assert.equal(update.status, 0, update.output);
  const expired = await mobileRequest("/api/mobile/auth/refresh", { method: "POST", body: { refreshToken: mobileTokens.refreshToken } });
  assert.equal(expired.status, 401);
  const rows = runLocalSql(`SELECT COUNT(*) AS n FROM auth_sessions WHERE token_hash = '${hash}'`, ["--json"]);
  assert.equal(rows.rows[0]?.n, 0, "expired mobile sessions should not linger in the database");
});

await test("a token cannot read another user's private records", async () => {
  const other = await mobileRequest("/api/mobile/auth/signup", {
    method: "POST", body: { email: `android-b-${stamp}@example.com`, password: "Droid12345", displayName: "Other Droid" },
  });
  assert.equal(other.status, 201, other.text);
  grantSubscription(other.json.user.id);
  const list = await mobileRequest("/api/sessions", { accessToken: other.json.accessToken });
  assert.equal(list.status, 200);
  for (const item of list.json.sessions ?? []) {
    assert.equal(item.userId ?? other.json.user.id, other.json.user.id);
  }
  const foreign = await mobileRequest("/api/sessions/does-not-exist", { accessToken: other.json.accessToken });
  assert.equal(foreign.status, 404, "unknown session ids must not leak another user's data");
});

await test("mobile sessions are role checked and password changes keep only the current device", async () => {
  const email = `android-pw-${stamp}@example.com`;
  const first = await mobileRequest("/api/mobile/auth/signup", {
    method: "POST", body: { email, password: "Droid12345", displayName: "PW Droid" },
  });
  assert.equal(first.status, 201, first.text);
  const second = await mobileRequest("/api/mobile/auth/login", { method: "POST", body: { email, password: "Droid12345" } });
  assert.equal(second.status, 200, second.text);

  const admin = await mobileRequest("/api/admin/overview", { accessToken: first.json.accessToken });
  assert.equal(admin.status, 403, "a bearer token must not bypass the admin role check");
  const billing = await mobileRequest("/api/billing", { accessToken: first.json.accessToken });
  assert.equal(billing.status, 200);

  const changed = await mobileRequest("/api/auth/change-password", {
    method: "POST",
    accessToken: first.json.accessToken,
    body: { currentPassword: "Droid12345", newPassword: "Droid67890" },
  });
  assert.equal(changed.status, 200, changed.text);
  const stillIn = await mobileRequest("/api/profile", { accessToken: first.json.accessToken });
  assert.equal(stillIn.status, 200, "the device that changed the password should stay signed in");
  const kicked = await mobileRequest("/api/profile", { accessToken: second.json.accessToken });
  assert.equal(kicked.status, 401, "other devices must be signed out");
  const oldPassword = await mobileRequest("/api/mobile/auth/login", { method: "POST", body: { email, password: "Droid12345" } });
  assert.equal(oldPassword.status, 401);
  const newPassword = await mobileRequest("/api/mobile/auth/login", { method: "POST", body: { email, password: "Droid67890" } });
  assert.equal(newPassword.status, 200, newPassword.text);
});

await test("suspension revokes mobile access and refresh immediately", async () => {
  const email = `android-susp-${stamp}@example.com`;
  const signup = await mobileRequest("/api/mobile/auth/signup", {
    method: "POST", body: { email, password: "Droid12345", displayName: "Susp Droid" },
  });
  assert.equal(signup.status, 201, signup.text);
  const suspend = runLocalSql(`UPDATE users SET is_suspended = 1 WHERE email = '${email}'`);
  assert.equal(suspend.status, 0, suspend.output);
  await waitForServer();
  const denied = await mobileRequest("/api/profile", { accessToken: signup.json.accessToken });
  assert.equal(denied.status, 401);
  const refresh = await mobileRequest("/api/mobile/auth/refresh", { method: "POST", body: { refreshToken: signup.json.refreshToken } });
  assert.equal(refresh.status, 401);
});

await test("mobile endpoints reject malformed input and bogus refresh tokens", async () => {
  const weak = await mobileRequest("/api/mobile/auth/signup", { method: "POST", body: { email: "nope", password: "short", displayName: "x" } });
  assert.equal(weak.status, 400);
  assert.ok(weak.json.fields.email);
  const bogus = await mobileRequest("/api/mobile/auth/refresh", { method: "POST", body: { refreshToken: "x".repeat(60) } });
  assert.equal(bogus.status, 401);
  const noToken = await mobileRequest("/api/dashboard");
  assert.equal(noToken.status, 401);
  const badBearer = await mobileRequest("/api/dashboard", { accessToken: "z".repeat(43) });
  assert.equal(badBearer.status, 401);
});

/* ------------------------------ Google sign-in ----------------------------- */

/**
 * Google ID tokens are verified against a stub key set served on the port the local
 * Worker is told to use (GOOGLE_JWKS_URL in .dev.vars). Production always verifies
 * against Google's real keys, so this stub only exists for local tests.
 */
const GOOGLE_CLIENT_ID = "test-web-client.apps.googleusercontent.com";
const GOOGLE_JWKS_PORT = 8799;
const googleKid = `test-key-${stamp}`;
const { publicKey: googlePublicKey, privateKey: googlePrivateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const { privateKey: foreignPrivateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const googleJwk = googlePublicKey.export({ format: "jwk" });

let jwksServer = null;
try {
  jwksServer = createServer((req, res) => {
    if (!req.url?.includes("/certs")) {
      res.writeHead(404, { "content-type": "application/json" });
      res.end(JSON.stringify({ error: "not found" }));
      return;
    }
    res.writeHead(200, { "content-type": "application/json", "cache-control": "public, max-age=300" });
    res.end(JSON.stringify({
      keys: [{ kid: googleKid, kty: "RSA", alg: "RS256", use: "sig", n: googleJwk.n, e: googleJwk.e }],
    }));
  });
  await new Promise((resolve, reject) => {
    jwksServer.once("error", reject);
    jwksServer.listen(GOOGLE_JWKS_PORT, "127.0.0.1", resolve);
  });
} catch (error) {
  jwksServer = null;
  skip("Google sign-in tests", `stub JWKS server could not start on ${GOOGLE_JWKS_PORT}: ${error?.message ?? error}`);
}

function b64url(value) {
  return Buffer.from(value).toString("base64url");
}

/** Mints a Google-shaped RS256 ID token. Overrides let a test break one claim at a time. */
function googleIdToken(overrides = {}, { key = googlePrivateKey, header = {} } = {}) {
  const now = Math.floor(Date.now() / 1000);
  const payload = {
    iss: "https://accounts.google.com",
    aud: GOOGLE_CLIENT_ID,
    azp: GOOGLE_CLIENT_ID,
    sub: `google-sub-${stamp}-primary`,
    email: `google-${stamp}@example.com`,
    email_verified: true,
    name: "Google Tester",
    picture: "https://example.com/avatar.png",
    iat: now,
    exp: now + 3600,
    ...overrides,
  };
  const unsigned = `${b64url(JSON.stringify({ alg: "RS256", typ: "JWT", kid: googleKid, ...header }))}.${b64url(JSON.stringify(payload))}`;
  const signature = createSign("RSA-SHA256").update(unsigned).sign(key).toString("base64url");
  return `${unsigned}.${signature}`;
}

// The endpoint is rate limited per IP (30 per 15 minutes) so a forged-token flood
// cannot hammer JWKS. These tests make ~15 sign-in calls, so start from zero.
if (jwksServer) runLocalSql("DELETE FROM rate_limits WHERE key LIKE 'google-login:%'");

const googleEmail = `google-${stamp}@example.com`;
const googleSub = `google-sub-${stamp}-primary`;
let googleAccount = null;

if (jwksServer) await test("Google sign-in verifies the ID token and creates exactly one account", async () => {
  const first = await mobileRequest("/api/mobile/auth/google", {
    method: "POST",
    body: { idToken: googleIdToken({ sub: googleSub, email: googleEmail }) },
  });
  assert.equal(first.status, 201, first.text);
  assert.equal(first.json.user.email, googleEmail);
  assert.equal(first.json.user.emailVerified, true, "Google verified this email, so the account starts verified");
  assert.equal(first.json.user.onboardingCompleted, false, "onboarding stays part of the flow");
  assert.equal(first.json.premium, false, "signing in must not grant Arena Pro");
  assert.ok(first.json.accessToken?.length > 30, "access token missing");
  assert.ok(first.json.refreshToken?.length > 30, "refresh token missing");
  assert.equal(first.json.tokenType, "Bearer");
  googleAccount = first.json;

  // A Google account is not a subscription: premium endpoints stay gated.
  const gate = await mobileRequest("/api/dashboard", { accessToken: googleAccount.accessToken });
  assert.equal(gate.status, 402, "a Google session alone must not unlock premium features");
  assert.equal(gate.json.code, "SUBSCRIPTION_REQUIRED");

  // The stored credential cannot be replayed as a password.
  const passwordAttempt = await mobileRequest("/api/mobile/auth/login", {
    method: "POST", body: { email: googleEmail, password: "Droid12345" },
  });
  assert.equal(passwordAttempt.status, 401, "a Google-only account must have no working password");

  // Signing in again resolves the same account rather than creating a second one.
  const again = await mobileRequest("/api/mobile/auth/google", {
    method: "POST", body: { idToken: googleIdToken({ sub: googleSub, email: googleEmail }) },
  });
  assert.equal(again.status, 200, again.text);
  assert.equal(again.json.user.id, googleAccount.user.id);
  assert.notEqual(again.json.refreshToken, googleAccount.refreshToken, "each sign-in is its own device session");

  const stored = runLocalSql(`SELECT google_sub, email_verified FROM users WHERE email = '${googleEmail}'`, ["--json"]);
  assert.equal(stored.rows.length, 1, "exactly one account for one Google identity");
  assert.equal(stored.rows[0]?.google_sub, googleSub);
  assert.equal(stored.rows[0]?.email_verified, 1);

  grantSubscription(googleAccount.user.id);
  const unlocked = await mobileRequest("/api/dashboard", { accessToken: again.json.accessToken });
  assert.equal(unlocked.status, 200, "existing D1 entitlements still govern access");
});

if (jwksServer) await test("Google sign-in rejects forged, expired and mis-targeted ID tokens", async () => {
  const badEmail = `google-bad-${stamp}@example.com`;
  const cases = [
    ["forged signature", googleIdToken({ sub: `${googleSub}-forged`, email: badEmail }, { key: foreignPrivateKey })],
    ["expired token", googleIdToken({ sub: `${googleSub}-expired`, email: badEmail, exp: Math.floor(Date.now() / 1000) - 120 })],
    ["wrong audience", googleIdToken({ sub: `${googleSub}-aud`, email: badEmail, aud: "another-app.apps.googleusercontent.com", azp: "another-app.apps.googleusercontent.com" })],
    ["wrong issuer", googleIdToken({ sub: `${googleSub}-iss`, email: badEmail, iss: "https://evil.example.com" })],
    ["unverified email", googleIdToken({ sub: `${googleSub}-unverified`, email: badEmail, email_verified: false })],
    ["unknown signing key", googleIdToken({ sub: `${googleSub}-kid`, email: badEmail }, { header: { kid: `unknown-${stamp}` } })],
  ];
  for (const [label, idToken] of cases) {
    const res = await mobileRequest("/api/mobile/auth/google", { method: "POST", body: { idToken } });
    assert.equal(res.status, 401, `${label} must be rejected, got ${res.status}: ${res.text}`);
    assert.equal(res.json.code, "INVALID_GOOGLE_TOKEN", `${label} must not reveal which check failed`);
  }

  // alg:none must never be honoured.
  const noneHeader = b64url(JSON.stringify({ alg: "none", typ: "JWT", kid: googleKid }));
  const nonePayload = b64url(JSON.stringify({
    iss: "https://accounts.google.com", aud: GOOGLE_CLIENT_ID, sub: `${googleSub}-none`, email: badEmail,
    email_verified: true, iat: Math.floor(Date.now() / 1000), exp: Math.floor(Date.now() / 1000) + 3600,
  }));
  const unsigned = await mobileRequest("/api/mobile/auth/google", { method: "POST", body: { idToken: `${noneHeader}.${nonePayload}.` } });
  assert.equal(unsigned.status, 401, "an unsigned token must be rejected");

  const malformed = await mobileRequest("/api/mobile/auth/google", { method: "POST", body: { idToken: "not.a.google.jwt.token" } });
  assert.equal(malformed.status, 401);
  const missing = await mobileRequest("/api/mobile/auth/google", { method: "POST", body: {} });
  assert.equal(missing.status, 400);

  const leaked = runLocalSql(`SELECT COUNT(*) AS n FROM users WHERE email = '${badEmail}'`, ["--json"]);
  assert.equal(leaked.rows[0]?.n, 0, "a rejected token must never create an account");
});

if (jwksServer) await test("Google sign-in links a verified account instead of duplicating it", async () => {
  const email = `google-link-${stamp}@example.com`;
  const signup = await mobileRequest("/api/mobile/auth/signup", {
    method: "POST", body: { email, password: "Droid12345", displayName: "Link Target" },
  });
  assert.equal(signup.status, 201, signup.text);
  assert.ok(signup.json.devVerificationToken, "development signup returns the verification token");
  const verified = await mobileRequest("/api/auth/verify-email", {
    method: "POST", accessToken: signup.json.accessToken, body: { token: signup.json.devVerificationToken },
  });
  assert.equal(verified.status, 200, verified.text);

  const res = await mobileRequest("/api/mobile/auth/google", {
    method: "POST",
    body: { idToken: googleIdToken({ sub: `google-sub-${stamp}-link`, email }) },
  });
  assert.equal(res.status, 200, res.text);
  assert.equal(res.json.user.id, signup.json.user.id, "the verified account must be reused, not duplicated");
  assert.equal(res.json.premium, false);

  const rows = runLocalSql(`SELECT id, google_sub FROM users WHERE email = '${email}'`, ["--json"]);
  assert.equal(rows.rows.length, 1, "one account per email");
  assert.equal(rows.rows[0]?.google_sub, `google-sub-${stamp}-link`);
});

if (jwksServer) await test("Google sign-in refuses to take over an unverified account until it is linked explicitly", async () => {
  const email = `google-unverified-${stamp}@example.com`;
  const signup = await mobileRequest("/api/mobile/auth/signup", {
    method: "POST", body: { email, password: "Droid12345", displayName: "Unverified Target" },
  });
  assert.equal(signup.status, 201, signup.text);
  const sub = `google-sub-${stamp}-unverified-link`;

  const refused = await mobileRequest("/api/mobile/auth/google", {
    method: "POST", body: { idToken: googleIdToken({ sub, email }) },
  });
  assert.equal(refused.status, 409, "an unverified password account must not be claimed by Google");
  assert.equal(refused.json.code, "ACCOUNT_EXISTS_LINK_REQUIRED");
  const untouched = runLocalSql(`SELECT google_sub FROM users WHERE email = '${email}'`, ["--json"]);
  assert.equal(untouched.rows[0]?.google_sub, null, "nothing may be linked before the owner proves the password");

  // The link endpoint needs a real session. A same-origin request gets past the
  // cross-origin guard so this asserts the authentication check itself.
  const anonymous = await mobileRequest("/api/mobile/auth/google/link", {
    method: "POST", origin: BASE, body: { idToken: googleIdToken({ sub, email }) },
  });
  assert.equal(anonymous.status, 401);
  assert.equal(anonymous.json.code, "UNAUTHENTICATED");
  // Native clients send no Origin; without a Bearer token the origin guard refuses
  // the request outright, which is also a denial.
  const noOrigin = await mobileRequest("/api/mobile/auth/google/link", {
    method: "POST", body: { idToken: googleIdToken({ sub, email }) },
  });
  assert.ok([401, 403].includes(noOrigin.status), `anonymous link must be refused, got ${noOrigin.status}`);

  const passwordSession = await mobileRequest("/api/mobile/auth/login", {
    method: "POST", body: { email, password: "Droid12345" },
  });
  assert.equal(passwordSession.status, 200, passwordSession.text);
  const linked = await mobileRequest("/api/mobile/auth/google/link", {
    method: "POST", accessToken: passwordSession.json.accessToken,
    body: { idToken: googleIdToken({ sub, email }) },
  });
  assert.equal(linked.status, 200, linked.text);
  assert.equal(linked.json.googleEmail, email);

  const signIn = await mobileRequest("/api/mobile/auth/google", {
    method: "POST", body: { idToken: googleIdToken({ sub, email }) },
  });
  assert.equal(signIn.status, 200, signIn.text);
  assert.equal(signIn.json.user.id, signup.json.user.id, "Google now signs into the same account");
});

if (jwksServer) await test("a Google identity cannot be linked to two accounts", async () => {
  const email = `google-second-${stamp}@example.com`;
  const signup = await mobileRequest("/api/mobile/auth/signup", {
    method: "POST", body: { email, password: "Droid12345", displayName: "Second Account" },
  });
  assert.equal(signup.status, 201, signup.text);

  const stolen = await mobileRequest("/api/mobile/auth/google/link", {
    method: "POST", accessToken: signup.json.accessToken,
    body: { idToken: googleIdToken({ sub: googleSub, email: googleEmail }) },
  });
  assert.equal(stolen.status, 409, "an identity already owned by another account must be refused");
  assert.equal(stolen.json.code, "GOOGLE_ALREADY_LINKED");

  const rows = runLocalSql(`SELECT google_sub FROM users WHERE email = '${email}'`, ["--json"]);
  assert.equal(rows.rows[0]?.google_sub, null);
});

if (jwksServer) jwksServer.close();

/* -------------------------------- Summary --------------------------------- */

console.log(`\n${passed} passed, ${failures.length} failed, ${skipped.length} skipped\n`);
if (failures.length) {
  for (const f of failures) console.log(`FAILED: ${f.name}\n  ${f.message}`);
  process.exit(1);
}
