/**
 * Local-only helper: creates a demo student account with real practice history,
 * XP, a streak, achievements and claimed quests so the app can be reviewed
 * quickly. Everything goes through the public HTTP API — no direct DB writes.
 *
 *   node .tmp/demo-account.mjs
 */
const BASE = process.env.BASE ?? "http://127.0.0.1:8787";
const EMAIL = "demo@interviewarena.test";
const PASSWORD = "Demo12345";

const cookies = new Map();
async function call(path, { method = "GET", body } = {}) {
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      Origin: BASE,
      ...(cookies.size ? { Cookie: [...cookies].map(([k, v]) => `${k}=${v}`).join("; ") } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  for (const raw of res.headers.getSetCookie?.() ?? []) {
    const [pair] = raw.split(";");
    const i = pair.indexOf("=");
    if (!i) continue;
    const name = pair.slice(0, i);
    const value = pair.slice(i + 1);
    if (!value) cookies.delete(name); else cookies.set(name, value);
  }
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { /* non-JSON */ }
  return { status: res.status, json, text };
}

const STAR = "In my final-year project the situation was a slipped release date. My task was to recover the deadline without dropping the demo. The action I took was splitting the remaining work into two-day milestones, testing the login flow earlier and flagging blockers in a daily stand-up. The result was shipping two days before the revised date, and the team kept the milestone habit for the next term.";
const EMAIL_ANSWER = "Subject: Request for a two-day extension on the project report\n\nDear Professor Rao,\n\nI am writing to request a two-day extension for the final project report, currently due on Friday, because our testing round found an issue in the login flow. I have attached the current draft.\n\nIf approved, I will submit the completed report by Sunday evening.\n\nThank you,\nAsha Menon";

async function runSession({ sessionType, categoryId, difficulty, count }) {
  const started = await call("/api/sessions", { method: "POST", body: { sessionType, categoryId, difficulty, count } });
  if (started.status !== 201) throw new Error(`start failed: ${started.text}`);
  const session = started.json.session;
  for (const [index, q] of session.questions.entries()) {
    const answer = q.questionType === "mcq"
      ? (q.options?.[index % 2 === 0 ? 1 : 0]?.key ?? "A")
      : (q.categorySlug === "communication" && q.topic?.includes("writing") ? EMAIL_ANSWER : STAR);
    const res = await call(`/api/sessions/${session.id}/answer`, { method: "POST", body: { questionId: q.id, answer } });
    if (res.status !== 200) throw new Error(`answer failed: ${res.text}`);
  }
  const done = await call(`/api/sessions/${session.id}/complete`, { method: "POST" });
  if (done.status !== 200) throw new Error(`complete failed: ${done.text}`);
  console.log(`  ${sessionType} · ${categoryId}: score ${done.json.summary.score} · +${done.json.summary.xpAwarded} XP`);
  return session.id;
}

const signup = await call("/api/auth/signup", { method: "POST", body: { email: EMAIL, password: PASSWORD, displayName: "Demo Student" } });
if (signup.status === 409) {
  const login = await call("/api/auth/login", { method: "POST", body: { email: EMAIL, password: PASSWORD } });
  if (login.status !== 200) throw new Error(`login failed: ${login.text}`);
  console.log("  existing demo account signed in");
} else if (signup.status === 201) {
  if (signup.json.devVerificationToken) await call("/api/auth/verify-email", { method: "POST", body: { token: signup.json.devVerificationToken } });
  console.log("  demo account created and email verified");
} else {
  throw new Error(`signup failed: ${signup.text}`);
}

const onboarding = await call("/api/profile/onboarding", {
  method: "POST",
  body: {
    displayName: "Demo Student", educationLevel: "BCA", degree: "BCA Computer Applications",
    graduationYear: new Date().getFullYear() + 1, targetRole: "Software Developer",
    experienceLevel: "Student", preparationGoal: "Prepare for campus placements",
    preferredCategories: ["aptitude", "hr-interview", "technical-interview"],
  },
});
if (![200].includes(onboarding.status)) console.log(`  onboarding: ${onboarding.text}`);

// Re-running the script must not inflate the demo history: only practise when the
// account has no completed sessions yet.
const existing = await call("/api/dashboard");
const alreadyPractised = Number(existing.json?.totals?.sessionsCompleted ?? 0) > 0;
if (alreadyPractised) {
  console.log(`  demo account already has ${existing.json.totals.sessionsCompleted} completed session(s) — leaving the history untouched`);
} else {
  await runSession({ sessionType: "practice", categoryId: "aptitude", difficulty: "mixed", count: 10 });
  await runSession({ sessionType: "mock_interview", categoryId: "hr-interview", difficulty: "mixed", count: 5 });
  await runSession({ sessionType: "practice", categoryId: "technical-interview", difficulty: "mixed", count: 8 });
  await runSession({ sessionType: "coding", categoryId: "coding", difficulty: "mixed", count: 5 });
}

const quests = await call("/api/quests");
for (const quest of quests.json?.quests ?? []) {
  if (quest.completed && !quest.claimed) {
    const claim = await call(`/api/quests/${quest.id}/claim`, { method: "POST" });
    console.log(`  claimed "${quest.title}" (+${claim.json?.xpAwarded ?? 0} XP)`);
  }
}

const dashboard = await call("/api/dashboard");
console.log(`\n  ${EMAIL} / ${PASSWORD}`);
const t = dashboard.json.totals;
console.log(`  level ${t.level} · ${t.xp} XP · ${t.streak}-day streak · ${t.questionsAnswered} questions answered · ${t.accuracy ?? "—"}% accuracy · readiness ${t.readiness ?? "not enough data yet"}`);
