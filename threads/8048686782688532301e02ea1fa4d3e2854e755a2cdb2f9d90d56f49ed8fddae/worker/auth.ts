import { Hono } from "hono";
import { deleteCookie, getCookie, setCookie } from "hono/cookie";
import { z } from "zod";
import {
  type AppEnv, type AppContext, type AuthUser, SESSION_COOKIE, SESSION_DAYS,
  bearerToken, cleanText, clientKey, daysFromNow, devOpenAccessAllowed, getAuthUser, getSubscription,
  hashPassword, isPro, isProSubscription, nowIso, randomToken, rateLimit, sha256Hex, tooMany,
  verifyPassword, writeAudit,
} from "./lib";

export const authRoutes = new Hono<AppEnv>();

export const emailSchema = z.string().trim().toLowerCase().email("Enter a valid email address").max(254);
export const passwordSchema = z.string().min(8, "Use at least 8 characters").max(128, "Password is too long")
  .refine((v) => /[A-Za-z]/.test(v) && /[0-9]/.test(v), "Include at least one letter and one number");
export const displayNameSchema = z.string().trim().min(2, "Use at least 2 characters").max(40, "Use 40 characters or fewer");

export function fieldErrors(error: z.ZodError): Record<string, string> {
  const fields: Record<string, string> = {};
  for (const issue of error.issues) {
    const key = String(issue.path[0] ?? "form");
    if (!fields[key]) fields[key] = issue.message;
  }
  return fields;
}

export function badFields(c: AppContext, fields: Record<string, string>, message = "Please fix the highlighted fields.") {
  return c.json({ error: message, fields }, 400);
}

function isSecureRequest(c: AppContext): boolean {
  return new URL(c.req.url).protocol === "https:";
}

async function createSession(c: AppContext, userId: string): Promise<void> {
  const token = randomToken(32);
  const tokenHash = await sha256Hex(token);
  const expires = daysFromNow(SESSION_DAYS);
  await c.env.DB.prepare(
    "INSERT INTO auth_sessions (id, user_id, token_hash, expires_at, created_at, ip_hash, user_agent) VALUES (?, ?, ?, ?, ?, ?, ?)",
  ).bind(
    crypto.randomUUID(), userId, tokenHash, expires.toISOString(), nowIso(),
    await sha256Hex(clientKey(c, "ip")), cleanText(c.req.header("user-agent") ?? "", 180),
  ).run();
  setCookie(c, SESSION_COOKIE, token, {
    httpOnly: true,
    sameSite: "Lax",
    secure: isSecureRequest(c),
    path: "/",
    maxAge: SESSION_DAYS * 86_400,
  });
}

async function createEmailToken(c: AppContext, userId: string, kind: "verify" | "reset", hours: number): Promise<string> {
  const token = randomToken(32);
  await c.env.DB.prepare(
    "UPDATE email_tokens SET used_at = ? WHERE user_id = ? AND kind = ? AND used_at IS NULL",
  ).bind(nowIso(), userId, kind).run();
  await c.env.DB.prepare(
    "INSERT INTO email_tokens (id, user_id, kind, token_hash, expires_at, created_at) VALUES (?, ?, ?, ?, ?, ?)",
  ).bind(crypto.randomUUID(), userId, kind, await sha256Hex(token), daysFromNow(hours / 24).toISOString(), nowIso()).run();
  return token;
}

export function authUserFromRow(row: {
  id: string; email: string; email_verified: number; display_name: string; role: "user" | "admin";
  onboarding_completed: number; leaderboard_visibility: "public" | "private";
}): AuthUser {
  return {
    id: row.id,
    email: row.email,
    emailVerified: Boolean(row.email_verified),
    displayName: row.display_name,
    role: row.role,
    onboardingCompleted: Boolean(row.onboarding_completed),
    leaderboardVisibility: row.leaderboard_visibility,
  };
}

/**
 * Creates a user, profile, free subscription and verification token in one batch.
 * Shared by the web cookie flow and the native token flow so account creation can
 * never drift between the two clients.
 */
export async function createAccount(
  c: AppContext,
  email: string,
  password: string,
  displayName: string,
): Promise<{ userId: string; verifyToken: string }> {
  const userId = crypto.randomUUID();
  const now = nowIso();
  const passwordHash = await hashPassword(password);
  const verifyToken = randomToken(32);
  const verifyHash = await sha256Hex(verifyToken);

  await c.env.DB.batch([
    c.env.DB.prepare("INSERT INTO users (id, email, password_hash, email_verified, created_at, updated_at) VALUES (?, ?, ?, 0, ?, ?)")
      .bind(userId, email, passwordHash, now, now),
    c.env.DB.prepare("INSERT INTO profiles (id, display_name, created_at, updated_at) VALUES (?, ?, ?, ?)")
      .bind(userId, displayName, now, now),
    c.env.DB.prepare("INSERT INTO subscriptions (id, user_id, plan_id, provider, status, created_at, updated_at) VALUES (?, ?, 'free', 'none', 'active', ?, ?)")
      .bind(crypto.randomUUID(), userId, now, now),
    c.env.DB.prepare("INSERT INTO email_tokens (id, user_id, kind, token_hash, expires_at, created_at) VALUES (?, ?, 'verify', ?, ?, ?)")
      .bind(crypto.randomUUID(), userId, verifyHash, daysFromNow(1).toISOString(), now),
  ]);

  return { userId, verifyToken };
}

export async function requireAuth(c: AppContext, next: () => Promise<void>) {
  const user = await getAuthUser(c);
  if (!user) return c.json({ error: "Please sign in to continue.", code: "UNAUTHENTICATED" }, 401);
  c.set("user", user);
  await next();
}

/**
 * Subscription gate for premium endpoints.
 *
 * Hiding a screen is not access control: every interactive feature (practice
 * sessions, questions, answers, scoring, quests, achievements, leaderboards and
 * analytics) runs behind this middleware, so a client that skips the paywall still
 * gets a 403 from the API. The check reads the D1 entitlement on each request.
 */
export async function requireSubscription(c: AppContext, next: () => Promise<void>) {
  const user = await getAuthUser(c);
  if (!user) return c.json({ error: "Please sign in to continue.", code: "UNAUTHENTICATED" }, 401);
  c.set("user", user);
  const subscription = await getSubscription(c.env.DB, user.id);
  if (!isProSubscription(subscription)) {
    // Development-only escape hatch for a single allowlisted test account. It is
    // evaluated strictly server-side (session identity + DEV_OPEN_ACCESS +
    // ENVIRONMENT=development) and only after the real subscription lookup fails,
    // so entitlement logic is unchanged and every other account still gets 402.
    if (devOpenAccessAllowed(c.env, user)) {
      await next();
      return;
    }
    return c.json({
      error: "An Arena Pro subscription is required for this feature.",
      code: "SUBSCRIPTION_REQUIRED",
      subscription: {
        status: subscription?.status ?? "inactive",
        productId: subscription?.product_id ?? null,
        currentPeriodEnd: subscription?.current_period_end ?? null,
      },
    }, 402);
  }
  await next();
}

export async function requireAdmin(c: AppContext, next: () => Promise<void>) {
  const user = await getAuthUser(c);
  if (!user) return c.json({ error: "Please sign in to continue.", code: "UNAUTHENTICATED" }, 401);
  if (user.role !== "admin") return c.json({ error: "You do not have permission to access this area.", code: "FORBIDDEN" }, 403);
  c.set("user", user);
  await next();
}

authRoutes.post("/signup", async (c) => {
  // Keyed per IP, but generous: college campuses share one NAT address, so a tight
  // per-IP limit would block a whole classroom during a placement drive.
  const limited = await rateLimit(c.env.DB, clientKey(c, "signup"), 40, 3600);
  if (!limited.ok) return tooMany(c, limited.retryAfter);

  const body = await c.req.json().catch(() => null);
  const parsed = z.object({ email: emailSchema, password: passwordSchema, displayName: displayNameSchema }).safeParse(body);
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const { email, password } = parsed.data;
  const displayName = cleanText(parsed.data.displayName, 40);

  const existing = await c.env.DB.prepare("SELECT id FROM users WHERE email = ?").bind(email).first();
  if (existing) {
    return c.json({ error: "An account with this email already exists. Try signing in instead.", code: "EMAIL_TAKEN" }, 409);
  }

  const { userId, verifyToken } = await createAccount(c, email, password, displayName);

  await createSession(c, userId);
  await writeAudit(c.env, userId, "auth.signup", "user", userId);

  const isDev = c.env.ENVIRONMENT === "development";
  return c.json({
    user: { id: userId, email, emailVerified: false, displayName, role: "user", onboardingCompleted: false, leaderboardVisibility: "public" },
    ...(isDev ? { devVerificationToken: verifyToken, devNote: "Development mode: email delivery is not configured, so the verification token is shown here. It is never returned in production." } : {}),
  }, 201);
});

authRoutes.post("/login", async (c) => {
  const body = await c.req.json().catch(() => null);
  const parsed = z.object({ email: emailSchema, password: z.string().min(1, "Enter your password").max(128) }).safeParse(body);
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const { email, password } = parsed.data;

  const ipLimited = await rateLimit(c.env.DB, clientKey(c, "login-ip"), 25, 900);
  if (!ipLimited.ok) return tooMany(c, ipLimited.retryAfter);
  const accountLimited = await rateLimit(c.env.DB, `login-account:${await sha256Hex(email)}`, 10, 900);
  if (!accountLimited.ok) return tooMany(c, accountLimited.retryAfter);

  const row = await c.env.DB.prepare(
    `SELECT u.id, u.email, u.password_hash, u.email_verified, u.is_suspended,
            p.display_name, p.role, p.onboarding_completed, p.leaderboard_visibility
       FROM users u JOIN profiles p ON p.id = u.id WHERE u.email = ?`,
  ).bind(email).first<{
    id: string; email: string; password_hash: string; email_verified: number; is_suspended: number;
    display_name: string; role: "user" | "admin"; onboarding_completed: number; leaderboard_visibility: "public" | "private";
  }>();

  if (!row || !(await verifyPassword(password, row.password_hash))) {
    return c.json({ error: "Incorrect email or password.", code: "INVALID_CREDENTIALS" }, 401);
  }
  if (row.is_suspended) return c.json({ error: "This account is suspended. Please contact support.", code: "SUSPENDED" }, 403);

  await createSession(c, row.id);
  await c.env.DB.prepare("UPDATE users SET last_login_at = ?, updated_at = ? WHERE id = ?").bind(nowIso(), nowIso(), row.id).run();
  await writeAudit(c.env, row.id, "auth.login", "user", row.id);
  return c.json({ user: authUserFromRow(row), premium: await isPro(c.env.DB, row.id) });
});

authRoutes.post("/logout", async (c) => {
  const token = getCookie(c, SESSION_COOKIE);
  if (token) {
    await c.env.DB.prepare("DELETE FROM auth_sessions WHERE token_hash = ?").bind(await sha256Hex(token)).run();
  }
  deleteCookie(c, SESSION_COOKIE, { path: "/" });
  return c.json({ ok: true });
});

authRoutes.get("/me", async (c) => {
  const user = await getAuthUser(c);
  if (!user) return c.json({ user: null }, 200);
  return c.json({ user, premium: await isPro(c.env.DB, user.id) });
});

authRoutes.post("/verify-email", async (c) => {
  const limited = await rateLimit(c.env.DB, clientKey(c, "verify"), 15, 900);
  if (!limited.ok) return tooMany(c, limited.retryAfter);
  const parsed = z.object({ token: z.string().min(10).max(200) }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "This verification link is invalid." }, 400);
  const hash = await sha256Hex(parsed.data.token);
  const row = await c.env.DB.prepare(
    "SELECT id, user_id, expires_at, used_at FROM email_tokens WHERE token_hash = ? AND kind = 'verify'",
  ).bind(hash).first<{ id: string; user_id: string; expires_at: string; used_at: string | null }>();
  if (!row || row.used_at) return c.json({ error: "This verification link has already been used or is invalid." }, 400);
  if (new Date(row.expires_at).getTime() < Date.now()) return c.json({ error: "This verification link has expired. Request a new one." }, 400);
  await c.env.DB.batch([
    c.env.DB.prepare("UPDATE users SET email_verified = 1, updated_at = ? WHERE id = ?").bind(nowIso(), row.user_id),
    c.env.DB.prepare("UPDATE email_tokens SET used_at = ? WHERE id = ?").bind(nowIso(), row.id),
  ]);
  await writeAudit(c.env, row.user_id, "auth.email_verified", "user", row.user_id);
  return c.json({ ok: true, message: "Email verified. You are all set." });
});

authRoutes.post("/resend-verification", requireAuth, async (c) => {
  const user = c.get("user");
  if (user.emailVerified) return c.json({ error: "Your email is already verified." }, 400);
  const limited = await rateLimit(c.env.DB, `resend:${user.id}`, 3, 600);
  if (!limited.ok) return tooMany(c, limited.retryAfter);
  const token = await createEmailToken(c, user.id, "verify", 24);
  return c.json({
    ok: true,
    message: "A new verification link has been created.",
    ...(c.env.ENVIRONMENT === "development" ? { devVerificationToken: token } : {}),
  });
});

authRoutes.post("/forgot-password", async (c) => {
  const limited = await rateLimit(c.env.DB, clientKey(c, "forgot"), 5, 900);
  if (!limited.ok) return tooMany(c, limited.retryAfter);
  const parsed = z.object({ email: emailSchema }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const user = await c.env.DB.prepare("SELECT id FROM users WHERE email = ?").bind(parsed.data.email).first<{ id: string }>();
  let devToken: string | undefined;
  if (user) {
    devToken = await createEmailToken(c, user.id, "reset", 1);
    await writeAudit(c.env, user.id, "auth.reset_requested", "user", user.id);
  }
  return c.json({
    ok: true,
    message: "If an account exists for that email, a password reset link has been created.",
    ...(c.env.ENVIRONMENT === "development" && devToken ? { devResetToken: devToken } : {}),
  });
});

authRoutes.post("/reset-password", async (c) => {
  const limited = await rateLimit(c.env.DB, clientKey(c, "reset"), 10, 900);
  if (!limited.ok) return tooMany(c, limited.retryAfter);
  const parsed = z.object({ token: z.string().min(10).max(200), password: passwordSchema })
    .safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const hash = await sha256Hex(parsed.data.token);
  const row = await c.env.DB.prepare(
    "SELECT id, user_id, expires_at, used_at FROM email_tokens WHERE token_hash = ? AND kind = 'reset'",
  ).bind(hash).first<{ id: string; user_id: string; expires_at: string; used_at: string | null }>();
  if (!row || row.used_at || new Date(row.expires_at).getTime() < Date.now()) {
    return c.json({ error: "This reset link is invalid or has expired. Request a new one." }, 400);
  }
  const passwordHash = await hashPassword(parsed.data.password);
  await c.env.DB.batch([
    c.env.DB.prepare("UPDATE users SET password_hash = ?, updated_at = ? WHERE id = ?").bind(passwordHash, nowIso(), row.user_id),
    c.env.DB.prepare("UPDATE email_tokens SET used_at = ? WHERE id = ?").bind(nowIso(), row.id),
    c.env.DB.prepare("DELETE FROM auth_sessions WHERE user_id = ?").bind(row.user_id),
  ]);
  deleteCookie(c, SESSION_COOKIE, { path: "/" });
  await writeAudit(c.env, row.user_id, "auth.password_reset", "user", row.user_id);
  return c.json({ ok: true, message: "Password updated. Sign in with your new password." });
});

authRoutes.post("/change-password", requireAuth, async (c) => {
  const user = c.get("user");
  const parsed = z.object({ currentPassword: z.string().min(1).max(128), newPassword: passwordSchema })
    .safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const row = await c.env.DB.prepare("SELECT password_hash FROM users WHERE id = ?").bind(user.id).first<{ password_hash: string }>();
  if (!row || !(await verifyPassword(parsed.data.currentPassword, row.password_hash))) {
    return c.json({ error: "Your current password is incorrect.", fields: { currentPassword: "Incorrect password" } }, 400);
  }
  const hash = await hashPassword(parsed.data.newPassword);
  await c.env.DB.prepare("UPDATE users SET password_hash = ?, updated_at = ? WHERE id = ?").bind(hash, nowIso(), user.id).run();
  // Keep the session that made this request (cookie or Bearer) and revoke every
  // other device. Mobile rows are identified by access_token_hash, web rows by
  // token_hash, so both comparisons are needed.
  const cookieHash = await sha256Hex(getCookie(c, SESSION_COOKIE) ?? "");
  const bearerHash = await sha256Hex(bearerToken(c) ?? "");
  await c.env.DB.prepare(
    `DELETE FROM auth_sessions
      WHERE user_id = ? AND token_hash != ?
        AND (access_token_hash IS NULL OR access_token_hash != ?)`,
  ).bind(user.id, cookieHash, bearerHash).run();
  await writeAudit(c.env, user.id, "auth.password_changed", "user", user.id);
  return c.json({ ok: true, message: "Password changed. Other devices have been signed out." });
});
