import { Hono } from "hono";
import { z } from "zod";
import {
  type AppEnv, type AppContext, cleanText, getConfigNumber, getTotalXp, isPro, istDateFromTimestamp,
  nowIso, parseJsonArray, rateLimit, tooMany, writeAudit,
} from "./lib";
import { badFields } from "./auth";
import { requireAuth, requireSubscription } from "./auth";
import { awardXp, evaluateAchievements, updateStreak, weakestCategory } from "./gamification";
import { levelForXp, levelProgress, scoreTextAnswer, type Rubric } from "@shared/scoring";

type SessionType = "practice" | "mock_interview" | "aptitude_test" | "coding" | "communication";

interface QuestionRow {
  id: string; category_id: string; category_slug: string; category_name: string; topic: string;
  question_text: string; question_type: "mcq" | "short_text" | "long_text" | "coding" | "scenario";
  difficulty: string; options: string | null; correct_answer: string | null; explanation: string | null;
  sample_answer: string | null; rubric: string | null; starter_code: string | null; is_premium: number;
}

interface SessionRow {
  id: string; user_id: string; category_id: string | null; session_type: SessionType; difficulty: string;
  question_ids: string; flagged_questions: string; started_at: string; completed_at: string | null;
  status: "in_progress" | "completed" | "abandoned"; score: number | null; correct_count: number;
  question_count: number; duration_seconds: number; report: string | null;
}

interface AttemptRow {
  id: string; question_id: string; submitted_answer: string; score: number; is_correct: number | null;
  feedback: string | null; time_spent_seconds: number; created_at: string;
}

function sanitizeQuestion(q: QuestionRow) {
  return {
    id: q.id,
    categoryId: q.category_id,
    categoryName: q.category_name,
    topic: q.topic,
    questionText: q.question_text,
    questionType: q.question_type,
    difficulty: q.difficulty,
    options: parseJsonArray<{ key: string; text: string }>(q.options, []),
    starterCode: q.starter_code,
    isPremium: Boolean(q.is_premium),
  };
}

function parseFeedback(raw: string | null): Record<string, unknown> | null {
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed as Record<string, unknown> : null;
  } catch {
    return null;
  }
}

/** Feedback is only returned for answers that were already submitted; pending questions never include answers. */
function summarizeAttempt(a: AttemptRow) {
  return {
    id: a.id,
    questionId: a.question_id,
    submittedAnswer: a.submitted_answer,
    score: Number(a.score),
    isCorrect: a.is_correct === null ? null : Boolean(a.is_correct),
    feedback: parseFeedback(a.feedback),
    timeSpentSeconds: a.time_spent_seconds,
    createdAt: a.created_at,
  };
}

async function getSession(c: AppContext, id: string, userId: string): Promise<SessionRow | null> {
  return c.env.DB.prepare("SELECT * FROM practice_sessions WHERE id = ? AND user_id = ?").bind(id, userId).first<SessionRow>();
}

async function getQuestions(c: AppContext, ids: string[]): Promise<QuestionRow[]> {
  if (!ids.length) return [];
  const placeholders = ids.map(() => "?").join(",");
  const res = await c.env.DB.prepare(
    `SELECT q.*, c.slug AS category_slug, c.name AS category_name
       FROM questions q JOIN categories c ON c.id = q.category_id
      WHERE q.id IN (${placeholders})`,
  ).bind(...ids).all<QuestionRow>();
  const rows = res.results ?? [];
  const byId = new Map(rows.map((r) => [r.id, r]));
  return ids.map((id) => byId.get(id)).filter((r): r is QuestionRow => Boolean(r));
}

export const practiceRoutes = new Hono<AppEnv>();

practiceRoutes.get("/categories", requireAuth, async (c) => {
  const user = c.get("user");
  const pro = await isPro(c.env.DB, user.id);
  const cats = await c.env.DB.prepare(
    `SELECT c.*,
       (SELECT COUNT(*) FROM questions q WHERE q.category_id = c.id AND q.is_active = 1 AND q.is_premium = 0) AS free_count,
       (SELECT COUNT(*) FROM questions q WHERE q.category_id = c.id AND q.is_active = 1 AND q.is_premium = 1) AS premium_count,
       (SELECT COUNT(*) FROM question_attempts a JOIN questions q ON q.id = a.question_id WHERE a.user_id = ? AND q.category_id = c.id) AS attempted
     FROM categories c WHERE c.is_active = 1 ORDER BY c.sort_order`,
  ).bind(user.id).all<{
    id: string; name: string; slug: string; description: string; icon_key: string;
    free_count: number; premium_count: number; attempted: number;
  }>();
  const topics = await c.env.DB.prepare(
    "SELECT category_id, topic, COUNT(*) AS n FROM questions WHERE is_active = 1 GROUP BY category_id, topic ORDER BY topic",
  ).all<{ category_id: string; topic: string; n: number }>();
  return c.json({
    pro,
    categories: (cats.results ?? []).map((cat) => ({
      id: cat.id,
      name: cat.name,
      slug: cat.slug,
      description: cat.description,
      iconKey: cat.icon_key,
      freeCount: Number(cat.free_count),
      premiumCount: pro ? Number(cat.premium_count) : 0,
      premiumLockedCount: pro ? 0 : Number(cat.premium_count),
      attempted: Number(cat.attempted),
      topics: (topics.results ?? []).filter((t) => t.category_id === cat.id).map((t) => ({ topic: t.topic, count: Number(t.n) })),
    })),
  });
});

practiceRoutes.get("/library/:category", requireSubscription, async (c) => {
  const user = c.get("user");
  const category = c.req.param("category") ?? "";
  const page = Math.max(1, Number(c.req.query("page") ?? 1) || 1);
  const pageSize = 12;
  const pro = await isPro(c.env.DB, user.id);
  const conditions = ["q.category_id = ?", "q.is_active = 1"];
  const binds: unknown[] = [category];
  if (!pro) conditions.push("q.is_premium = 0");
  const rows = await c.env.DB.prepare(
    `SELECT q.id, q.topic, q.question_text, q.question_type, q.difficulty, q.starter_code, q.is_premium,
            c.name AS category_name,
            (SELECT COUNT(*) FROM question_attempts a WHERE a.question_id = q.id AND a.user_id = ?) AS attempts,
            (SELECT MAX(a.score) FROM question_attempts a WHERE a.question_id = q.id AND a.user_id = ?) AS best_score
       FROM questions q JOIN categories c ON c.id = q.category_id
      WHERE ${conditions.join(" AND ")} ORDER BY q.difficulty, q.topic LIMIT ? OFFSET ?`,
  ).bind(user.id, user.id, ...binds, pageSize, (page - 1) * pageSize).all<Record<string, unknown>>();
  const total = await c.env.DB.prepare(`SELECT COUNT(*) AS n FROM questions q WHERE ${conditions.join(" AND ")}`)
    .bind(...binds).first<{ n: number }>();
  return c.json({
    category,
    pro,
    questions: (rows.results ?? []).map((q) => ({
      id: q.id, categoryName: q.category_name, topic: q.topic, questionText: q.question_text,
      questionType: q.question_type, difficulty: q.difficulty, starterCode: q.starter_code,
      isPremium: Boolean(q.is_premium), attempts: Number(q.attempts), bestScore: q.best_score === null ? null : Number(q.best_score),
    })),
    page, pageSize, total: Number(total?.n ?? 0),
  });
});

practiceRoutes.get("/library/:category/:questionId", requireSubscription, async (c) => {
  const user = c.get("user");
  const category = c.req.param("category") ?? "";
  const questionId = c.req.param("questionId") ?? "";
  const pro = await isPro(c.env.DB, user.id);
  const q = (await getQuestions(c, [questionId]))[0];
  if (!q || q.category_id !== category) return c.json({ error: "Question not found." }, 404);
  if (q.is_premium && !pro) return c.json({ error: "This premium question is not available on your current plan.", code: "PREMIUM_REQUIRED" }, 403);
  const attempts = await c.env.DB.prepare(
    `SELECT a.score, a.submitted_answer, a.feedback, a.created_at, s.status AS session_status
       FROM question_attempts a JOIN practice_sessions s ON s.id = a.session_id
      WHERE a.user_id = ? AND a.question_id = ? ORDER BY a.created_at DESC LIMIT 5`,
  ).bind(user.id, questionId).all<{ score: number; submitted_answer: string; feedback: string | null; created_at: string; session_status: string }>();
  return c.json({
    question: sanitizeQuestion(q),
    submissions: (attempts.results ?? []).map((a) => ({
      score: Number(a.score), submittedAnswer: a.submitted_answer,
      feedback: parseFeedback(a.feedback), createdAt: a.created_at, sessionStatus: a.session_status,
    })),
  });
});

practiceRoutes.post("/sessions", requireSubscription, async (c) => {
  const user = c.get("user");
  const limited = await rateLimit(c.env.DB, `start-session:${user.id}`, 40, 3600);
  if (!limited.ok) return tooMany(c, limited.retryAfter);

  const parsed = z.object({
    sessionType: z.enum(["practice", "mock_interview", "aptitude_test", "coding", "communication"]).default("practice"),
    categoryId: z.string().max(80).optional().nullable(),
    difficulty: z.enum(["beginner", "intermediate", "advanced", "mixed"]).default("mixed"),
    count: z.number().int().min(1).max(20).default(8),
    topic: z.string().max(120).optional().nullable(),
  }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, { form: "Choose a valid session configuration." });
  const body = parsed.data;
  const pro = await isPro(c.env.DB, user.id);

  const conditions: string[] = ["q.is_active = 1"];
  const binds: unknown[] = [];
  if (!pro) conditions.push("q.is_premium = 0");
  if (body.categoryId) { conditions.push("q.category_id = ?"); binds.push(body.categoryId); }
  if (body.difficulty !== "mixed") { conditions.push("q.difficulty = ?"); binds.push(body.difficulty); }
  if (body.topic) { conditions.push("q.topic = ?"); binds.push(cleanText(body.topic, 120)); }

  if (body.sessionType === "aptitude_test" && !body.categoryId) { conditions.push("q.category_id = 'aptitude'"); }
  if (body.sessionType === "coding" && !body.categoryId) { conditions.push("q.category_id = 'coding'"); }
  if (body.sessionType === "communication" && !body.categoryId) { conditions.push("q.category_id = 'communication'"); }
  if (body.sessionType === "mock_interview" && !body.categoryId) {
    conditions.push("q.category_id IN ('hr-interview','technical-interview','resume-based','communication')");
  }

  const minCount = body.sessionType === "practice" || body.sessionType === "aptitude_test" ? 5 : 3;
  const maxCount = body.sessionType === "mock_interview" ? 10 : 15;
  const count = Math.max(minCount, Math.min(body.count, maxCount));
  const found = await c.env.DB.prepare(
    `SELECT q.id FROM questions q WHERE ${conditions.join(" AND ")} ORDER BY RANDOM() LIMIT ?`,
  ).bind(...binds, count).all<{ id: string }>();
  const questionIds = (found.results ?? []).map((r) => r.id);
  if (!questionIds.length) {
    return c.json({ error: "No questions match this selection yet. Try another category, difficulty or topic.", code: "NO_QUESTIONS" }, 404);
  }

  const categoryId = body.categoryId && body.sessionType !== "mock_interview" ? body.categoryId : null;
  const id = crypto.randomUUID();
  const now = nowIso();
  await c.env.DB.prepare(
    `INSERT INTO practice_sessions (id, user_id, category_id, session_type, difficulty, question_ids, question_count, started_at, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).bind(id, user.id, categoryId, body.sessionType, body.difficulty, JSON.stringify(questionIds), questionIds.length, now, now).run();
  await writeAudit(c.env, user.id, "session.started", "practice_session", id, { type: body.sessionType, count: questionIds.length });

  const questions = await getQuestions(c, questionIds);
  return c.json({
    session: {
      id,
      sessionType: body.sessionType,
      difficulty: body.difficulty,
      categoryId,
      status: "in_progress",
      startedAt: now,
      questionCount: questionIds.length,
      questions: questions.map(sanitizeQuestion),
      attempts: [],
    },
  }, 201);
});

practiceRoutes.get("/sessions", requireSubscription, async (c) => {
  const user = c.get("user");
  const page = Math.max(1, Number(c.req.query("page") ?? 1) || 1);
  const pageSize = 10;
  const typeFilter = c.req.query("type") ?? null;
  const where = typeFilter ? "s.user_id = ? AND s.session_type = ?" : "s.user_id = ?";
  const whereBinds: unknown[] = typeFilter ? [user.id, typeFilter] : [user.id];
  const rows = await c.env.DB.prepare(
    `SELECT s.id, s.session_type, s.difficulty, s.status, s.score, s.correct_count, s.question_count,
            s.started_at, s.completed_at, s.duration_seconds, c.name AS category_name
       FROM practice_sessions s LEFT JOIN categories c ON c.id = s.category_id
      WHERE ${where} ORDER BY s.started_at DESC LIMIT ? OFFSET ?`,
  ).bind(...whereBinds, pageSize, (page - 1) * pageSize).all<{
    id: string; session_type: string; difficulty: string; status: string; score: number | null;
    correct_count: number; question_count: number; started_at: string; completed_at: string | null;
    duration_seconds: number; category_name: string | null;
  }>();
  const total = await c.env.DB.prepare(`SELECT COUNT(*) AS n FROM practice_sessions s WHERE ${where}`)
    .bind(...whereBinds).first<{ n: number }>();
  const inProgressWhere = typeFilter ? "s.user_id = ? AND s.session_type = ? AND s.status = 'in_progress'" : "s.user_id = ? AND s.status = 'in_progress'";
  const inProgress = await c.env.DB.prepare(
    `SELECT s.id, s.session_type, s.question_count, s.started_at, c.name AS category_name
       FROM practice_sessions s LEFT JOIN categories c ON c.id = s.category_id
      WHERE ${inProgressWhere} ORDER BY s.started_at DESC LIMIT 3`,
  ).bind(...whereBinds).all<{ id: string; session_type: string; question_count: number; started_at: string; category_name: string | null }>();
  return c.json({
    sessions: (rows.results ?? []).map((r) => ({
      id: r.id, sessionType: r.session_type, difficulty: r.difficulty, status: r.status,
      score: r.score === null ? null : Number(r.score), correctCount: r.correct_count,
      questionCount: r.question_count, startedAt: r.started_at, completedAt: r.completed_at,
      durationSeconds: r.duration_seconds, categoryName: r.category_name ?? "Mixed",
    })),
    inProgress: (inProgress.results ?? []).map((r) => ({
      id: r.id, sessionType: r.session_type, questionCount: r.question_count,
      startedAt: r.started_at, categoryName: r.category_name ?? "Mixed",
    })),
    page, pageSize, total: Number(total?.n ?? 0),
  });
});

practiceRoutes.get("/sessions/:id", requireSubscription, async (c) => {
  const user = c.get("user");
  const session = await getSession(c, c.req.param("id") ?? "", user.id);
  if (!session) return c.json({ error: "Session not found." }, 404);
  const ids = parseJsonArray<string>(session.question_ids, []);
  const questions = await getQuestions(c, ids);
  const attemptRows = await c.env.DB.prepare(
    "SELECT * FROM question_attempts WHERE session_id = ? AND user_id = ? ORDER BY created_at",
  ).bind(session.id, user.id).all<AttemptRow>();
  return c.json({
    session: {
      id: session.id,
      sessionType: session.session_type,
      difficulty: session.difficulty,
      categoryId: session.category_id,
      status: session.status,
      startedAt: session.started_at,
      completedAt: session.completed_at,
      questionCount: session.question_count,
      score: session.score === null ? null : Number(session.score),
      correctCount: session.correct_count,
      durationSeconds: session.duration_seconds,
      flagged: parseJsonArray<string>(session.flagged_questions, []),
      report: session.report ? JSON.parse(session.report) : null,
      questions: questions.map(sanitizeQuestion),
      attempts: (attemptRows.results ?? []).map(summarizeAttempt),
    },
  });
});

practiceRoutes.post("/sessions/:id/answer", requireSubscription, async (c) => {
  const user = c.get("user");
  const session = await getSession(c, c.req.param("id") ?? "", user.id);
  if (!session) return c.json({ error: "Session not found." }, 404);
  if (session.status !== "in_progress") return c.json({ error: "This session is already closed.", code: "SESSION_CLOSED" }, 409);

  const limited = await rateLimit(c.env.DB, `answer:${user.id}`, 180, 60);
  if (!limited.ok) return tooMany(c, limited.retryAfter);

  const parsed = z.object({
    questionId: z.string().min(1).max(80),
    answer: z.string().max(6000).default(""),
    timeSpentSeconds: z.number().int().min(0).max(86_400).default(0),
  }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "Submit a valid answer." }, 400);
  const { questionId, timeSpentSeconds } = parsed.data;
  const answer = cleanText(parsed.data.answer, 6000);
  const ids = parseJsonArray<string>(session.question_ids, []);
  if (!ids.includes(questionId)) return c.json({ error: "That question is not part of this session." }, 400);

  const existing = await c.env.DB.prepare(
    "SELECT * FROM question_attempts WHERE session_id = ? AND question_id = ? AND user_id = ?",
  ).bind(session.id, questionId, user.id).first<AttemptRow>();
  if (existing) {
    return c.json({ attempt: summarizeAttempt(existing), alreadySubmitted: true, message: "This answer was already submitted. Each question is scored once per session." });
  }

  const q = (await getQuestions(c, [questionId]))[0];
  if (!q) return c.json({ error: "Question not found." }, 404);
  if (q.is_premium && !(await isPro(c.env.DB, user.id))) {
    return c.json({ error: "This is a premium question. Upgrade access is not available yet.", code: "PREMIUM_REQUIRED" }, 403);
  }
  if (q.question_type === "mcq" && !answer) return c.json({ error: "Select an option before submitting." }, 400);
  if (q.question_type !== "mcq" && answer.length < 1) return c.json({ error: "Write an answer before submitting." }, 400);

  let score = 0;
  let isCorrect: number | null = null;
  let feedback: Record<string, unknown>;
  const options = parseJsonArray<{ key: string; text: string }>(q.options, []);

  if (q.question_type === "mcq") {
    const raw = answer.trim();
    const byKey = options.find((o) => o.key.toLowerCase() === raw.toLowerCase());
    const byText = options.find((o) => o.text.trim().toLowerCase() === raw.toLowerCase());
    const submittedKey = (byKey?.key ?? byText?.key ?? raw.toUpperCase()).toUpperCase();
    isCorrect = submittedKey === (q.correct_answer ?? "").toUpperCase() ? 1 : 0;
    score = isCorrect ? 100 : 0;
    const correctOption = options.find((o) => o.key.toUpperCase() === (q.correct_answer ?? "").toUpperCase());
    feedback = {
      mode: "deterministic",
      correct_key: q.correct_answer,
      correct_option_text: correctOption?.text ?? null,
      explanation: q.explanation,
      sample_answer: q.sample_answer,
      disclaimer: "Multiple-choice answers are scored exactly against the stored key.",
    };
  } else {
    const rubric = q.rubric ? parseJsonArray<Rubric>(q.rubric, [])[0] ?? null : null;
    const result = scoreTextAnswer(answer, rubric);
    score = result.score;
    feedback = {
      mode: "rubric",
      ...result,
      explanation: q.explanation,
      sample_answer: q.sample_answer,
      rubric_hint: rubric?.structure_hint ?? null,
    };
  }

  const id = crypto.randomUUID();
  try {
    await c.env.DB.prepare(
      `INSERT INTO question_attempts (id, user_id, session_id, question_id, submitted_answer, score, is_correct, feedback, time_spent_seconds, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    ).bind(id, user.id, session.id, questionId, answer, score, isCorrect, JSON.stringify(feedback), Math.min(timeSpentSeconds, 86_400), nowIso()).run();
  } catch {
    const again = await c.env.DB.prepare(
      "SELECT * FROM question_attempts WHERE session_id = ? AND question_id = ? AND user_id = ?",
    ).bind(session.id, questionId, user.id).first<AttemptRow>();
    if (again) return c.json({ attempt: summarizeAttempt(again), alreadySubmitted: true });
    throw new Error("Could not save the answer.");
  }

  return c.json({
    attempt: {
      id, questionId, submittedAnswer: answer, score, isCorrect: isCorrect === null ? null : Boolean(isCorrect),
      feedback, timeSpentSeconds, createdAt: nowIso(),
    },
    alreadySubmitted: false,
  });
});

practiceRoutes.post("/sessions/:id/complete", requireSubscription, async (c) => {
  const user = c.get("user");
  let session = await getSession(c, c.req.param("id") ?? "", user.id);
  if (!session) return c.json({ error: "Session not found." }, 404);

  const attemptRows = await c.env.DB.prepare(
    "SELECT * FROM question_attempts WHERE session_id = ? AND user_id = ? ORDER BY created_at",
  ).bind(session.id, user.id).all<AttemptRow>();
  const attempts = attemptRows.results ?? [];

  if (session.status === "completed") {
    return c.json({
      alreadyCompleted: true,
      message: "This session was already completed. No additional XP was awarded.",
      summary: await completionSummary(c, session, attempts, [], 0),
    });
  }
  if (session.status === "abandoned") return c.json({ error: "This session was abandoned.", code: "ABANDONED" }, 409);
  if (!attempts.length) return c.json({ error: "Answer at least one question before completing the session." }, 400);

  const score = Math.round((attempts.reduce((sum, a) => sum + Number(a.score), 0) / attempts.length) * 10) / 10;
  const correctCount = attempts.filter((a) => a.is_correct === 1).length;
  const duration = Math.max(1, Math.min(7200, Math.floor((Date.now() - new Date(session.started_at).getTime()) / 1000)));
  const completedAt = nowIso();
  const beforeXp = await getTotalXp(c.env.DB, user.id);

  const update = await c.env.DB.prepare(
    `UPDATE practice_sessions SET status = 'completed', completed_at = ?, score = ?, correct_count = ?,
       duration_seconds = ? WHERE id = ? AND user_id = ? AND status = 'in_progress'`,
  ).bind(completedAt, score, correctCount, duration, session.id, user.id).run();
  if ((update.meta?.changes ?? 0) === 0) {
    session = await getSession(c, session.id, user.id);
    return c.json({ alreadyCompleted: true, message: "This session was already completed.", summary: await completionSummary(c, session!, attempts, [], 0) });
  }

  const mcqXp = await getConfigNumber(c.env.DB, "xp.mcq_correct", 10);
  const sessionXp = await getConfigNumber(c.env.DB, "xp.session_completed", 20);
  const firstBonusXp = await getConfigNumber(c.env.DB, "xp.first_session_bonus", 25);
  const rewards: Array<{ type: string; amount: number }> = [];

  if (correctCount > 0) {
    const award = await awardXp(c.env.DB, {
      userId: user.id, eventType: "mcq_correct", referenceId: session.id,
      amount: correctCount * mcqXp, idempotencyKey: `session-correct:${session.id}`,
      metadata: { correctCount, perQuestion: mcqXp },
    });
    if (award.awarded) rewards.push({ type: "Correct answers", amount: award.amount });
  }
  const sessionAward = await awardXp(c.env.DB, {
    userId: user.id, eventType: "session_completed", referenceId: session.id,
    amount: sessionXp, idempotencyKey: `session-complete:${session.id}`,
  });
  if (sessionAward.awarded) rewards.push({ type: "Session completed", amount: sessionAward.amount });

  const completedCount = await c.env.DB.prepare(
    "SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed'",
  ).bind(user.id).first<{ n: number }>();
  if (Number(completedCount?.n ?? 0) === 1) {
    const firstAward = await awardXp(c.env.DB, {
      userId: user.id, eventType: "first_session_bonus", referenceId: session.id,
      amount: firstBonusXp, idempotencyKey: `first-session:${user.id}`,
    });
    if (firstAward.awarded) rewards.push({ type: "First session bonus", amount: firstAward.amount });
  }

  const streak = await updateStreak(c.env.DB, user.id, istDateFromTimestamp(completedAt));
  const newAchievements = await evaluateAchievements(c.env, user.id);
  for (const ach of newAchievements) {
    rewards.push({ type: `Achievement: ${String(ach.name)}`, amount: Number(ach.xpReward) });
  }
  await writeAudit(c.env, user.id, "session.completed", "practice_session", session.id, { score, correctCount, duration });

  const afterSession = await getSession(c, session.id, user.id);
  const totalXp = await getTotalXp(c.env.DB, user.id);
  const beforeLevel = levelForXp(beforeXp);
  const afterLevel = levelForXp(totalXp);
  const report = await buildReport(c, afterSession!, attempts);

  if (report) {
    await c.env.DB.prepare("UPDATE practice_sessions SET report = ? WHERE id = ?")
      .bind(JSON.stringify(report), session.id).run();
  }

  return c.json({
    alreadyCompleted: false,
    summary: {
      sessionId: session.id,
      sessionType: session.session_type,
      score,
      correctCount,
      answeredCount: attempts.length,
      questionCount: session.question_count,
      durationSeconds: duration,
      xpAwarded: rewards.reduce((sum, r) => sum + r.amount, 0),
      rewards,
      totalXp,
      level: afterLevel,
      levelUp: afterLevel > beforeLevel,
      levelProgress: levelProgress(totalXp),
      streak,
      newAchievements,
      report,
    },
  });
});

async function buildReport(c: AppContext, session: SessionRow, attempts: AttemptRow[]) {
  const ids = parseJsonArray<string>(session.question_ids, []);
  const questions = await getQuestions(c, ids);
  const qMap = new Map(questions.map((q) => [q.id, q]));
  const catRows = await c.env.DB.prepare(
    `SELECT c.name, AVG(a.score) AS avg_score, COUNT(a.id) AS answered
       FROM question_attempts a JOIN questions q ON q.id = a.question_id JOIN categories c ON c.id = q.category_id
      WHERE a.session_id = ? GROUP BY c.id ORDER BY avg_score DESC`,
  ).bind(session.id).all<{ name: string; avg_score: number; answered: number }>();
  const categoryScores = (catRows.results ?? []).map((r) => ({
    category: r.name, averageScore: Math.round(Number(r.avg_score) * 10) / 10, answered: Number(r.answered),
  }));
  const strong = attempts.filter((a) => Number(a.score) >= 70).map((a) => {
    const q = qMap.get(a.question_id);
    return { topic: q?.topic ?? "Question", question: q?.question_text ?? "", score: Number(a.score) };
  });
  const improve = attempts.filter((a) => Number(a.score) < 50).map((a) => {
    const q = qMap.get(a.question_id);
    return { topic: q?.topic ?? "Question", question: q?.question_text ?? "", score: Number(a.score) };
  });
  const modelAnswers = attempts.map((a) => {
    const q = qMap.get(a.question_id);
    const fb = a.feedback ? JSON.parse(a.feedback) as Record<string, unknown> : {};
    return {
      topic: q?.topic ?? "Question",
      question: q?.question_text ?? "",
      modelAnswer: q?.sample_answer ?? (typeof fb.sample_answer === "string" ? fb.sample_answer : null),
      yourScore: Number(a.score),
    };
  }).filter((m) => m.modelAnswer);
  const weakest = categoryScores.length ? categoryScores[categoryScores.length - 1] : null;
  const nextSteps = [
    weakest ? `Review the "${weakest.category}" explanations, then run a short focused session.` : "Continue with a mixed practice session.",
    improve.length ? "Rewrite your two lowest-scoring answers using the suggested structure, then compare with the model answer." : "Increase difficulty to keep the practice challenging.",
    "Claim any completed daily quests from the Daily Quests page.",
  ];
  return {
    generatedAt: nowIso(),
    overallScore: Math.round(session.score ?? 0),
    categoryScores,
    completeness: { answered: attempts.length, total: session.question_count },
    strongAnswers: strong,
    areasToImprove: improve,
    modelAnswers,
    nextSteps,
    disclaimer: "This report is generated from deterministic scoring and rubric keywords. It is a practice aid, not a professional assessment or a guarantee of interview performance.",
  };
}

/**
 * Summary for a session that was already scored. It carries the same fields as a
 * fresh completion (level, total XP, streak, level progress) with the XP awards
 * empty, because clients render one shape for both cases. Leaving those fields
 * out made re-opening results from history crash on `streak.current`.
 */
async function completionSummary(c: AppContext, session: SessionRow, attempts: AttemptRow[], _achievements: unknown[], xpAwarded: number) {
  const ids = parseJsonArray<string>(session.question_ids, []);
  const questions = await getQuestions(c, ids);
  const totalXp = await getTotalXp(c.env.DB, session.user_id);
  const streakRow = await c.env.DB.prepare(
    "SELECT current_streak, longest_streak FROM user_streaks WHERE user_id = ?",
  ).bind(session.user_id).first<{ current_streak: number; longest_streak: number }>();
  return {
    sessionId: session.id,
    sessionType: session.session_type,
    score: session.score === null ? null : Number(session.score),
    correctCount: session.correct_count,
    answeredCount: attempts.length,
    questionCount: session.question_count,
    durationSeconds: session.duration_seconds,
    xpAwarded,
    rewards: [],
    totalXp,
    level: levelForXp(totalXp),
    levelUp: false,
    levelProgress: levelProgress(totalXp),
    streak: {
      current: Number(streakRow?.current_streak ?? 0),
      longest: Number(streakRow?.longest_streak ?? 0),
      alreadyCounted: true,
    },
    newAchievements: [],
    report: session.report ? JSON.parse(session.report) : await buildReport(c, session, attempts),
    questions: questions.map(sanitizeQuestion),
  };
}

practiceRoutes.post("/sessions/:id/abandon", requireSubscription, async (c) => {
  const user = c.get("user");
  const session = await getSession(c, c.req.param("id") ?? "", user.id);
  if (!session) return c.json({ error: "Session not found." }, 404);
  if (session.status === "completed") return c.json({ error: "Completed sessions cannot be abandoned." }, 409);
  await c.env.DB.prepare(
    "UPDATE practice_sessions SET status = 'abandoned', completed_at = ? WHERE id = ? AND user_id = ? AND status = 'in_progress'",
  ).bind(nowIso(), session.id, user.id).run();
  return c.json({ ok: true, message: "Session closed. No XP was awarded for unanswered work." });
});

practiceRoutes.post("/sessions/:id/flag", requireSubscription, async (c) => {
  const user = c.get("user");
  const session = await getSession(c, c.req.param("id") ?? "", user.id);
  if (!session) return c.json({ error: "Session not found." }, 404);
  const parsed = z.object({ questionId: z.string().min(1).max(80) }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "Invalid question." }, 400);
  const ids = parseJsonArray<string>(session.question_ids, []);
  if (!ids.includes(parsed.data.questionId)) return c.json({ error: "Question is not in this session." }, 400);
  const flagged = new Set(parseJsonArray<string>(session.flagged_questions, []));
  if (flagged.has(parsed.data.questionId)) flagged.delete(parsed.data.questionId);
  else flagged.add(parsed.data.questionId);
  await c.env.DB.prepare("UPDATE practice_sessions SET flagged_questions = ? WHERE id = ? AND user_id = ?")
    .bind(JSON.stringify([...flagged]), session.id, user.id).run();
  return c.json({ flagged: [...flagged] });
});

practiceRoutes.post("/questions/:id/report", requireSubscription, async (c) => {
  const user = c.get("user");
  const parsed = z.object({ reason: z.string().trim().min(5).max(500) }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "Describe the issue in at least 5 characters." }, 400);
  const question = await c.env.DB.prepare("SELECT id FROM questions WHERE id = ?").bind(c.req.param("id")).first();
  if (!question) return c.json({ error: "Question not found." }, 404);
  const limited = await rateLimit(c.env.DB, `flag-question:${user.id}`, 10, 3600);
  if (!limited.ok) return tooMany(c, limited.retryAfter);
  await c.env.DB.prepare("INSERT INTO question_reports (id, question_id, user_id, reason, created_at) VALUES (?, ?, ?, ?, ?)")
    .bind(crypto.randomUUID(), c.req.param("id"), user.id, cleanText(parsed.data.reason, 500), nowIso()).run();
  return c.json({ ok: true, message: "Thanks. A moderator will review this question." });
});

practiceRoutes.get("/aptitude", requireSubscription, async (c) => {
  const user = c.get("user");
  const topics = await c.env.DB.prepare(
    `SELECT q.topic,
            COUNT(a.id) AS attempts,
            COALESCE(SUM(CASE WHEN a.is_correct = 1 THEN 1 ELSE 0 END), 0) AS correct,
            AVG(a.score) AS avg_score,
            SUM(CASE WHEN a.id IS NULL THEN 1 ELSE 0 END) AS unread
       FROM questions q LEFT JOIN question_attempts a ON a.question_id = q.id AND a.user_id = ?
      WHERE q.category_id = 'aptitude' AND q.is_active = 1
      GROUP BY q.topic ORDER BY q.topic`,
  ).bind(user.id).all<{ topic: string; attempts: number; correct: number; avg_score: number | null; unread: number }>();
  const sessions = await c.env.DB.prepare(
    `SELECT id, score, correct_count, question_count, started_at, completed_at, status, duration_seconds
       FROM practice_sessions WHERE user_id = ? AND session_type = 'aptitude_test' ORDER BY started_at DESC LIMIT 10`,
  ).bind(user.id).all<Record<string, unknown>>();
  return c.json({
    topics: (topics.results ?? []).map((t) => ({
      topic: t.topic, attempts: Number(t.attempts), correct: Number(t.correct),
      accuracy: Number(t.attempts) ? Math.round((Number(t.correct) / Number(t.attempts)) * 100) : null,
      averageScore: t.avg_score === null ? null : Math.round(Number(t.avg_score)),
    })),
    sessions: (sessions.results ?? []).map((s) => ({
      id: s.id, score: s.score === null ? null : Math.round(Number(s.score)), correctCount: s.correct_count,
      questionCount: s.question_count, startedAt: s.started_at, completedAt: s.completed_at,
      status: s.status, durationSeconds: s.duration_seconds,
    })),
  });
});

practiceRoutes.get("/recommendation", requireSubscription, async (c) => {
  const user = c.get("user");
  const weak = await weakestCategory(c.env, user.id);
  const inProgress = await c.env.DB.prepare(
    "SELECT id FROM practice_sessions WHERE user_id = ? AND status = 'in_progress' ORDER BY started_at DESC LIMIT 1",
  ).bind(user.id).first<{ id: string }>();
  const sessions = await c.env.DB.prepare("SELECT COUNT(*) AS n FROM practice_sessions WHERE user_id = ? AND status = 'completed'")
    .bind(user.id).first<{ n: number }>();
  if (weak) {
    const attempts = Number(weak.attempts ?? 0);
    const acc = attempts ? Math.round((Number(weak.correct) / attempts) * 100) : null;
    const practisedRow = await c.env.DB.prepare(
      "SELECT COUNT(DISTINCT q.category_id) AS n FROM question_attempts a JOIN questions q ON q.id = a.question_id WHERE a.user_id = ?",
    ).bind(user.id).first<{ n: number }>();
    const practised = Number(practisedRow?.n ?? 0);
    return c.json({
      recommendation: {
        categoryId: weak.id,
        categoryName: weak.name,
        reason: attempts === 0
          ? `You have not practised ${weak.name} yet. A short session will broaden your coverage.`
          : practised <= 1
            ? `${weak.name} is the only category you have attempted so far. Try another category to build wider coverage.`
            : `${weak.name} has your lowest average score right now (${acc}% accuracy over ${attempts} attempts).`,
        suggestedType: weak.id === "aptitude" ? "aptitude_test" : "practice",
        suggestedCount: 5,
        resumeSessionId: inProgress?.id ?? null,
        completedSessions: Number(sessions?.n ?? 0),
      },
    });
  }
  return c.json({ recommendation: { resumeSessionId: inProgress?.id ?? null, completedSessions: Number(sessions?.n ?? 0) } });
});

practiceRoutes.get("/sessions/:id/review", requireSubscription, async (c) => {
  const user = c.get("user");
  const session = await getSession(c, c.req.param("id") ?? "", user.id);
  if (!session) return c.json({ error: "Session not found." }, 404);
  if (session.status !== "completed") return c.json({ error: "Complete the session before opening the review." }, 409);
  const ids = parseJsonArray<string>(session.question_ids, []);
  const questions = await getQuestions(c, ids);
  const attempts = await c.env.DB.prepare("SELECT * FROM question_attempts WHERE session_id = ? AND user_id = ?")
    .bind(session.id, user.id).all<AttemptRow>();
  const attemptMap = new Map((attempts.results ?? []).map((a) => [a.question_id, a]));
  return c.json({
    session: {
      id: session.id, score: session.score, status: session.status, completedAt: session.completed_at,
      report: session.report ? JSON.parse(session.report) : null,
      questions: questions.map((q) => {
        const a = attemptMap.get(q.id);
        return {
          ...sanitizeQuestion(q),
          correctAnswer: q.correct_answer,
          explanation: q.explanation,
          sampleAnswer: q.sample_answer,
          yourAnswer: a?.submitted_answer ?? null,
          yourScore: a ? Number(a.score) : null,
          feedback: a?.feedback ? JSON.parse(a.feedback) : null,
        };
      }),
    },
  });
});
