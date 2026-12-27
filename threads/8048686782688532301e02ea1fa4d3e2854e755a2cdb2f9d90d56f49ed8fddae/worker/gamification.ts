import { Hono } from "hono";
import {
  type AppEnv, type AppContext, type Env, getSubscription, getTotalXp, isProSubscription,
  nowIso, parseJsonArray, rateLimit, tooMany, writeAudit,
} from "./lib";
import { requireAuth, requireSubscription } from "./auth";
import { addDays, istDateKey, istWeekStart, levelProgress, levelForXp } from "@shared/scoring";

export interface AchievementRequirement {
  metric: "attempts" | "sessions" | "mock_sessions" | "streak" | "level" | "accuracy" | "category_attempts" | "active_days" | "quests_completed";
  count: number;
  category?: string;
  min_attempts?: number;
}
export interface QuestRequirement {
  metric: "attempts" | "category_attempts" | "correct" | "sessions" | "mock_sessions" | "minutes" | "weakest_sessions";
  count: number;
  category?: string;
}

export async function awardXp(
  db: D1Database,
  input: { userId: string; eventType: string; referenceId: string | null; amount: number; idempotencyKey: string; metadata?: Record<string, unknown> },
): Promise<{ awarded: boolean; amount: number; total: number }> {
  if (input.amount <= 0) return { awarded: false, amount: 0, total: await getTotalXp(db, input.userId) };
  const result = await db.prepare(
    "INSERT OR IGNORE INTO xp_ledger (id, user_id, event_type, reference_id, amount, idempotency_key, is_valid, metadata, created_at) VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?)",
  ).bind(
    crypto.randomUUID(), input.userId, input.eventType, input.referenceId, input.amount,
    input.idempotencyKey, input.metadata ? JSON.stringify(input.metadata) : null, nowIso(),
  ).run();
  const awarded = (result.meta?.changes ?? 0) > 0;
  return { awarded, amount: awarded ? input.amount : 0, total: await getTotalXp(db, input.userId) };
}

export async function updateStreak(db: D1Database, userId: string, dateKey = istDateKey()) {
  const row = await db.prepare(
    "SELECT current_streak, longest_streak, last_qualifying_activity_date FROM user_streaks WHERE user_id = ?",
  ).bind(userId).first<{ current_streak: number; longest_streak: number; last_qualifying_activity_date: string | null }>();
  if (row?.last_qualifying_activity_date === dateKey) {
    return { current: row.current_streak, longest: row.longest_streak, alreadyCounted: true };
  }
  let current = 1;
  if (row?.last_qualifying_activity_date && addDays(row.last_qualifying_activity_date, 1) === dateKey) {
    current = row.current_streak + 1;
  }
  const longest = Math.max(current, row?.longest_streak ?? 0);
  await db.prepare(
    `INSERT INTO user_streaks (user_id, current_streak, longest_streak, last_qualifying_activity_date, updated_at)
     VALUES (?, ?, ?, ?, ?)
     ON CONFLICT(user_id) DO UPDATE SET current_streak = excluded.current_streak,
       longest_streak = excluded.longest_streak,
       last_qualifying_activity_date = excluded.last_qualifying_activity_date,
       updated_at = excluded.updated_at`,
  ).bind(userId, current, longest, dateKey, nowIso()).run();
  return { current, longest, alreadyCounted: false };
}

export async function weakestCategory(env: Env, userId: string) {
  const row = await env.DB.prepare(
    `SELECT c.id, c.slug, c.name, COUNT(a.id) AS attempts,
            COALESCE(SUM(CASE WHEN a.is_correct = 1 THEN 1 ELSE 0 END), 0) AS correct
       FROM categories c
       LEFT JOIN questions q ON q.category_id = c.id
       LEFT JOIN question_attempts a ON a.question_id = q.id AND a.user_id = ? AND a.created_at >= ?
      WHERE c.is_active = 1
      GROUP BY c.id
      ORDER BY CASE WHEN COUNT(a.id) = 0 THEN 1 ELSE 0 END ASC,
               (CAST(COALESCE(SUM(CASE WHEN a.is_correct = 1 THEN 1 ELSE 0 END), 0) AS REAL) / COUNT(a.id)) ASC,
               COUNT(a.id) DESC`,
  ).bind(userId, new Date(Date.now() - 30 * 86_400_000).toISOString()).first<{
    id: string; slug: string; name: string; attempts: number; correct: number;
  }>();
  return row ?? null;
}

async function metricValue(env: Env, userId: string, metric: string, category?: string): Promise<number> {
  const db = env.DB;
  switch (metric) {
    case "attempts":
    case "category_attempts": {
      const row = category
        ? await db.prepare(
            `SELECT COUNT(*) AS n FROM question_attempts a JOIN questions q ON q.id = a.question_id
              WHERE a.user_id = ? AND q.category_id = ?`,
          ).bind(userId, category).first<{ n: number }>()
        : await db.prepare("SELECT COUNT(*) AS n FROM question_attempts WHERE user_id = ?").bind(userId).first<{ n: number }>();
      return Number(row?.n ?? 0);
    }
    case "correct": {
      const row = category
        ? await db.prepare(
            `SELECT COUNT(*) AS n FROM question_attempts a JOIN questions q ON q.id = a.question_id
              WHERE a.user_id = ? AND a.is_correct = 1 AND q.category_id = ?`,
          ).bind(userId, category).first<{ n: number }>()
        : await db.prepare("SELECT COUNT(*) AS n FROM question_attempts WHERE user_id = ? AND is_correct = 1").bind(userId).first<{ n: number }>();
      return Number(row?.n ?? 0);
    }
    case "sessions": {
      const row = category
        ? await db.prepare("SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed' AND category_id = ?")
            .bind(userId, category).first<{ n: number }>()
        : await db.prepare("SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed'").bind(userId).first<{ n: number }>();
      return Number(row?.n ?? 0);
    }
    case "mock_sessions": {
      const row = await db.prepare(
        "SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed' AND session_type = 'mock_interview'",
      ).bind(userId).first<{ n: number }>();
      return Number(row?.n ?? 0);
    }
    case "quests_completed": {
      const row = await db.prepare("SELECT COUNT(*) AS n FROM user_quests WHERE user_id = ? AND completed_at IS NOT NULL")
        .bind(userId).first<{ n: number }>();
      return Number(row?.n ?? 0);
    }
    default:
      return 0;
  }
}

export async function evaluateAchievements(env: Env, userId: string): Promise<Array<Record<string, unknown>>> {
  const db = env.DB;
  const unlockedRows = await db.prepare("SELECT achievement_id FROM user_achievements WHERE user_id = ?")
    .bind(userId).all<{ achievement_id: string }>();
  const unlocked = new Set((unlockedRows.results ?? []).map((r) => r.achievement_id));
  const defs = await db.prepare("SELECT * FROM achievements WHERE is_active = 1 ORDER BY sort_order").all<{
    id: string; slug: string; name: string; description: string; icon_key: string; requirement_config: string; xp_reward: number;
  }>();
  const totalXp = await getTotalXp(db, userId);
  const level = levelForXp(totalXp);
  const attemptsRow = await db.prepare(
    "SELECT COUNT(*) AS n, COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END), 0) AS correct FROM question_attempts WHERE user_id = ?",
  ).bind(userId).first<{ n: number; correct: number }>();
  const attempts = Number(attemptsRow?.n ?? 0);
  const correct = Number(attemptsRow?.correct ?? 0);
  const streakRow = await db.prepare("SELECT current_streak FROM user_streaks WHERE user_id = ?")
    .bind(userId).first<{ current_streak: number }>();
  const activeDaysRow = await db.prepare(
    "SELECT COUNT(DISTINCT date(created_at, '+330 minutes')) AS n FROM question_attempts WHERE user_id = ?",
  ).bind(userId).first<{ n: number }>();

  const newlyUnlocked: Array<Record<string, unknown>> = [];
  for (const def of defs.results ?? []) {
    if (unlocked.has(def.id)) continue;
    const req = parseConfig<AchievementRequirement>(def.requirement_config);
    if (!req) continue;
    let met = false;
    switch (req.metric) {
      case "attempts": met = attempts >= req.count; break;
      case "sessions": met = (await metricValue(env, userId, "sessions")) >= req.count; break;
      case "mock_sessions": met = (await metricValue(env, userId, "mock_sessions")) >= req.count; break;
      case "quests_completed": met = (await metricValue(env, userId, "quests_completed")) >= req.count; break;
      case "category_attempts": met = (await metricValue(env, userId, "category_attempts", req.category)) >= req.count; break;
      case "streak": met = Number(streakRow?.current_streak ?? 0) >= req.count; break;
      case "level": met = level >= req.count; break;
      case "active_days": met = Number(activeDaysRow?.n ?? 0) >= req.count; break;
      case "accuracy": {
        const minAttempts = req.min_attempts ?? 20;
        met = attempts >= minAttempts && (correct / attempts) * 100 >= req.count;
        break;
      }
      default: met = false;
    }
    if (!met) continue;
    const insert = await db.prepare(
      "INSERT OR IGNORE INTO user_achievements (id, user_id, achievement_id, unlocked_at) VALUES (?, ?, ?, ?)",
    ).bind(crypto.randomUUID(), userId, def.id, nowIso()).run();
    if ((insert.meta?.changes ?? 0) === 0) continue;
    const award = await awardXp(db, {
      userId, eventType: "achievement_unlocked", referenceId: def.id, amount: def.xp_reward,
      idempotencyKey: `ach:${userId}:${def.id}`, metadata: { slug: def.slug },
    });
    await writeAudit(env, userId, "achievement.unlocked", "achievement", def.id, { slug: def.slug });
    newlyUnlocked.push({ slug: def.slug, name: def.name, description: def.description, iconKey: def.icon_key, xpReward: award.amount });
  }
  return newlyUnlocked;
}

function parseConfig<T>(raw: string | null | undefined): T | null {
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed as T : null;
  } catch {
    return null;
  }
}

function dayIndex(dateKey: string): number {
  return Math.floor(Date.parse(`${dateKey}T00:00:00.000Z`) / 86_400_000);
}

export async function getActiveQuests(db: D1Database, type: "daily" | "weekly") {
  const res = await db.prepare("SELECT * FROM quests WHERE quest_type = ? AND is_active = 1 ORDER BY sort_order")
    .bind(type).all<{
      id: string; slug: string; title: string; description: string; quest_type: "daily" | "weekly";
      requirement_config: string; xp_reward: number; sort_order: number;
    }>();
  return res.results ?? [];
}

export function currentPeriod(type: "daily" | "weekly"): string {
  return type === "daily" ? istDateKey() : istWeekStart();
}

export async function selectedQuests(db: D1Database) {
  const daily = await getActiveQuests(db, "daily");
  const weekly = await getActiveQuests(db, "weekly");
  const dailyOffset = daily.length ? dayIndex(istDateKey()) % daily.length : 0;
  const weekOffset = weekly.length ? Math.floor(dayIndex(istWeekStart()) / 7) % weekly.length : 0;
  const dailyPicked = daily.length ? Array.from({ length: Math.min(4, daily.length) }, (_, i) => daily[(dailyOffset + i) % daily.length]) : [];
  const weeklyPicked = weekly.length ? [weekly[weekOffset]] : [];
  return { daily: dailyPicked, weekly: weeklyPicked };
}

function periodStartUtc(periodKey: string): string {
  return new Date(`${periodKey}T00:00:00+05:30`).toISOString();
}

export async function questProgress(env: Env, userId: string, quest: { requirement_config: string }, periodKey: string) {
  const req = parseConfig<QuestRequirement>(quest.requirement_config);
  if (!req) return { progress: 0, target: 1 };
  const target = Math.max(1, Number(req.count) || 1);
  const start = periodStartUtc(periodKey);
  const db = env.DB;
  let progress = 0;
  switch (req.metric) {
    case "attempts":
    case "category_attempts":
    case "correct": {
      const conditions = ["a.user_id = ?", "a.created_at >= ?"];
      const binds: unknown[] = [userId, start];
      if (req.metric === "correct") conditions.push("a.is_correct = 1");
      if (req.category) { conditions.push("q.category_id = ?"); binds.push(req.category); }
      const row = await db.prepare(
        `SELECT COUNT(*) AS n FROM question_attempts a JOIN questions q ON q.id = a.question_id WHERE ${conditions.join(" AND ")}`,
      ).bind(...binds).first<{ n: number }>();
      progress = Number(row?.n ?? 0);
      break;
    }
    case "sessions": {
      const conditions = ["user_id = ?", "status = 'completed'", "started_at >= ?"];
      const binds: unknown[] = [userId, start];
      if (req.category) { conditions.push("category_id = ?"); binds.push(req.category); }
      const row = await db.prepare(`SELECT COUNT(*) AS n FROM practice_sessions WHERE ${conditions.join(" AND ")}`)
        .bind(...binds).first<{ n: number }>();
      progress = Number(row?.n ?? 0);
      break;
    }
    case "mock_sessions": {
      const row = await db.prepare(
        "SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed' AND session_type = 'mock_interview' AND started_at >= ?",
      ).bind(userId, start).first<{ n: number }>();
      progress = Number(row?.n ?? 0);
      break;
    }
    case "minutes": {
      const row = await db.prepare(
        "SELECT COALESCE(SUM(duration_seconds), 0) AS secs FROM practice_sessions WHERE user_id = ? AND status = 'completed' AND started_at >= ?",
      ).bind(userId, start).first<{ secs: number }>();
      progress = Math.floor(Number(row?.secs ?? 0) / 60);
      break;
    }
    case "weakest_sessions": {
      const weak = await weakestCategory(env, userId);
      if (weak) {
        const row = await db.prepare(
          "SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed' AND category_id = ? AND started_at >= ?",
        ).bind(userId, weak.id, start).first<{ n: number }>();
        progress = Number(row?.n ?? 0);
      }
      break;
    }
  }
  return { progress: Math.min(progress, target), target };
}

export const gamificationRoutes = new Hono<AppEnv>();

gamificationRoutes.get("/quests", requireSubscription, async (c) => {
  const user = c.get("user");
  const selected = await selectedQuests(c.env.DB);
  const result = [];
  for (const quest of [...selected.daily, ...selected.weekly]) {
    const period = currentPeriod(quest.quest_type);
    const { progress, target } = await questProgress(c.env, user.id, quest, period);
    const row = await c.env.DB.prepare(
      "SELECT completed_at, reward_claimed_at FROM user_quests WHERE user_id = ? AND quest_id = ? AND period_start = ?",
    ).bind(user.id, quest.id, period).first<{ completed_at: string | null; reward_claimed_at: string | null }>();
    result.push({
      id: quest.id,
      slug: quest.slug,
      title: quest.title,
      description: quest.description,
      type: quest.quest_type,
      xpReward: quest.xp_reward,
      progress,
      target,
      period,
      completed: progress >= target,
      claimed: Boolean(row?.reward_claimed_at),
    });
  }
  return c.json({
    quests: result,
    dailyResets: addDays(istDateKey(), 1),
    weekStart: istWeekStart(),
    note: "Quests rotate daily and weekly. Rewards are granted once per period when you claim them.",
  });
});

gamificationRoutes.post("/quests/:id/claim", requireSubscription, async (c) => {
  const user = c.get("user");
  const questId = c.req.param("id");
  const selected = await selectedQuests(c.env.DB);
  const quest = [...selected.daily, ...selected.weekly].find((q) => q.id === questId);
  if (!quest) return c.json({ error: "This quest is not active in the current period.", code: "NOT_ACTIVE" }, 404);

  const limited = await rateLimit(c.env.DB, `quest-claim:${user.id}`, 30, 60);
  if (!limited.ok) return tooMany(c, limited.retryAfter);

  const period = currentPeriod(quest.quest_type);
  const { progress, target } = await questProgress(c.env, user.id, quest, period);
  const completedAt = progress >= target ? nowIso() : null;
  await c.env.DB.prepare(
    `INSERT INTO user_quests (id, user_id, quest_id, period_start, progress, target, completed_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(user_id, quest_id, period_start) DO UPDATE SET
       progress = excluded.progress, target = excluded.target,
       completed_at = COALESCE(user_quests.completed_at, excluded.completed_at)`,
  ).bind(crypto.randomUUID(), user.id, quest.id, period, progress, target, completedAt).run();

  if (progress < target) {
    return c.json({ error: "Quest is not complete yet.", progress, target }, 400);
  }
  const existing = await c.env.DB.prepare(
    "SELECT reward_claimed_at FROM user_quests WHERE user_id = ? AND quest_id = ? AND period_start = ?",
  ).bind(user.id, quest.id, period).first<{ reward_claimed_at: string | null }>();
  if (existing?.reward_claimed_at) {
    return c.json({ alreadyClaimed: true, xpAwarded: 0, message: "This quest reward was already claimed." });
  }

  const award = await awardXp(c.env.DB, {
    userId: user.id,
    eventType: quest.quest_type === "weekly" ? "weekly_quest_completed" : "quest_completed",
    referenceId: quest.id,
    amount: quest.xp_reward,
    idempotencyKey: `quest:${user.id}:${quest.id}:${period}`,
    metadata: { period },
  });
  await c.env.DB.prepare(
    "UPDATE user_quests SET reward_claimed_at = ? WHERE user_id = ? AND quest_id = ? AND period_start = ?",
  ).bind(nowIso(), user.id, quest.id, period).run();
  const newAchievements = await evaluateAchievements(c.env, user.id);
  await writeAudit(c.env, user.id, "quest.claimed", "quest", quest.id, { period, xp: award.amount });
  const totalXp = await getTotalXp(c.env.DB, user.id);
  return c.json({
    alreadyClaimed: false,
    xpAwarded: award.amount + newAchievements.reduce((sum, a) => sum + Number(a.xpReward ?? 0), 0),
    questXp: award.amount,
    totalXp,
    level: levelProgress(totalXp).level,
    newAchievements,
  });
});

gamificationRoutes.get("/achievements", requireSubscription, async (c) => {
  const user = c.get("user");
  const defs = await c.env.DB.prepare("SELECT * FROM achievements WHERE is_active = 1 ORDER BY sort_order").all<{
    id: string; slug: string; name: string; description: string; icon_key: string;
    requirement_config: string; xp_reward: number;
  }>();
  const unlockedRows = await c.env.DB.prepare("SELECT achievement_id, unlocked_at FROM user_achievements WHERE user_id = ?")
    .bind(user.id).all<{ achievement_id: string; unlocked_at: string }>();
  const unlocked = new Map((unlockedRows.results ?? []).map((r) => [r.achievement_id, r.unlocked_at]));
  const totalXp = await getTotalXp(c.env.DB, user.id);
  const attemptsRow = await c.env.DB.prepare(
    "SELECT COUNT(*) AS n FROM question_attempts WHERE user_id = ?",
  ).bind(user.id).first<{ n: number }>();
  const streakRow = await c.env.DB.prepare("SELECT current_streak FROM user_streaks WHERE user_id = ?")
    .bind(user.id).first<{ current_streak: number }>();

  const achievements = [];
  for (const def of defs.results ?? []) {
    const req = parseConfig<AchievementRequirement>(def.requirement_config);
    let current = 0;
    let target = req?.count ?? 1;
    if (req) {
      if (req.metric === "attempts") current = Number(attemptsRow?.n ?? 0);
      else if (req.metric === "streak") current = Number(streakRow?.current_streak ?? 0);
      else if (req.metric === "level") current = levelForXp(totalXp);
      else if (req.metric === "category_attempts") current = await metricValue(c.env, user.id, "category_attempts", req.category);
      else if (req.metric === "sessions" || req.metric === "mock_sessions" || req.metric === "quests_completed") current = await metricValue(c.env, user.id, req.metric);
      else if (req.metric === "active_days") {
        const row = await c.env.DB.prepare(
          "SELECT COUNT(DISTINCT date(created_at, '+330 minutes')) AS n FROM question_attempts WHERE user_id = ?",
        ).bind(user.id).first<{ n: number }>();
        current = Number(row?.n ?? 0);
      } else if (req.metric === "accuracy") {
        target = req.min_attempts ?? 20;
        current = Number(attemptsRow?.n ?? 0);
      }
    }
    achievements.push({
      id: def.id,
      slug: def.slug,
      name: def.name,
      description: def.description,
      iconKey: def.icon_key,
      xpReward: def.xp_reward,
      current: Math.min(current, target),
      target,
      progressLabel: req?.metric === "accuracy"
        ? `Answer ${target} questions, then reach ${req.count}% accuracy`
        : `${Math.min(current, target)} / ${target}`,
      unlockedAt: unlocked.get(def.id) ?? null,
    });
  }
  return c.json({ achievements, unlockedCount: unlocked.size });
});

gamificationRoutes.get("/leaderboard", requireSubscription, async (c) => {
  const user = c.get("user");
  const period = c.req.query("period") === "all" ? "all" : "weekly";
  const page = Math.max(1, Math.min(500, Number(c.req.query("page") ?? 1) || 1));
  const pageSize = 20;
  const offset = (page - 1) * pageSize;
  const boundary = period === "weekly" ? periodStartUtc(istWeekStart()) : "1970-01-01T00:00:00.000Z";

  const totalsCte = `
    WITH totals AS (
      SELECT x.user_id, SUM(x.amount) AS period_xp,
             (SELECT COALESCE(SUM(l.amount),0) FROM xp_ledger l WHERE l.user_id = x.user_id AND l.is_valid = 1) AS total_xp,
             (SELECT COUNT(*) FROM user_achievements ua WHERE ua.user_id = x.user_id) AS achievements,
             MIN(x.created_at) AS first_reward
        FROM xp_ledger x
        JOIN profiles p ON p.id = x.user_id
        JOIN users u ON u.id = x.user_id
       WHERE x.is_valid = 1 AND x.created_at >= ?
         AND p.leaderboard_visibility = 'public' AND u.is_suspended = 0
       GROUP BY x.user_id
    ), ranked AS (
      SELECT totals.user_id, p.display_name, period_xp, total_xp, achievements,
             ROW_NUMBER() OVER (ORDER BY period_xp DESC, first_reward ASC, p.display_name ASC) AS rank
        FROM totals JOIN profiles p ON p.id = totals.user_id
    )`;

  const rows = await c.env.DB.prepare(
    `${totalsCte} SELECT rank, user_id, display_name, period_xp, total_xp, achievements FROM ranked ORDER BY rank LIMIT ? OFFSET ?`,
  ).bind(boundary, pageSize, offset).all<{
    rank: number; user_id: string; display_name: string; period_xp: number; total_xp: number; achievements: number;
  }>();

  const countRow = await c.env.DB.prepare(
    `SELECT COUNT(DISTINCT x.user_id) AS n FROM xp_ledger x
       JOIN profiles p ON p.id = x.user_id JOIN users u ON u.id = x.user_id
      WHERE x.is_valid = 1 AND x.created_at >= ? AND p.leaderboard_visibility = 'public' AND u.is_suspended = 0`,
  ).bind(boundary).first<{ n: number }>();

  let you = null;
  if (user.leaderboardVisibility === "public") {
    const youRow = await c.env.DB.prepare(
      `${totalsCte} SELECT rank, period_xp FROM ranked WHERE user_id = ? ORDER BY rank LIMIT 1`,
    ).bind(boundary, user.id).first<{ rank: number; period_xp: number }>();
    if (youRow) you = { rank: youRow.rank, xp: Number(youRow.period_xp) };
  }

  return c.json({
    period,
    entries: (rows.results ?? []).map((r) => ({
      rank: Number(r.rank),
      displayName: r.display_name,
      level: levelForXp(Number(r.total_xp)),
      xp: Number(r.period_xp),
      achievements: Number(r.achievements),
      // Identity is compared by user id: display names are not unique.
      isYou: r.user_id === user.id,
    })),
    page,
    pageSize,
    total: Number(countRow?.n ?? 0),
    you,
    visibility: user.leaderboardVisibility,
    note: "Ranked by valid XP earned in the selected period. Ties break by the earlier reward, then display name. Emails and account IDs are never shown.",
  });
});

export async function getEntitlement(c: AppContext) {
  const sub = await getSubscription(c.env.DB, c.get("user").id);
  return { pro: isProSubscription(sub), subscription: sub };
}
