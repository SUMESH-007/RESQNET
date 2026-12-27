import { Hono } from "hono";
import { deleteCookie } from "hono/cookie";
import { z } from "zod";
import {
  type AppEnv, type Env, SESSION_COOKIE, cleanText, getAuthUser, getSubscription, getTotalXp,
  isProSubscription, nowIso, rateLimit, tooMany, verifyPassword, writeAudit,
} from "./lib";
import { badFields, fieldErrors, requireAuth } from "./auth";
import { levelProgress } from "@shared/scoring";

export const profileRoutes = new Hono<AppEnv>();

async function fullProfile(env: Env, userId: string) {
  const row = await env.DB.prepare(
    `SELECT u.id, u.email, u.email_verified, u.created_at AS user_created_at,
            p.display_name, p.avatar_url, p.education_level, p.degree, p.graduation_year,
            p.target_role, p.experience_level, p.preparation_goal, p.preferred_categories,
            p.theme, p.notify_email, p.notify_quests, p.leaderboard_visibility,
            p.onboarding_completed, p.role,
            s.current_streak, s.longest_streak, s.last_qualifying_activity_date
       FROM users u JOIN profiles p ON p.id = u.id
       LEFT JOIN user_streaks s ON s.user_id = u.id
      WHERE u.id = ?`,
  ).bind(userId).first<Record<string, unknown>>();
  if (!row) return null;
  const totalXp = await getTotalXp(env.DB, userId);
  const sub = await getSubscription(env.DB, userId);
  let preferred: string[] = [];
  try {
    preferred = JSON.parse(String(row.preferred_categories ?? "[]")) as string[];
  } catch { preferred = []; }
  return {
    id: row.id,
    email: row.email,
    emailVerified: Boolean(row.email_verified),
    createdAt: row.user_created_at,
    displayName: row.display_name,
    avatarUrl: row.avatar_url,
    educationLevel: row.education_level,
    degree: row.degree,
    graduationYear: row.graduation_year,
    targetRole: row.target_role,
    experienceLevel: row.experience_level,
    preparationGoal: row.preparation_goal,
    preferredCategories: preferred,
    theme: row.theme,
    notifyEmail: Boolean(row.notify_email),
    notifyQuests: Boolean(row.notify_quests),
    leaderboardVisibility: row.leaderboard_visibility,
    onboardingCompleted: Boolean(row.onboarding_completed),
    role: row.role,
    streak: {
      current: Number(row.current_streak ?? 0),
      longest: Number(row.longest_streak ?? 0),
      lastDate: row.last_qualifying_activity_date ?? null,
    },
    xp: totalXp,
    level: levelProgress(totalXp).level,
    levelProgress: levelProgress(totalXp),
    premium: isProSubscription(sub),
    subscription: sub ?? { plan_id: "free", status: "active", name: "Arena Free", price_inr: 0 },
  };
}

profileRoutes.get("/", requireAuth, async (c) => {
  const user = c.get("user");
  const profile = await fullProfile(c.env, user.id);
  if (!profile) return c.json({ error: "Profile not found." }, 404);
  return c.json({ profile });
});

const profilePatchSchema = z.object({
  displayName: z.string().trim().min(2, "Use at least 2 characters").max(40, "Use 40 characters or fewer").optional(),
  avatarUrl: z.string().trim().max(500).nullable().optional(),
  educationLevel: z.string().trim().max(80).nullable().optional(),
  degree: z.string().trim().max(120).nullable().optional(),
  graduationYear: z.number().int().min(1990).max(2040).nullable().optional(),
  targetRole: z.string().trim().max(120).nullable().optional(),
  experienceLevel: z.string().trim().max(60).nullable().optional(),
  preparationGoal: z.string().trim().max(300).nullable().optional(),
  preferredCategories: z.array(z.string().trim().min(1).max(60)).max(9).optional(),
  theme: z.enum(["dark", "light", "system"]).optional(),
  notifyEmail: z.boolean().optional(),
  notifyQuests: z.boolean().optional(),
  leaderboardVisibility: z.enum(["public", "private"]).optional(),
}).strict();

profileRoutes.patch("/", requireAuth, async (c) => {
  const user = c.get("user");
  const parsed = profilePatchSchema.safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error), "Check the profile fields and try again.");
  const data = parsed.data;
  if (data.avatarUrl && data.avatarUrl.length > 0) {
    let valid = false;
    try {
      const url = new URL(data.avatarUrl);
      valid = url.protocol === "https:" || url.protocol === "http:";
    } catch { valid = false; }
    if (!valid) return badFields(c, { avatarUrl: "Use a valid http or https image URL." });
  }
  if (data.preferredCategories) {
    const validCats = await c.env.DB.prepare(
      `SELECT slug FROM categories WHERE is_active = 1 AND slug IN (${data.preferredCategories.map(() => "?").join(",") || "''"})`,
    ).bind(...data.preferredCategories).all<{ slug: string }>();
    const allowed = new Set((validCats.results ?? []).map((r) => r.slug));
    if (data.preferredCategories.some((slug) => !allowed.has(slug))) {
      return badFields(c, { preferredCategories: "One or more categories are not available." });
    }
  }

  const columns: string[] = [];
  const binds: unknown[] = [];
  const map: Array<[keyof typeof data, string]> = [
    ["displayName", "display_name"], ["avatarUrl", "avatar_url"], ["educationLevel", "education_level"],
    ["degree", "degree"], ["graduationYear", "graduation_year"], ["targetRole", "target_role"],
    ["experienceLevel", "experience_level"], ["preparationGoal", "preparation_goal"],
    ["preferredCategories", "preferred_categories"], ["theme", "theme"],
    ["notifyEmail", "notify_email"], ["notifyQuests", "notify_quests"],
    ["leaderboardVisibility", "leaderboard_visibility"],
  ];
  for (const [field, column] of map) {
    if (!(field in data)) continue;
    let value = data[field];
    if (field === "preferredCategories") value = JSON.stringify(value);
    else if (typeof value === "string") value = cleanText(value, field === "preparationGoal" ? 300 : 500);
    else if (typeof value === "boolean") value = value ? 1 : 0;
    columns.push(`${column} = ?`);
    binds.push(value);
  }
  if (!columns.length) return c.json({ error: "No profile fields were provided." }, 400);
  columns.push("updated_at = ?");
  binds.push(nowIso(), user.id);
  await c.env.DB.prepare(`UPDATE profiles SET ${columns.join(", ")} WHERE id = ?`).bind(...binds).run();
  await writeAudit(c.env, user.id, "profile.updated", "profile", user.id, { fields: Object.keys(data) });
  return c.json({ profile: await fullProfile(c.env, user.id), message: "Settings saved." });
});

const onboardingSchema = z.object({
  displayName: z.string().trim().min(2).max(40).optional(),
  educationLevel: z.string().trim().max(80).optional(),
  degree: z.string().trim().max(120).optional(),
  graduationYear: z.number().int().min(1990).max(2040).optional(),
  targetRole: z.string().trim().max(120).optional(),
  experienceLevel: z.string().trim().max(60).optional(),
  preparationGoal: z.string().trim().max(300).optional(),
  preferredCategories: z.array(z.string().trim().min(1).max(60)).max(9).optional(),
  skipped: z.boolean().optional(),
}).strict();

profileRoutes.post("/onboarding", requireAuth, async (c) => {
  const user = c.get("user");
  const parsed = onboardingSchema.safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error), "Check the onboarding fields and try again.");
  const d = parsed.data;
  const updates: string[] = ["onboarding_completed = 1", "updated_at = ?"];
  const binds: unknown[] = [nowIso()];
  const map: Array<[keyof typeof d, string, number]> = [
    ["displayName", "display_name", 40], ["educationLevel", "education_level", 80],
    ["degree", "degree", 120], ["targetRole", "target_role", 120],
    ["experienceLevel", "experience_level", 60], ["preparationGoal", "preparation_goal", 300],
  ];
  for (const [field, column, max] of map) {
    if (d[field] !== undefined && d[field] !== "") {
      updates.push(`${column} = ?`);
      binds.push(cleanText(String(d[field]), max));
    }
  }
  if (d.graduationYear !== undefined) { updates.push("graduation_year = ?"); binds.push(d.graduationYear); }
  if (d.preferredCategories && d.preferredCategories.length) {
    const placeholders = d.preferredCategories.map(() => "?").join(",");
    const valid = await c.env.DB.prepare(`SELECT slug FROM categories WHERE is_active = 1 AND slug IN (${placeholders})`)
      .bind(...d.preferredCategories).all<{ slug: string }>();
    updates.push("preferred_categories = ?");
    binds.push(JSON.stringify((valid.results ?? []).map((r) => r.slug)));
  }
  binds.push(user.id);
  await c.env.DB.prepare(`UPDATE profiles SET ${updates.join(", ")} WHERE id = ?`).bind(...binds).run();
  await writeAudit(c.env, user.id, "profile.onboarding_completed", "profile", user.id, { skipped: Boolean(d.skipped) });
  return c.json({ ok: true, profile: await fullProfile(c.env, user.id) });
});

profileRoutes.delete("/account", requireAuth, async (c) => {
  const user = c.get("user");
  const parsed = z.object({ password: z.string().min(1).max(128), confirmation: z.literal("DELETE") })
    .safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "Type DELETE and enter your password to confirm." }, 400);
  const row = await c.env.DB.prepare("SELECT password_hash FROM users WHERE id = ?").bind(user.id).first<{ password_hash: string }>();
  if (!row || !(await verifyPassword(parsed.data.password, row.password_hash))) {
    return c.json({ error: "Password is incorrect. Account was not deleted.", fields: { password: "Incorrect password" } }, 400);
  }
  await writeAudit(c.env, user.id, "account.deleted", "user", user.id);
  // Deleting the user cascades to profile, sessions, attempts, ledger and rewards via foreign keys.
  await c.env.DB.prepare("DELETE FROM users WHERE id = ?").bind(user.id).run();
  deleteCookie(c, SESSION_COOKIE, { path: "/" });
  return c.json({ ok: true, message: "Your account and practice records have been deleted." });
});

export const supportRoutes = new Hono<AppEnv>();

supportRoutes.post("/", async (c) => {
  const limited = await rateLimit(c.env.DB, `support:${c.req.header("cf-connecting-ip") ?? "local"}`, 5, 3600);
  if (!limited.ok) return tooMany(c, limited.retryAfter);
  const parsed = z.object({
    email: z.string().trim().toLowerCase().email("Enter a valid email").max(254),
    subject: z.string().trim().min(3, "Add a short subject").max(120),
    message: z.string().trim().min(20, "Tell us a little more (20 characters minimum)").max(4000),
  }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const user = await getAuthUser(c);
  await c.env.DB.prepare(
    "INSERT INTO support_requests (id, user_id, email, subject, message, status, created_at) VALUES (?, ?, ?, ?, ?, 'open', ?)",
  ).bind(crypto.randomUUID(), user?.id ?? null, parsed.data.email, cleanText(parsed.data.subject, 120), cleanText(parsed.data.message, 4000), nowIso()).run();
  return c.json({ ok: true, message: "Your message has been recorded. Support replies are not automated." }, 201);
});
