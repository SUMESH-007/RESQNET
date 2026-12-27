import { Hono } from "hono";
import { type AppEnv, getSubscription, getTotalXp, isProSubscription, nowIso } from "./lib";
import { requireSubscription } from "./auth";
import { currentPeriod, questProgress, selectedQuests, weakestCategory } from "./gamification";
import {
  accuracy, addDays, istDateKey, istWeekStart, levelProgress, readiness, READINESS_WEIGHTS,
} from "@shared/scoring";

export const statsRoutes = new Hono<AppEnv>();

interface CategoryStat {
  id: string; slug: string; name: string; attempts: number; correct: number; avgScore: number | null;
}

async function categoryStats(env: AppEnv["Bindings"], userId: string): Promise<CategoryStat[]> {
  const res = await env.DB.prepare(
    `SELECT c.id, c.slug, c.name,
       (SELECT COUNT(*) FROM question_attempts a JOIN questions q ON q.id = a.question_id WHERE a.user_id = ? AND q.category_id = c.id) AS attempts,
       (SELECT COUNT(*) FROM question_attempts a JOIN questions q ON q.id = a.question_id WHERE a.user_id = ? AND q.category_id = c.id AND a.is_correct = 1) AS correct,
       (SELECT AVG(a.score) FROM question_attempts a JOIN questions q ON q.id = a.question_id WHERE a.user_id = ? AND q.category_id = c.id) AS avg_score
     FROM categories c WHERE c.is_active = 1 ORDER BY c.sort_order`,
  ).bind(userId, userId, userId).all<{ id: string; slug: string; name: string; attempts: number; correct: number; avg_score: number | null }>();
  return (res.results ?? []).map((r) => ({
    id: r.id, slug: r.slug, name: r.name,
    attempts: Number(r.attempts), correct: Number(r.correct),
    avgScore: r.avg_score === null ? null : Math.round(Number(r.avg_score) * 10) / 10,
  }));
}

function startOfIstDay(dateKey: string): string {
  return new Date(`${dateKey}T00:00:00+05:30`).toISOString();
}

async function computeMetrics(env: AppEnv["Bindings"], userId: string) {
  const attemptsRow = await env.DB.prepare(
    `SELECT COUNT(*) AS n, COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END),0) AS correct,
            AVG(score) AS avg_score FROM question_attempts WHERE user_id = ?`,
  ).bind(userId).first<{ n: number; correct: number; avg_score: number | null }>();
  const sessionsRow = await env.DB.prepare(
    `SELECT COUNT(*) AS n, COALESCE(SUM(duration_seconds),0) AS secs FROM practice_sessions WHERE user_id = ? AND status = 'completed'`,
  ).bind(userId).first<{ n: number; secs: number }>();
  const attempts = Number(attemptsRow?.n ?? 0);
  const correct = Number(attemptsRow?.correct ?? 0);
  const sessions = Number(sessionsRow?.n ?? 0);
  const durationSeconds = Number(sessionsRow?.secs ?? 0);

  const categories = await categoryStats(env, userId);
  const practised = categories.filter((c) => c.attempts > 0);
  const activeDaysRow = await env.DB.prepare(
    "SELECT COUNT(DISTINCT date(created_at, '+330 minutes')) AS n FROM question_attempts WHERE user_id = ? AND created_at >= ?",
  ).bind(userId, new Date(Date.now() - 14 * 86_400_000).toISOString()).first<{ n: number }>();
  const recentRow = await env.DB.prepare(
    "SELECT COUNT(*) AS n, COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END),0) AS correct FROM question_attempts WHERE user_id = ? AND created_at >= ?",
  ).bind(userId, new Date(Date.now() - 7 * 86_400_000).toISOString()).first<{ n: number; correct: number }>();
  const recentAttempts = Number(recentRow?.n ?? 0);
  const recentAccuracy = recentAttempts ? Math.round((Number(recentRow?.correct ?? 0) / recentAttempts) * 100) : null;

  const ready = readiness({
    attempts,
    correct,
    categoriesPractised: practised.length,
    categoriesAvailable: categories.length,
    activeDaysLast14: Number(activeDaysRow?.n ?? 0),
    recentAccuracy,
    recentAttempts,
  });
  const streakRow = await env.DB.prepare(
    "SELECT current_streak, longest_streak, last_qualifying_activity_date FROM user_streaks WHERE user_id = ?",
  ).bind(userId).first<{ current_streak: number; longest_streak: number; last_qualifying_activity_date: string | null }>();
  const totalXp = await getTotalXp(env.DB, userId);
  const sub = await getSubscription(env.DB, userId);

  return {
    attempts, correct, accuracy: accuracy(correct, attempts), avgScore: attemptsRow?.avg_score ? Math.round(Number(attemptsRow.avg_score) * 10) / 10 : null,
    sessions, durationSeconds, categories, practised: practised.length,
    readiness: ready,
    streak: {
      current: Number(streakRow?.current_streak ?? 0),
      longest: Number(streakRow?.longest_streak ?? 0),
      lastDate: streakRow?.last_qualifying_activity_date ?? null,
      today: istDateKey(),
      practisedToday: streakRow?.last_qualifying_activity_date === istDateKey(),
    },
    totalXp,
    level: levelProgress(totalXp),
    premium: isProSubscription(sub),
    subscription: sub ?? null,
  };
}

async function activityTrend(env: AppEnv["Bindings"], userId: string, days: number) {
  const fromKey = addDays(istDateKey(), -(days - 1));
  const rows = await env.DB.prepare(
    `SELECT date(created_at, '+330 minutes') AS d, COUNT(*) AS n,
            COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END),0) AS correct, AVG(score) AS avg_score
       FROM question_attempts WHERE user_id = ? AND created_at >= ?
      GROUP BY d ORDER BY d`,
  ).bind(userId, startOfIstDay(fromKey)).all<{ d: string; n: number; correct: number; avg_score: number | null }>();
  const map = new Map((rows.results ?? []).map((r) => [r.d, r]));
  const out = [];
  for (let i = 0; i < days; i++) {
    const key = addDays(fromKey, i);
    const row = map.get(key);
    out.push({
      date: key,
      label: new Date(`${key}T00:00:00.000Z`).toLocaleDateString("en-IN", { weekday: "short", timeZone: "UTC" }),
      attempts: Number(row?.n ?? 0),
      correct: Number(row?.correct ?? 0),
      accuracy: row && Number(row.n) ? Math.round((Number(row.correct) / Number(row.n)) * 100) : null,
      avgScore: row?.avg_score === null || row?.avg_score === undefined ? null : Math.round(Number(row.avg_score) * 10) / 10,
    });
  }
  return out;
}

async function leaderboardPreview(env: AppEnv["Bindings"], userId: string, isPublic: boolean) {
  const boundary = startOfIstDay(istWeekStart());
  const rows = await env.DB.prepare(
    `WITH totals AS (
       SELECT x.user_id, SUM(x.amount) AS period_xp,
              (SELECT COALESCE(SUM(l.amount),0) FROM xp_ledger l WHERE l.user_id = x.user_id AND l.is_valid = 1) AS total_xp,
              (SELECT COUNT(*) FROM user_achievements ua WHERE ua.user_id = x.user_id) AS achievements,
              MIN(x.created_at) AS first_reward
         FROM xp_ledger x JOIN profiles p ON p.id = x.user_id JOIN users u ON u.id = x.user_id
        WHERE x.is_valid = 1 AND x.created_at >= ? AND p.leaderboard_visibility = 'public' AND u.is_suspended = 0
        GROUP BY x.user_id
     )
     SELECT ROW_NUMBER() OVER (ORDER BY period_xp DESC, first_reward ASC, p.display_name ASC) AS rank,
            p.display_name, totals.period_xp, totals.total_xp, totals.achievements, totals.user_id
       FROM totals JOIN profiles p ON p.id = totals.user_id
      ORDER BY rank LIMIT 5`,
  ).bind(boundary).all<{ rank: number; display_name: string; period_xp: number; total_xp: number; achievements: number; user_id: string }>();
  const youRow = isPublic
    ? await env.DB.prepare(
        `WITH totals AS (
           SELECT x.user_id, SUM(x.amount) AS period_xp, MIN(x.created_at) AS first_reward
             FROM xp_ledger x JOIN profiles p ON p.id = x.user_id JOIN users u ON u.id = x.user_id
            WHERE x.is_valid = 1 AND x.created_at >= ? AND p.leaderboard_visibility = 'public' AND u.is_suspended = 0
            GROUP BY x.user_id
         )
         SELECT rank, period_xp FROM (
           SELECT user_id, period_xp, ROW_NUMBER() OVER (ORDER BY period_xp DESC, first_reward ASC) AS rank FROM totals
         ) WHERE user_id = ?`,
      ).bind(boundary, userId).first<{ rank: number; period_xp: number }>()
    : null;
  return {
    entries: (rows.results ?? []).map((r) => ({
      rank: Number(r.rank), displayName: r.display_name,
      level: levelProgress(Number(r.total_xp)).level, xp: Number(r.period_xp),
      achievements: Number(r.achievements), isYou: r.user_id === userId,
    })),
    you: youRow ? { rank: Number(youRow.rank), xp: Number(youRow.period_xp) } : null,
    visibility: isPublic ? "public" : "private",
  };
}

function recommendationFrom(categories: CategoryStat[], weak: { id: string; name: string; attempts: number; correct: number } | null) {
  if (weak) {
    const acc = weak.attempts ? Math.round((weak.correct / weak.attempts) * 100) : null;
    const practised = categories.filter((c) => c.attempts > 0).length;
    const reason = weak.attempts === 0
      ? `You have not practised ${weak.name} yet. A short session will broaden your coverage.`
      : practised <= 1
        ? `${weak.name} is the only category you have attempted so far. Broadening coverage across more categories improves your readiness indicator.`
        : `${weak.name} has your lowest average score so far (${acc}% accuracy over ${weak.attempts} attempts).`;
    return { categoryId: weak.id, categoryName: weak.name, reason, suggestedCount: 5 };
  }
  const untouched = categories.find((c) => c.attempts === 0);
  if (untouched) return { categoryId: untouched.id, categoryName: untouched.name, reason: `Start with ${untouched.name} to cover a new area.`, suggestedCount: 5 };
  return null;
}

statsRoutes.get("/dashboard", requireSubscription, async (c) => {
  const user = c.get("user");
  const m = await computeMetrics(c.env, user.id);
  const weak = await weakestCategory(c.env, user.id);

  const recentSessions = await c.env.DB.prepare(
    `SELECT s.id, s.session_type, s.score, s.correct_count, s.question_count, s.completed_at, s.duration_seconds,
            c.name AS category_name
       FROM practice_sessions s LEFT JOIN categories c ON c.id = s.category_id
      WHERE s.user_id = ? AND s.status = 'completed' ORDER BY s.completed_at DESC LIMIT 5`,
  ).bind(user.id).all<{
    id: string; session_type: string; score: number | null; correct_count: number; question_count: number;
    completed_at: string; duration_seconds: number; category_name: string | null;
  }>();
  const inProgress = await c.env.DB.prepare(
    `SELECT s.id, s.session_type, s.question_count, s.started_at, c.name AS category_name
       FROM practice_sessions s LEFT JOIN categories c ON c.id = s.category_id
      WHERE s.user_id = ? AND s.status = 'in_progress' ORDER BY s.started_at DESC LIMIT 1`,
  ).bind(user.id).first<{ id: string; session_type: string; question_count: number; started_at: string; category_name: string | null }>();
  const achievements = await c.env.DB.prepare(
    `SELECT a.slug, a.name, a.description, a.icon_key, ua.unlocked_at
       FROM user_achievements ua JOIN achievements a ON a.id = ua.achievement_id
      WHERE ua.user_id = ? ORDER BY ua.unlocked_at DESC LIMIT 4`,
  ).bind(user.id).all<{ slug: string; name: string; description: string; icon_key: string; unlocked_at: string }>();

  const selected = await selectedQuests(c.env.DB);
  const quests = [];
  for (const quest of [...selected.daily, ...selected.weekly]) {
    const period = currentPeriod(quest.quest_type);
    const { progress, target } = await questProgress(c.env, user.id, quest, period);
    const claimed = await c.env.DB.prepare(
      "SELECT reward_claimed_at FROM user_quests WHERE user_id = ? AND quest_id = ? AND period_start = ?",
    ).bind(user.id, quest.id, period).first<{ reward_claimed_at: string | null }>();
    quests.push({
      id: quest.id, title: quest.title, type: quest.quest_type, xpReward: quest.xp_reward,
      progress, target, completed: progress >= target, claimed: Boolean(claimed?.reward_claimed_at), period,
    });
  }
  const announcement = await c.env.DB.prepare(
    "SELECT title, body, published_at FROM announcements WHERE is_published = 1 ORDER BY published_at DESC LIMIT 1",
  ).first<{ title: string; body: string; published_at: string }>();
  const trend = await activityTrend(c.env, user.id, 7);
  const board = await leaderboardPreview(c.env, user.id, user.leaderboardVisibility === "public");
  const weakRow = await c.env.DB.prepare(
    "SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed'",
  ).bind(user.id).first<{ n: number }>();

  return c.json({
    greetingName: user.displayName,
    onboardingCompleted: user.onboardingCompleted,
    totals: {
      xp: m.totalXp, level: m.level.level, levelInto: m.level.into, levelNeeded: m.level.needed,
      levelPercent: m.level.percent, nextLevelXp: m.level.remaining,
      streak: m.streak.current, bestStreak: m.streak.longest, practisedToday: m.streak.practisedToday,
      questionsAnswered: m.attempts, accuracy: m.accuracy, sessionsCompleted: m.sessions,
      readiness: m.readiness.score, readinessExplanation: m.readiness.explanation,
    },
    readiness: m.readiness,
    categories: m.categories,
    recommendation: recommendationFrom(m.categories, weak),
    inProgress: inProgress ? {
      id: inProgress.id, sessionType: inProgress.session_type, questionCount: inProgress.question_count,
      startedAt: inProgress.started_at, categoryName: inProgress.category_name ?? "Mixed",
    } : null,
    recentSessions: (recentSessions.results ?? []).map((r) => ({
      id: r.id, sessionType: r.session_type, score: r.score === null ? null : Math.round(Number(r.score)),
      correctCount: r.correct_count, questionCount: r.question_count, completedAt: r.completed_at,
      durationSeconds: r.duration_seconds, categoryName: r.category_name ?? "Mixed",
    })),
    recentAchievements: (achievements.results ?? []).map((a) => ({
      slug: a.slug, name: a.name, description: a.description, iconKey: a.icon_key, unlockedAt: a.unlocked_at,
    })),
    quests,
    weeklyChallenge: quests.find((q) => q.type === "weekly") ?? null,
    announcements: announcement ? [{ title: announcement.title, body: announcement.body, publishedAt: announcement.published_at }] : [],
    trend,
    leaderboard: board,
    isNewUser: Number(weakRow?.n ?? 0) === 0 && m.attempts === 0,
    premium: m.premium,
  });
});

statsRoutes.get("/analytics", requireSubscription, async (c) => {
  const user = c.get("user");
  const m = await computeMetrics(c.env, user.id);
  const trend = await activityTrend(c.env, user.id, 14);
  const activeDaysRows = await c.env.DB.prepare(
    "SELECT DISTINCT date(created_at, '+330 minutes') AS d FROM question_attempts WHERE user_id = ? AND created_at >= ? ORDER BY d",
  ).bind(user.id, startOfIstDay(addDays(istDateKey(), -29))).all<{ d: string }>();
  const activeDays = new Set((activeDaysRows.results ?? []).map((r) => r.d));
  const streakHistory = [];
  for (let i = 29; i >= 0; i--) {
    const key = addDays(istDateKey(), -i);
    streakHistory.push({ date: key, active: activeDays.has(key) });
  }
  const recent = await c.env.DB.prepare(
    `SELECT COUNT(*) AS n, COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END),0) AS correct
       FROM question_attempts WHERE user_id = ? AND created_at >= ?`,
  ).bind(user.id, new Date(Date.now() - 7 * 86_400_000).toISOString()).first<{ n: number; correct: number }>();
  const previous = await c.env.DB.prepare(
    `SELECT COUNT(*) AS n, COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END),0) AS correct
       FROM question_attempts WHERE user_id = ? AND created_at >= ? AND created_at < ?`,
  ).bind(user.id, new Date(Date.now() - 14 * 86_400_000).toISOString(), new Date(Date.now() - 7 * 86_400_000).toISOString())
    .first<{ n: number; correct: number }>();
  const recentN = Number(recent?.n ?? 0);
  const prevN = Number(previous?.n ?? 0);
  const recentAcc = recentN ? Math.round((Number(recent?.correct ?? 0) / recentN) * 100) : null;
  const prevAcc = prevN ? Math.round((Number(previous?.correct ?? 0) / prevN) * 100) : null;
  const practisedCats = m.categories.filter((cat) => cat.attempts > 0);
  const strongest = practisedCats.slice().sort((a, b) => (b.avgScore ?? 0) - (a.avgScore ?? 0))[0] ?? null;
  const weakest = practisedCats.slice().sort((a, b) => (a.avgScore ?? 0) - (b.avgScore ?? 0))[0] ?? null;
  const xpRows = await c.env.DB.prepare(
    "SELECT event_type, amount, created_at FROM xp_ledger WHERE user_id = ? AND is_valid = 1 ORDER BY created_at DESC LIMIT 10",
  ).bind(user.id).all<{ event_type: string; amount: number; created_at: string }>();

  return c.json({
    totals: {
      xp: m.totalXp, level: m.level, questionsAnswered: m.attempts, accuracy: m.accuracy,
      sessionsCompleted: m.sessions, durationSeconds: m.durationSeconds, avgScore: m.avgScore,
      currentStreak: m.streak.current, longestStreak: m.streak.longest,
      categoriesPractised: m.practised, categoriesAvailable: m.categories.length,
    },
    readiness: m.readiness,
    readinessWeights: READINESS_WEIGHTS,
    categories: m.categories.map((cat) => ({
      ...cat,
      accuracy: accuracy(cat.correct, cat.attempts),
      covered: cat.attempts > 0,
    })),
    trend,
    streakHistory,
    strongest,
    weakest,
    improvement: {
      recentAccuracy: recentAcc,
      previousAccuracy: prevAcc,
      recentAttempts: recentN,
      previousAttempts: prevN,
      delta: recentAcc !== null && prevAcc !== null ? recentAcc - prevAcc : null,
      insufficient: recentN === 0 || prevN === 0,
    },
    xpHistory: (xpRows.results ?? []).map((r) => ({ eventType: r.event_type, amount: r.amount, createdAt: r.created_at })),
    note: m.readiness.insufficient
      ? "Not enough data yet for a readiness indicator."
      : "Readiness is a preparation indicator, not a prediction or guarantee of placement.",
  });
});

statsRoutes.get("/xp", requireSubscription, async (c) => {
  const user = c.get("user");
  const page = Math.max(1, Number(c.req.query("page") ?? 1) || 1);
  const pageSize = 20;
  const rows = await c.env.DB.prepare(
    "SELECT event_type, amount, reference_id, created_at FROM xp_ledger WHERE user_id = ? AND is_valid = 1 ORDER BY created_at DESC LIMIT ? OFFSET ?",
  ).bind(user.id, pageSize, (page - 1) * pageSize).all<{ event_type: string; amount: number; reference_id: string | null; created_at: string }>();
  return c.json({
    totalXp: await getTotalXp(c.env.DB, user.id),
    events: (rows.results ?? []).map((r) => ({ eventType: r.event_type, amount: r.amount, createdAt: r.created_at })),
    page, pageSize,
  });
});

statsRoutes.get("/announcements", async (c) => {
  const rows = await c.env.DB.prepare(
    "SELECT title, body, published_at FROM announcements WHERE is_published = 1 ORDER BY published_at DESC LIMIT 10",
  ).all<{ title: string; body: string; published_at: string }>();
  return c.json({
    announcements: (rows.results ?? []).map((r) => ({ title: r.title, body: r.body, publishedAt: r.published_at })),
    generatedAt: nowIso(),
  });
});
