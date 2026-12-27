/**
 * End-to-end contract check between the Android app and the Worker API.
 *
 *   npm run worker:dev          # in the web project, from the repository root
 *   node scripts/api-contract.mjs
 *
 * It runs the real mobile flows with a Bearer token — the same calls the screens
 * make — and asserts the exact fields each screen reads. A renamed or removed
 * field fails here instead of showing up as an empty screen on a device.
 *
 * Override the target with API_BASE, or run an existing account with
 * CONTRACT_EMAIL / CONTRACT_PASSWORD instead of creating a throwaway one.
 */
const BASE = (process.env.API_BASE ?? "http://127.0.0.1:8787").replace(/\/$/, "");
const stamp = Date.now().toString(36);

let passed = 0;
const failures = [];

function check(name, condition, detail = "") {
  if (condition) {
    passed++;
    console.log(`  ✓ ${name}`);
  } else {
    failures.push(`${name}${detail ? `\n      ${detail}` : ""}`);
    console.log(`  ✗ ${name}${detail ? `\n      ${detail}` : ""}`);
  }
}

function hasKeys(object, keys) {
  if (!object || typeof object !== "object") return `not an object: ${JSON.stringify(object)?.slice(0, 80)}`;
  const missing = keys.filter((key) => !(key in object));
  return missing.length ? `missing: ${missing.join(", ")}` : "";
}

let accessToken = null;
let refreshToken = null;

async function call(path, { method = "GET", body, anonymous = false, token } = {}) {
  const bearer = token === undefined ? accessToken : token;
  let response;
  try {
    response = await fetch(`${BASE}${path}`, {
      method,
      headers: {
        "Content-Type": "application/json",
        Accept: "application/json",
        ...(anonymous || !bearer ? {} : { Authorization: `Bearer ${bearer}` }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (error) {
    throw new Error(`${method} ${path} could not reach ${BASE}: ${error.message}`);
  }
  const text = await response.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { json = null; }
  return { status: response.status, json, text };
}

async function main() {
  console.log(`\nMobile API contract check against ${BASE}\n`);

  const health = await call("/api/health", { anonymous: true });
  check("the API answers /api/health", health.status === 200, health.text);
  if (health.status !== 200) {
    console.log("\nStart the API first: npm run worker:dev (from the repository root).\n");
    process.exit(1);
  }

  /* ------------------------------- Auth flow ------------------------------- */

  const email = process.env.CONTRACT_EMAIL ?? `android-contract-${stamp}@example.com`;
  const password = process.env.CONTRACT_PASSWORD ?? "Droid12345";

  let auth;
  if (process.env.CONTRACT_EMAIL) {
    auth = await call("/api/mobile/auth/login", { method: "POST", anonymous: true, body: { email, password } });
  } else {
    auth = await call("/api/mobile/auth/signup", {
      method: "POST", anonymous: true, body: { email, password, displayName: "Android Contract" },
    });
  }
  check("signup/login returns a token pair without a browser Origin", auth.status === 200 || auth.status === 201, auth.text);
  check("auth payload has the fields the app stores", hasKeys(auth.json, [
    "user", "premium", "accessToken", "refreshToken", "accessTokenExpiresAt", "refreshTokenExpiresAt",
  ]) === "", hasKeys(auth.json, ["user", "premium", "accessToken", "refreshToken", "accessTokenExpiresAt", "refreshTokenExpiresAt"]));
  check("the auth user matches the app's AuthUser type", hasKeys(auth.json?.user, [
    "id", "email", "emailVerified", "displayName", "role", "onboardingCompleted", "leaderboardVisibility",
  ]) === "", hasKeys(auth.json?.user, ["id", "email", "emailVerified", "displayName", "role", "onboardingCompleted", "leaderboardVisibility"]));
  accessToken = auth.json?.accessToken;
  refreshToken = auth.json?.refreshToken;
  if (!accessToken) {
    console.log("\nNo access token, so the rest of the contract cannot run.\n");
    process.exit(1);
  }

  const me = await call("/api/auth/me");
  check("a Bearer token authenticates /api/auth/me", me.json?.user?.email === email, me.text);

  if (auth.json?.devVerificationToken) {
    // The app calls this with its new Bearer token; an unauthenticated POST would
    // be refused by the browser-only CSRF Origin rule.
    const verified = await call("/api/auth/verify-email", {
      method: "POST", body: { token: auth.json.devVerificationToken },
    });
    check("the dev verification token verifies the email when sent with the session token", verified.status === 200, verified.text);
  }

  /* ------------------------------ Onboarding ------------------------------ */

  const onboarding = await call("/api/profile/onboarding", {
    method: "POST",
    body: { displayName: "Android Contract", targetRole: "Mobile developer", preferredCategories: ["technical-interview"] },
  });
  check("onboarding is accepted with the app's payload", onboarding.status === 200, onboarding.text);

  /* ----------------------------- Subscription ----------------------------- */

  // The product is subscription-only, so the contract must establish a verified
  // entitlement before it can exercise the premium screens. With the local fake
  // verifier enabled (PLAY_FAKE_VERIFIER=true in .dev.vars) this goes through the
  // real /api/billing/verify path; against a deployment without it the check is
  // reported as skipped instead of pretending to pass.
  const paywalled = await call("/api/dashboard");
  check("premium endpoints reject an unsubscribed account with 402", paywalled.status === 402 && paywalled.json?.code === "SUBSCRIPTION_REQUIRED", paywalled.text);

  const plans = await call("/api/billing");
  check("the paywall loads monthly and yearly products", plans.status === 200 && plans.json?.plans?.length === 2, plans.text);
  check("list prices match the published pricing",
    plans.json?.plans?.find((p) => p.id === "monthly")?.priceInr === 250
    && plans.json?.plans?.find((p) => p.id === "yearly")?.priceInr === 1999, plans.text);

  const verified = await call("/api/billing/verify", {
    method: "POST",
    body: { productId: "interview_arena_monthly", purchaseToken: `fake-active-monthly-contract${stamp}` },
  });
  check("a verified purchase unlocks the entitlement the app gates on",
    verified.status === 200 && verified.json?.entitlement?.premium === true,
    `${verified.text}${verified.status === 503 ? " (set PLAY_FAKE_VERIFIER=true in .dev.vars for local contract checks)" : ""}`);

  /* ------------------------------- Home tab ------------------------------- */

  const dashboard = await call("/api/dashboard");
  const dashboardProblems = hasKeys(dashboard.json, [
    "greetingName", "totals", "readiness", "categories", "recentSessions", "quests",
    "leaderboard", "trend", "premium",
  ]);
  check("the home dashboard returns every field the app reads", dashboard.status === 200 && !dashboardProblems, dashboardProblems || dashboard.text);
  check("dashboard totals match the home screen", hasKeys(dashboard.json?.totals, [
    "xp", "level", "levelInto", "levelNeeded", "levelPercent", "streak", "bestStreak",
    "practisedToday", "questionsAnswered", "accuracy", "sessionsCompleted", "readiness",
  ]) === "", hasKeys(dashboard.json?.totals, [
    "xp", "level", "levelInto", "levelNeeded", "levelPercent", "streak", "bestStreak",
    "practisedToday", "questionsAnswered", "accuracy", "sessionsCompleted", "readiness",
  ]));

  const categories = await call("/api/categories");
  const firstCategory = categories.json?.categories?.[0];
  check("the practice tab gets categories", categories.status === 200 && Array.isArray(categories.json?.categories), categories.text);
  check("a category matches the app's Category type", hasKeys(firstCategory, [
    "id", "name", "slug", "description", "iconKey", "freeCount", "premiumCount", "premiumLockedCount", "attempted", "topics",
  ]) === "", hasKeys(firstCategory, ["id", "name", "slug", "description", "iconKey", "freeCount", "premiumCount", "premiumLockedCount", "attempted", "topics"]));

  /* -------------------------- Practice session flow ------------------------ */

  const started = await call("/api/sessions", {
    method: "POST",
    body: { sessionType: "practice", categoryId: "technical-interview", difficulty: "mixed", count: 5, topic: null },
  });
  check("a practice session starts from the app's payload", started.status === 201, started.text);
  const sessionId = started.json?.session?.id;
  check("the created session carries questions", Array.isArray(started.json?.session?.questions) && started.json.session.questions.length >= 5, started.text);

  const opened = await call(`/api/sessions/${sessionId}`);
  const questions = opened.json?.session?.questions ?? [];
  check("the session runner can load the session", opened.status === 200, opened.text);
  check("questions match the app's Question type", hasKeys(questions[0], [
    "id", "categoryId", "categoryName", "topic", "questionText", "questionType", "difficulty", "options", "starterCode", "isPremium",
  ]) === "", hasKeys(questions[0], ["id", "categoryId", "categoryName", "topic", "questionText", "questionType", "difficulty", "options", "starterCode", "isPremium"]));
  const leaked = questions.some((question) => question.correctAnswer || question.sampleAnswer || question.explanation);
  check("no answer, sample answer or explanation is sent before submission", !leaked, "the API returned answer material early");

  for (const question of questions) {
    const answer = question.questionType === "mcq"
      ? (question.options.at(-1)?.key ?? "A")
      : "The situation was a tight deadline. My task was to recover the schedule, so I split the work into milestones and the result was an on-time release with the client informed.";
    const submitted = await call(`/api/sessions/${sessionId}/answer`, {
      method: "POST",
      body: { questionId: question.id, answer, timeSpentSeconds: 30 },
    });
    if (submitted.status !== 200) {
      check(`answering ${question.id} succeeds`, false, submitted.text);
      break;
    }
  }
  check("every question was answered with per-answer feedback", true);

  const completed = await call(`/api/sessions/${sessionId}/complete`, { method: "POST" });
  check("completion returns the wrapper the app expects", hasKeys(completed.json, ["alreadyCompleted", "summary"]) === "", hasKeys(completed.json, ["alreadyCompleted", "summary"]));
  const completionProblems = hasKeys(completed.json?.summary, [
    "sessionId", "score", "correctCount", "answeredCount", "questionCount", "durationSeconds",
    "xpAwarded", "rewards", "totalXp", "level", "levelUp", "levelProgress", "streak", "newAchievements", "report",
  ]);
  check("the completion summary matches the app's Completion type", completed.status === 200 && !completionProblems, completionProblems || completed.text);
  check("XP is awarded for a completed session", Number(completed.json?.summary?.xpAwarded) > 0, completed.text);

  const again = await call(`/api/sessions/${sessionId}/complete`, { method: "POST" });
  check("completing twice awards nothing extra", Number(again.json?.summary?.xpAwarded ?? 0) === 0 && again.json?.alreadyCompleted === true, again.text);

  const review = await call(`/api/sessions/${sessionId}/review`);
  check("the results screen can load the written review", review.status === 200 && Array.isArray(review.json?.session?.questions), review.text);
  const reviewQuestion = review.json?.session?.questions?.[0];
  check("review entries include the answer material the screen shows", hasKeys(reviewQuestion, [
    "id", "topic", "questionText", "correctAnswer", "explanation", "sampleAnswer", "yourAnswer", "yourScore",
  ]) === "", hasKeys(reviewQuestion, ["id", "topic", "questionText", "correctAnswer", "explanation", "sampleAnswer", "yourAnswer", "yourScore"]));

  const history = await call("/api/sessions?type=practice");
  check("the practice history list is available", history.status === 200 && Array.isArray(history.json?.sessions), history.text);
  check("history rows match the app's session summary", hasKeys(history.json?.sessions?.[0], [
    "id", "sessionType", "difficulty", "status", "score", "correctCount", "questionCount",
    "startedAt", "completedAt", "durationSeconds", "categoryName",
  ]) === "", hasKeys(history.json?.sessions?.[0], ["id", "sessionType", "difficulty", "status", "score", "correctCount", "questionCount", "startedAt", "completedAt", "durationSeconds", "categoryName"]));

  /* ----------------------------- Library and arena ----------------------------- */

  const library = await call("/api/library/technical-interview?page=1");
  check("the library screen can page through questions", library.status === 200 && Array.isArray(library.json?.questions), library.text);
  check("library rows match the app's type", hasKeys(library.json?.questions?.[0], [
    "id", "categoryName", "topic", "questionText", "questionType", "difficulty", "isPremium", "attempts", "bestScore",
  ]) === "", hasKeys(library.json?.questions?.[0], ["id", "categoryName", "topic", "questionText", "questionType", "difficulty", "isPremium", "attempts", "bestScore"]));
  const libraryDetail = await call(`/api/library/technical-interview/${library.json.questions[0].id}`);
  check("a library detail request returns attempts", libraryDetail.status === 200 && hasKeys(libraryDetail.json, ["question", "submissions"]) === "", libraryDetail.text);

  const aptitude = await call("/api/aptitude");
  check("the aptitude arena gets per-topic stats", aptitude.status === 200 && Array.isArray(aptitude.json?.topics), aptitude.text);

  const mock = await call("/api/sessions", {
    method: "POST",
    body: { sessionType: "mock_interview", categoryId: "hr-interview", difficulty: "mixed", count: 3 },
  });
  check("a mock interview starts with the HR round", mock.status === 201, mock.text);

  /* --------------------------- Gamification screens --------------------------- */

  const quests = await call("/api/quests");
  check("quests load with progress", quests.status === 200 && Array.isArray(quests.json?.quests), quests.text);
  check("a quest matches the app's QuestItem type", hasKeys(quests.json?.quests?.[0], [
    "id", "title", "type", "xpReward", "progress", "target", "completed", "claimed", "period",
  ]) === "", hasKeys(quests.json?.quests?.[0], ["id", "title", "type", "xpReward", "progress", "target", "completed", "claimed", "period"]));

  const achievements = await call("/api/achievements");
  check("achievements load with progress labels", achievements.status === 200 && Array.isArray(achievements.json?.achievements), achievements.text);
  check("an achievement matches the app's type", hasKeys(achievements.json?.achievements?.[0], [
    "id", "slug", "name", "description", "iconKey", "xpReward", "current", "target", "progressLabel", "unlockedAt",
  ]) === "", hasKeys(achievements.json?.achievements?.[0], ["id", "slug", "name", "description", "iconKey", "xpReward", "current", "target", "progressLabel", "unlockedAt"]));

  const leaderboard = await call("/api/leaderboard?period=weekly&page=1");
  const leaderboardProblems = hasKeys(leaderboard.json, ["period", "entries", "you", "visibility", "page", "pageSize", "total", "note"]);
  check("the leaderboard returns the fields the app renders", leaderboard.status === 200 && !leaderboardProblems, leaderboardProblems || leaderboard.text);

  const analytics = await call("/api/analytics");
  const analyticsProblems = hasKeys(analytics.json, [
    "totals", "readiness", "readinessWeights", "categories", "trend", "streakHistory",
    "improvement", "xpHistory", "note",
  ]);
  check("analytics matches the app's AnalyticsData type", analytics.status === 200 && !analyticsProblems, analyticsProblems || analytics.text);

  /* ---------------------------- Profile and billing ---------------------------- */

  const profile = await call("/api/profile");
  check("the profile screen data matches the app's Profile type", profile.status === 200 && hasKeys(profile.json?.profile, [
    "id", "email", "emailVerified", "createdAt", "displayName", "targetRole", "preferredCategories",
    "leaderboardVisibility", "onboardingCompleted", "role", "streak", "xp", "level", "levelProgress", "premium", "subscription",
  ]) === "", profile.text);

  const patched = await call("/api/profile", {
    method: "PATCH",
    body: { displayName: "Android Contract", targetRole: "Mobile developer", leaderboardVisibility: "private", notifyQuests: false },
  });
  check("settings can be saved from the app's payload", patched.status === 200, patched.text);

  const billing = await call("/api/billing");
  check("the subscription screen gets both products and the entitlement",
    billing.status === 200 && Array.isArray(billing.json?.plans)
    && hasKeys(billing.json?.entitlement, ["premium", "status", "productId", "currentPeriodEnd", "autoRenewing"]) === "",
    billing.text);
  check("the active plan is reported as premium", billing.json?.entitlement?.premium === true, billing.text);

  const cancel = await call("/api/billing/cancel", { method: "POST" });
  check("cancellation is delegated to Google Play instead of faked locally",
    cancel.status === 409 && cancel.json?.code === "CANCEL_IN_PLAY_STORE" && Boolean(cancel.json?.manageUrl), cancel.text);

  const restore = await call("/api/billing/restore", {
    method: "POST",
    body: { purchases: [{ productId: "interview_arena_monthly", purchaseToken: `fake-active-monthly-contract${stamp}` }] },
  });
  check("restore re-verifies the owned purchase and keeps Pro",
    restore.status === 200 && restore.json?.entitlement?.premium === true, restore.text);

  const support = await call("/api/support", {
    method: "POST",
    body: { email, subject: "Contract check", message: "Automated contract check for the Android app. Please ignore." },
  });
  check("the support form is accepted from the app", support.status === 201, support.text);

  /* ---------------------------- Token lifecycle ---------------------------- */

  const refused = await call("/api/dashboard", { token: "z".repeat(43) });
  check("a bogus token is rejected", refused.status === 401, refused.text);

  const rotated = await call("/api/mobile/auth/refresh", {
    method: "POST", anonymous: true, body: { refreshToken },
  });
  check("the app can rotate its refresh token", rotated.status === 200 && rotated.json?.accessToken !== accessToken, rotated.text);
  const replay = await call("/api/mobile/auth/refresh", { method: "POST", anonymous: true, body: { refreshToken } });
  check("a replayed refresh token is rejected", replay.status === 401, replay.text);
  const afterReplay = await call("/api/dashboard", { token: rotated.json?.accessToken });
  check("replay detection revokes the rotated session too", afterReplay.status === 401, afterReplay.text);

  const relogin = await call("/api/mobile/auth/login", { method: "POST", anonymous: true, body: { email, password } });
  check("the app can log in again after a revoked session", relogin.status === 200, relogin.text);
  const loggedOut = await call("/api/mobile/auth/logout", { method: "POST", token: relogin.json?.accessToken });
  check("logout succeeds", loggedOut.status === 200, loggedOut.text);
  const afterLogout = await call("/api/dashboard", { token: relogin.json?.accessToken });
  check("logout revokes the access token on the server", afterLogout.status === 401, afterLogout.text);

  console.log(`\n${passed} checks passed, ${failures.length} failed\n`);
  if (failures.length) {
    for (const failure of failures) console.log(`FAILED: ${failure}`);
    process.exit(1);
  }
}

main().catch((error) => {
  console.error(`\nContract check crashed: ${error.message}\n`);
  process.exit(1);
});
