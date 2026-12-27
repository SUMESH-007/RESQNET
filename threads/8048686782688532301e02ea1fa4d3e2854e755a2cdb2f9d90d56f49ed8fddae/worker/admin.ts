import { Hono } from "hono";
import { z } from "zod";
import { type AppEnv, nowIso, writeAudit } from "./lib";
import { badFields, fieldErrors, requireAdmin } from "./auth";

export const adminRoutes = new Hono<AppEnv>();
adminRoutes.use("*", requireAdmin);

const optionsSchema = z.array(z.object({ key: z.string().trim().min(1).max(4), text: z.string().trim().min(1).max(500) })).min(2).max(8);
const rubricSchema = z.object({
  key_points: z.array(z.object({
    point: z.string().trim().min(1).max(200),
    keywords: z.array(z.string().trim().min(1).max(80)).min(1).max(20),
  })).min(1).max(12),
  min_words: z.number().int().min(5).max(500).optional(),
  structure_hint: z.string().trim().max(300).optional(),
});
const questionSchema = z.object({
  categoryId: z.string().trim().min(1).max(80),
  topic: z.string().trim().min(2).max(120),
  questionText: z.string().trim().min(5).max(4000),
  questionType: z.enum(["mcq", "short_text", "long_text", "coding", "scenario"]),
  difficulty: z.enum(["beginner", "intermediate", "advanced"]),
  options: optionsSchema.optional().nullable(),
  correctAnswer: z.string().trim().max(200).optional().nullable(),
  explanation: z.string().trim().max(4000).optional().nullable(),
  sampleAnswer: z.string().trim().max(6000).optional().nullable(),
  rubric: rubricSchema.optional().nullable(),
  starterCode: z.string().trim().max(6000).optional().nullable(),
  isPremium: z.boolean().default(false),
  isActive: z.boolean().default(true),
}).strict().superRefine((value, ctx) => {
  if (value.questionType === "mcq") {
    if (!value.options || value.options.length < 2) ctx.addIssue({ code: z.ZodIssueCode.custom, message: "MCQ questions need at least two options", path: ["options"] });
    if (!value.correctAnswer) ctx.addIssue({ code: z.ZodIssueCode.custom, message: "MCQ questions need a correct option key", path: ["correctAnswer"] });
    else if (value.options && !value.options.some((o) => o.key === value.correctAnswer)) {
      ctx.addIssue({ code: z.ZodIssueCode.custom, message: "Correct answer must match an option key", path: ["correctAnswer"] });
    }
  } else if (!value.rubric || !value.rubric.key_points.length) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, message: "Written questions need a keyword rubric", path: ["rubric"] });
  }
});

async function audit(env: AppEnv["Bindings"], actorId: string, action: string, type: string, id: string | null, meta?: Record<string, unknown>) {
  await writeAudit(env, actorId, action, type, id, meta ?? null);
}

adminRoutes.get("/overview", async (c) => {
  const db = c.env.DB;
  const since7 = new Date(Date.now() - 7 * 86_400_000).toISOString();
  const [users, verified, newUsers, active, sessions, attempts, accuracyRow, xp, badges, premium, support, reports, payments] = await Promise.all([
    db.prepare("SELECT COUNT(*) AS n FROM users").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM users WHERE email_verified = 1").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM users WHERE created_at >= ?").bind(since7).first<{ n: number }>(),
    db.prepare(
      "SELECT COUNT(DISTINCT user_id) AS n FROM (SELECT user_id FROM question_attempts WHERE created_at >= ? UNION SELECT user_id FROM practice_sessions WHERE started_at >= ?)",
    ).bind(since7, since7).first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM practice_sessions WHERE status = 'completed'").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM question_attempts").first<{ n: number }>(),
    db.prepare("SELECT COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END),0) AS correct, COUNT(*) AS n FROM question_attempts").first<{ correct: number; n: number }>(),
    db.prepare("SELECT COALESCE(SUM(amount),0) AS n FROM xp_ledger WHERE is_valid = 1").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM user_achievements").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM subscriptions WHERE plan_id = 'pro' AND status IN ('active','past_due')").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM support_requests WHERE status != 'resolved'").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM question_reports WHERE status = 'open'").first<{ n: number }>(),
    db.prepare("SELECT COUNT(*) AS n FROM payment_events").first<{ n: number }>(),
  ]);
  const attemptCount = Number(accuracyRow?.n ?? 0);
  const recentAudit = await db.prepare("SELECT action, entity_type, created_at FROM audit_logs ORDER BY created_at DESC LIMIT 10")
    .all<{ action: string; entity_type: string | null; created_at: string }>();
  return c.json({
    metrics: {
      users: Number(users?.n ?? 0),
      verifiedUsers: Number(verified?.n ?? 0),
      newUsers7d: Number(newUsers?.n ?? 0),
      activeUsers7d: Number(active?.n ?? 0),
      completedSessions: Number(sessions?.n ?? 0),
      attempts: attemptCount,
      accuracy: attemptCount ? Math.round((Number(accuracyRow?.correct ?? 0) / attemptCount) * 100) : null,
      xpAwarded: Number(xp?.n ?? 0),
      achievementsUnlocked: Number(badges?.n ?? 0),
      premiumSubscriptions: Number(premium?.n ?? 0),
      openSupport: Number(support?.n ?? 0),
      openReports: Number(reports?.n ?? 0),
      paymentEvents: Number(payments?.n ?? 0),
    },
    recentAudit: (recentAudit.results ?? []).map((a) => ({ action: a.action, entityType: a.entity_type, createdAt: a.created_at })),
    note: "Aggregate counts only. No invasive monitoring or unnecessary personal data is collected.",
  });
});

adminRoutes.get("/questions", async (c) => {
  const page = Math.max(1, Number(c.req.query("page") ?? 1) || 1);
  const pageSize = 20;
  const search = (c.req.query("q") ?? "").trim().slice(0, 80);
  const category = (c.req.query("category") ?? "").trim().slice(0, 80);
  const conditions = ["1=1"];
  const binds: unknown[] = [];
  if (search) { conditions.push("(q.question_text LIKE ? OR q.topic LIKE ?)"); binds.push(`%${search}%`, `%${search}%`); }
  if (category) { conditions.push("q.category_id = ?"); binds.push(category); }
  const rows = await c.env.DB.prepare(
    `SELECT q.*, c.name AS category_name FROM questions q JOIN categories c ON c.id = q.category_id
      WHERE ${conditions.join(" AND ")} ORDER BY q.created_at DESC LIMIT ? OFFSET ?`,
  ).bind(...binds, pageSize, (page - 1) * pageSize).all<Record<string, unknown>>();
  const total = await c.env.DB.prepare(`SELECT COUNT(*) AS n FROM questions q WHERE ${conditions.join(" AND ")}`)
    .bind(...binds).first<{ n: number }>();
  const categories = await c.env.DB.prepare("SELECT id, name FROM categories ORDER BY sort_order").all<{ id: string; name: string }>();
  return c.json({
    questions: (rows.results ?? []).map((q) => ({
      id: q.id, categoryId: q.category_id, categoryName: q.category_name, topic: q.topic,
      questionText: q.question_text, questionType: q.question_type, difficulty: q.difficulty,
      options: q.options ? JSON.parse(String(q.options)) : null, correctAnswer: q.correct_answer,
      explanation: q.explanation, sampleAnswer: q.sample_answer,
      rubric: q.rubric ? JSON.parse(String(q.rubric)) : null, starterCode: q.starter_code,
      isPremium: Boolean(q.is_premium), isActive: Boolean(q.is_active), createdAt: q.created_at,
    })),
    categories: categories.results ?? [],
    page, pageSize, total: Number(total?.n ?? 0),
  });
});

adminRoutes.post("/questions", async (c) => {
  const actor = c.get("user");
  const parsed = questionSchema.safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const q = parsed.data;
  const category = await c.env.DB.prepare("SELECT id FROM categories WHERE id = ?").bind(q.categoryId).first();
  if (!category) return badFields(c, { categoryId: "Choose an existing category." });
  const id = crypto.randomUUID();
  const now = nowIso();
  await c.env.DB.prepare(
    `INSERT INTO questions (id, category_id, topic, question_text, question_type, difficulty, options, correct_answer,
      explanation, sample_answer, rubric, starter_code, is_premium, is_active, created_by, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).bind(
    id, q.categoryId, q.topic, q.questionText, q.questionType, q.difficulty,
    q.options ? JSON.stringify(q.options) : null, q.correctAnswer ?? null, q.explanation ?? null,
    q.sampleAnswer ?? null, q.rubric ? JSON.stringify(q.rubric) : null, q.starterCode ?? null,
    q.isPremium ? 1 : 0, q.isActive ? 1 : 0, actor.id, now, now,
  ).run();
  await audit(c.env, actor.id, "admin.question_created", "question", id, { category: q.categoryId });
  return c.json({ ok: true, id }, 201);
});

adminRoutes.patch("/questions/:id", async (c) => {
  const actor = c.get("user");
  const id = c.req.param("id");
  const existing = await c.env.DB.prepare("SELECT * FROM questions WHERE id = ?").bind(id).first<Record<string, unknown>>();
  if (!existing) return c.json({ error: "Question not found." }, 404);
  const body = await c.req.json().catch(() => null);
  const current = {
    categoryId: existing.category_id,
    topic: existing.topic,
    questionText: existing.question_text,
    questionType: existing.question_type,
    difficulty: existing.difficulty,
    options: existing.options ? JSON.parse(String(existing.options)) : null,
    correctAnswer: existing.correct_answer,
    explanation: existing.explanation,
    sampleAnswer: existing.sample_answer,
    rubric: existing.rubric ? JSON.parse(String(existing.rubric)) : null,
    starterCode: existing.starter_code,
    isPremium: Boolean(existing.is_premium),
    isActive: Boolean(existing.is_active),
  };
  const parsed = questionSchema.safeParse({ ...current, ...(body && typeof body === "object" ? body : {}) });
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const q = parsed.data;
  await c.env.DB.prepare(
    `UPDATE questions SET category_id = ?, topic = ?, question_text = ?, question_type = ?, difficulty = ?,
       options = ?, correct_answer = ?, explanation = ?, sample_answer = ?, rubric = ?, starter_code = ?,
       is_premium = ?, is_active = ?, updated_at = ? WHERE id = ?`,
  ).bind(
    q.categoryId, q.topic, q.questionText, q.questionType, q.difficulty,
    q.options ? JSON.stringify(q.options) : null, q.correctAnswer ?? null, q.explanation ?? null,
    q.sampleAnswer ?? null, q.rubric ? JSON.stringify(q.rubric) : null, q.starterCode ?? null,
    q.isPremium ? 1 : 0, q.isActive ? 1 : 0, nowIso(), id,
  ).run();
  await audit(c.env, actor.id, "admin.question_updated", "question", id);
  return c.json({ ok: true });
});

adminRoutes.get("/categories", async (c) => {
  const rows = await c.env.DB.prepare(
    `SELECT c.*, (SELECT COUNT(*) FROM questions q WHERE q.category_id = c.id) AS question_count
       FROM categories c ORDER BY c.sort_order`,
  ).all<Record<string, unknown>>();
  return c.json({ categories: rows.results ?? [] });
});

adminRoutes.post("/categories", async (c) => {
  const actor = c.get("user");
  const parsed = z.object({
    name: z.string().trim().min(2).max(80), slug: z.string().trim().regex(/^[a-z0-9-]+$/).min(2).max(60),
    description: z.string().trim().min(5).max(300), iconKey: z.string().trim().max(40).default("target"),
    sortOrder: z.number().int().min(0).max(999).default(0),
  }).strict().safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const exists = await c.env.DB.prepare("SELECT id FROM categories WHERE id = ? OR slug = ?").bind(parsed.data.slug, parsed.data.slug).first();
  if (exists) return c.json({ error: "A category with this slug already exists." }, 409);
  await c.env.DB.prepare(
    "INSERT INTO categories (id, name, slug, description, icon_key, sort_order, is_active) VALUES (?, ?, ?, ?, ?, ?, 1)",
  ).bind(parsed.data.slug, parsed.data.name, parsed.data.slug, parsed.data.description, parsed.data.iconKey, parsed.data.sortOrder).run();
  await audit(c.env, actor.id, "admin.category_created", "category", parsed.data.slug);
  return c.json({ ok: true, id: parsed.data.slug }, 201);
});

adminRoutes.patch("/categories/:id", async (c) => {
  const actor = c.get("user");
  const id = c.req.param("id");
  const parsed = z.object({
    name: z.string().trim().min(2).max(80).optional(),
    description: z.string().trim().min(5).max(300).optional(),
    isActive: z.boolean().optional(),
    sortOrder: z.number().int().min(0).max(999).optional(),
  }).strict().safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const d = parsed.data;
  const columns: string[] = [];
  const binds: unknown[] = [];
  if (d.name !== undefined) { columns.push("name = ?"); binds.push(d.name); }
  if (d.description !== undefined) { columns.push("description = ?"); binds.push(d.description); }
  if (d.isActive !== undefined) { columns.push("is_active = ?"); binds.push(d.isActive ? 1 : 0); }
  if (d.sortOrder !== undefined) { columns.push("sort_order = ?"); binds.push(d.sortOrder); }
  if (!columns.length) return c.json({ error: "No changes provided." }, 400);
  binds.push(id);
  await c.env.DB.prepare(`UPDATE categories SET ${columns.join(", ")} WHERE id = ?`).bind(...binds).run();
  await audit(c.env, actor.id, "admin.category_updated", "category", id, { fields: Object.keys(d) });
  return c.json({ ok: true });
});

adminRoutes.get("/quests", async (c) => {
  const rows = await c.env.DB.prepare("SELECT * FROM quests ORDER BY quest_type, sort_order").all<Record<string, unknown>>();
  return c.json({ quests: (rows.results ?? []).map((q) => ({
    id: q.id, slug: q.slug, title: q.title, description: q.description, questType: q.quest_type,
    requirementConfig: JSON.parse(String(q.requirement_config)), xpReward: q.xp_reward, isActive: Boolean(q.is_active),
  })) });
});

adminRoutes.patch("/quests/:id", async (c) => {
  const actor = c.get("user");
  const id = c.req.param("id");
  const parsed = z.object({
    title: z.string().trim().min(3).max(100).optional(),
    description: z.string().trim().min(5).max(300).optional(),
    xpReward: z.number().int().min(5).max(1000).optional(),
    isActive: z.boolean().optional(),
  }).strict().safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const d = parsed.data;
  const columns: string[] = [];
  const binds: unknown[] = [];
  if (d.title !== undefined) { columns.push("title = ?"); binds.push(d.title); }
  if (d.description !== undefined) { columns.push("description = ?"); binds.push(d.description); }
  if (d.xpReward !== undefined) { columns.push("xp_reward = ?"); binds.push(d.xpReward); }
  if (d.isActive !== undefined) { columns.push("is_active = ?"); binds.push(d.isActive ? 1 : 0); }
  if (!columns.length) return c.json({ error: "No changes provided." }, 400);
  binds.push(id);
  await c.env.DB.prepare(`UPDATE quests SET ${columns.join(", ")} WHERE id = ?`).bind(...binds).run();
  await audit(c.env, actor.id, "admin.quest_updated", "quest", id);
  return c.json({ ok: true });
});

adminRoutes.get("/achievements", async (c) => {
  const rows = await c.env.DB.prepare("SELECT * FROM achievements ORDER BY sort_order").all<Record<string, unknown>>();
  return c.json({ achievements: rows.results ?? [] });
});

adminRoutes.patch("/achievements/:id", async (c) => {
  const actor = c.get("user");
  const parsed = z.object({ xpReward: z.number().int().min(0).max(1000).optional(), isActive: z.boolean().optional() })
    .strict().safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const columns: string[] = [];
  const binds: unknown[] = [];
  if (parsed.data.xpReward !== undefined) { columns.push("xp_reward = ?"); binds.push(parsed.data.xpReward); }
  if (parsed.data.isActive !== undefined) { columns.push("is_active = ?"); binds.push(parsed.data.isActive ? 1 : 0); }
  if (!columns.length) return c.json({ error: "No changes provided." }, 400);
  binds.push(c.req.param("id"));
  await c.env.DB.prepare(`UPDATE achievements SET ${columns.join(", ")} WHERE id = ?`).bind(...binds).run();
  await audit(c.env, actor.id, "admin.achievement_updated", "achievement", c.req.param("id"));
  return c.json({ ok: true });
});

adminRoutes.get("/config", async (c) => {
  const rows = await c.env.DB.prepare("SELECT key, value, description, updated_at FROM app_config ORDER BY key")
    .all<{ key: string; value: string; description: string; updated_at: string }>();
  return c.json({ config: rows.results ?? [] });
});

adminRoutes.patch("/config", async (c) => {
  const actor = c.get("user");
  const allowed = ["xp.mcq_correct", "xp.session_completed", "xp.first_session_bonus", "plan.pro_price_inr"];
  const parsed = z.object({ key: z.string(), value: z.string().trim().max(20) }).strict()
    .safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  if (!allowed.includes(parsed.data.key)) return c.json({ error: "That configuration key cannot be changed here." }, 400);
  const n = Number(parsed.data.value);
  if (!Number.isFinite(n) || n < 0 || n > 5000) return badFields(c, { value: "Enter a number between 0 and 5000." });
  await c.env.DB.prepare("UPDATE app_config SET value = ?, updated_at = ? WHERE key = ?")
    .bind(String(Math.floor(n)), nowIso(), parsed.data.key).run();
  await audit(c.env, actor.id, "admin.config_updated", "app_config", parsed.data.key, { value: Math.floor(n) });
  return c.json({ ok: true });
});

adminRoutes.get("/support", async (c) => {
  const rows = await c.env.DB.prepare(
    "SELECT id, email, subject, message, status, created_at FROM support_requests ORDER BY created_at DESC LIMIT 50",
  ).all<Record<string, unknown>>();
  return c.json({ requests: rows.results ?? [] });
});

adminRoutes.patch("/support/:id", async (c) => {
  const actor = c.get("user");
  const parsed = z.object({ status: z.enum(["open", "in_review", "resolved"]) }).strict()
    .safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  await c.env.DB.prepare("UPDATE support_requests SET status = ? WHERE id = ?").bind(parsed.data.status, c.req.param("id")).run();
  await audit(c.env, actor.id, "admin.support_updated", "support_request", c.req.param("id"), { status: parsed.data.status });
  return c.json({ ok: true });
});

adminRoutes.get("/reports", async (c) => {
  const rows = await c.env.DB.prepare(
    `SELECT r.id, r.reason, r.status, r.created_at, q.id AS question_id, q.question_text
       FROM question_reports r JOIN questions q ON q.id = r.question_id
      ORDER BY CASE WHEN r.status = 'open' THEN 0 ELSE 1 END, r.created_at DESC LIMIT 50`,
  ).all<Record<string, unknown>>();
  return c.json({ reports: rows.results ?? [] });
});

adminRoutes.patch("/reports/:id", async (c) => {
  const actor = c.get("user");
  const parsed = z.object({
    status: z.enum(["open", "reviewed", "dismissed"]),
    deactivateQuestion: z.boolean().optional(),
  }).strict().safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const report = await c.env.DB.prepare("SELECT question_id FROM question_reports WHERE id = ?").bind(c.req.param("id"))
    .first<{ question_id: string }>();
  if (!report) return c.json({ error: "Report not found." }, 404);
  await c.env.DB.prepare("UPDATE question_reports SET status = ? WHERE id = ?").bind(parsed.data.status, c.req.param("id")).run();
  if (parsed.data.deactivateQuestion) {
    await c.env.DB.prepare("UPDATE questions SET is_active = 0, updated_at = ? WHERE id = ?").bind(nowIso(), report.question_id).run();
  }
  await audit(c.env, actor.id, "admin.report_reviewed", "question_report", c.req.param("id"), parsed.data);
  return c.json({ ok: true });
});

adminRoutes.get("/payments", async (c) => {
  const subscriptions = await c.env.DB.prepare(
    `SELECT p.display_name, s.plan_id, s.provider, s.status, s.current_period_start, s.current_period_end
       FROM subscriptions s JOIN profiles p ON p.id = s.user_id
      WHERE s.plan_id = 'pro' ORDER BY s.updated_at DESC LIMIT 50`,
  ).all<Record<string, unknown>>();
  const events = await c.env.DB.prepare(
    "SELECT provider, provider_event_id, event_type, processing_status, amount_inr, received_at FROM payment_events ORDER BY received_at DESC LIMIT 50",
  ).all<Record<string, unknown>>();
  return c.json({
    subscriptions: subscriptions.results ?? [],
    events: events.results ?? [],
    livePaymentsEnabled: c.env.PAYMENTS_ENABLED === "true",
    note: "No payment provider is configured. No payment can be taken and premium cannot be granted from the client.",
  });
});

adminRoutes.get("/users", async (c) => {
  const rows = await c.env.DB.prepare(
    `SELECT p.display_name, p.role, p.onboarding_completed, u.email_verified, u.is_suspended, u.created_at, u.last_login_at,
            (SELECT COALESCE(SUM(amount),0) FROM xp_ledger WHERE user_id = u.id AND is_valid = 1) AS total_xp,
            (SELECT COUNT(*) FROM practice_sessions WHERE user_id = u.id AND status = 'completed') AS sessions
       FROM users u JOIN profiles p ON p.id = u.id ORDER BY u.created_at DESC LIMIT 100`,
  ).all<Record<string, unknown>>();
  return c.json({
    users: (rows.results ?? []).map((u) => ({
      displayName: u.display_name, role: u.role, verified: Boolean(u.email_verified), suspended: Boolean(u.is_suspended),
      onboardingCompleted: Boolean(u.onboarding_completed), joinedAt: u.created_at, lastLoginAt: u.last_login_at,
      totalXp: Number(u.total_xp), sessions: Number(u.sessions),
    })),
    note: "Admin assignment is intentionally not available through this API. Use a trusted database procedure.",
  });
});

adminRoutes.get("/audit", async (c) => {
  const page = Math.max(1, Number(c.req.query("page") ?? 1) || 1);
  const pageSize = 30;
  const rows = await c.env.DB.prepare(
    "SELECT action, entity_type, entity_id, metadata, created_at FROM audit_logs ORDER BY created_at DESC LIMIT ? OFFSET ?",
  ).bind(pageSize, (page - 1) * pageSize).all<Record<string, unknown>>();
  return c.json({
    logs: (rows.results ?? []).map((r) => ({
      action: r.action, entityType: r.entity_type, entityId: r.entity_id,
      metadata: r.metadata ? JSON.parse(String(r.metadata)) : null, createdAt: r.created_at,
    })),
    page, pageSize,
  });
});

adminRoutes.get("/announcements", async (c) => {
  const rows = await c.env.DB.prepare(
    "SELECT id, title, body, is_published, published_at, created_at FROM announcements ORDER BY created_at DESC LIMIT 30",
  ).all<Record<string, unknown>>();
  return c.json({ announcements: rows.results ?? [] });
});

adminRoutes.post("/announcements", async (c) => {
  const actor = c.get("user");
  const parsed = z.object({
    title: z.string().trim().min(3).max(120),
    body: z.string().trim().min(5).max(2000),
    publish: z.boolean().default(false),
  }).strict().safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const id = crypto.randomUUID();
  await c.env.DB.prepare(
    "INSERT INTO announcements (id, title, body, is_published, published_at, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
  ).bind(id, parsed.data.title, parsed.data.body, parsed.data.publish ? 1 : 0, parsed.data.publish ? nowIso() : null, actor.id, nowIso()).run();
  await audit(c.env, actor.id, "admin.announcement_created", "announcement", id, { published: parsed.data.publish });
  return c.json({ ok: true, id }, 201);
});

adminRoutes.patch("/announcements/:id", async (c) => {
  const actor = c.get("user");
  const parsed = z.object({ isPublished: z.boolean() }).strict().safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  await c.env.DB.prepare("UPDATE announcements SET is_published = ?, published_at = ? WHERE id = ?")
    .bind(parsed.data.isPublished ? 1 : 0, parsed.data.isPublished ? nowIso() : null, c.req.param("id")).run();
  await audit(c.env, actor.id, "admin.announcement_published", "announcement", c.req.param("id"), { published: parsed.data.isPublished });
  return c.json({ ok: true });
});
