import { Hono } from "hono";
import { z } from "zod";
import {
  type AppEnv, type AppContext, type AuthUser,
  bearerToken, cleanText, clientKey, daysFromNow, getAuthUser, isPro, nowIso,
  rateLimit, randomToken, sha256Hex, tooMany, verifyPassword, writeAudit,
} from "./lib";
import {
  authUserFromRow, badFields, createAccount, displayNameSchema, emailSchema,
  fieldErrors, passwordSchema, requireAuth,
} from "./auth";
import { GoogleAuthError, googleConfigured, verifyGoogleIdToken, type GoogleClaims } from "./google";

/**
 * Native token authentication.
 *
 * The web app uses an HTTP-only cookie. React Native has no reliable cookie jar
 * across app restarts, so the Android app uses:
 *
 *   access token   opaque, 15 minutes, sent as `Authorization: Bearer`
 *   refresh token  opaque, 30 days, rotated on every use
 *
 * Both are random 256-bit values; only their SHA-256 hashes are stored, so a
 * database read cannot be replayed as a login. Tokens live in auth_sessions next
 * to web sessions so a password reset or account deletion revokes everything.
 */
export const mobileRoutes = new Hono<AppEnv>();

export const MOBILE_ACCESS_MINUTES = 15;
export const MOBILE_REFRESH_DAYS = 30;

interface TokenBundle {
  accessToken: string;
  accessTokenExpiresAt: string;
  refreshToken: string;
  refreshTokenExpiresAt: string;
}

function accessExpiry(): Date {
  return new Date(Date.now() + MOBILE_ACCESS_MINUTES * 60_000);
}

async function issueSession(c: AppContext, userId: string): Promise<TokenBundle> {
  const accessToken = randomToken(32);
  const refreshToken = randomToken(32);
  const accessTokenExpiresAt = accessExpiry().toISOString();
  const refreshTokenExpiresAt = daysFromNow(MOBILE_REFRESH_DAYS).toISOString();
  const now = nowIso();

  await c.env.DB.prepare(
    `INSERT INTO auth_sessions
       (id, user_id, token_hash, expires_at, created_at, ip_hash, user_agent,
        kind, access_token_hash, access_expires_at, last_used_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, 'mobile', ?, ?, ?)`,
  ).bind(
    crypto.randomUUID(), userId, await sha256Hex(refreshToken), refreshTokenExpiresAt, now,
    await sha256Hex(clientKey(c, "ip")), cleanText(c.req.header("user-agent") ?? "", 180),
    await sha256Hex(accessToken), accessTokenExpiresAt, now,
  ).run();

  return { accessToken, accessTokenExpiresAt, refreshToken, refreshTokenExpiresAt };
}

function tokenResponse(user: AuthUser, premium: boolean, tokens: TokenBundle) {
  return { user, premium, tokenType: "Bearer", ...tokens };
}

async function accountRow(c: AppContext, email: string) {
  return c.env.DB.prepare(
    `SELECT u.id, u.email, u.password_hash, u.email_verified, u.is_suspended,
            p.display_name, p.role, p.onboarding_completed, p.leaderboard_visibility
       FROM users u JOIN profiles p ON p.id = u.id WHERE u.email = ?`,
  ).bind(email).first<{
    id: string; email: string; password_hash: string; email_verified: number; is_suspended: number;
    display_name: string; role: "user" | "admin"; onboarding_completed: number;
    leaderboard_visibility: "public" | "private";
  }>();
}

mobileRoutes.post("/auth/signup", async (c) => {
  const limited = await rateLimit(c.env.DB, clientKey(c, "signup"), 40, 3600);
  if (!limited.ok) return tooMany(c, limited.retryAfter);

  const parsed = z.object({
    email: emailSchema, password: passwordSchema, displayName: displayNameSchema,
  }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));

  const email = parsed.data.email;
  const displayName = cleanText(parsed.data.displayName, 40);
  const existing = await c.env.DB.prepare("SELECT id FROM users WHERE email = ?").bind(email).first();
  if (existing) {
    return c.json({ error: "An account with this email already exists. Try signing in instead.", code: "EMAIL_TAKEN" }, 409);
  }

  const { userId, verifyToken } = await createAccount(c, email, parsed.data.password, displayName);
  const tokens = await issueSession(c, userId);
  await writeAudit(c.env, userId, "auth.signup_mobile", "user", userId);

  const isDev = c.env.ENVIRONMENT === "development";
  return c.json({
    ...tokenResponse({
      id: userId, email, emailVerified: false, displayName, role: "user",
      onboardingCompleted: false, leaderboardVisibility: "public",
    }, false, tokens),
    ...(isDev ? {
      devVerificationToken: verifyToken,
      devNote: "Development mode: email delivery is not configured, so the verification token is shown here. It is never returned in production.",
    } : {}),
  }, 201);
});

mobileRoutes.post("/auth/login", async (c) => {
  const parsed = z.object({
    email: emailSchema,
    password: z.string().min(1, "Enter your password").max(128),
  }).safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return badFields(c, fieldErrors(parsed.error));
  const { email, password } = parsed.data;

  // Same counters as the web login, so switching clients cannot multiply attempts.
  const ipLimited = await rateLimit(c.env.DB, clientKey(c, "login-ip"), 25, 900);
  if (!ipLimited.ok) return tooMany(c, ipLimited.retryAfter);
  const accountLimited = await rateLimit(c.env.DB, `login-account:${await sha256Hex(email)}`, 10, 900);
  if (!accountLimited.ok) return tooMany(c, accountLimited.retryAfter);

  const row = await accountRow(c, email);
  if (!row || !(await verifyPassword(password, row.password_hash))) {
    return c.json({ error: "Incorrect email or password.", code: "INVALID_CREDENTIALS" }, 401);
  }
  if (row.is_suspended) return c.json({ error: "This account is suspended. Please contact support.", code: "SUSPENDED" }, 403);

  const tokens = await issueSession(c, row.id);
  await c.env.DB.prepare("UPDATE users SET last_login_at = ?, updated_at = ? WHERE id = ?")
    .bind(nowIso(), nowIso(), row.id).run();
  await writeAudit(c.env, row.id, "auth.login_mobile", "user", row.id);
  return c.json(tokenResponse(authUserFromRow(row), await isPro(c.env.DB, row.id), tokens));
});

mobileRoutes.post("/auth/refresh", async (c) => {
  const limited = await rateLimit(c.env.DB, clientKey(c, "refresh"), 120, 300);
  if (!limited.ok) return tooMany(c, limited.retryAfter);

  const parsed = z.object({ refreshToken: z.string().min(20).max(200) })
    .safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "Invalid refresh token.", code: "INVALID_REFRESH" }, 401);

  const hash = await sha256Hex(parsed.data.refreshToken);
  const row = await c.env.DB.prepare(
    `SELECT s.id, s.user_id, s.expires_at, u.is_suspended
       FROM auth_sessions s JOIN users u ON u.id = s.user_id
      WHERE s.token_hash = ? AND s.kind = 'mobile'`,
  ).bind(hash).first<{ id: string; user_id: string; expires_at: string; is_suspended: number }>();

  if (!row) {
    // Replay of an already-rotated refresh token. This is the signal that a token
    // was copied, so the whole device session is revoked rather than trusted.
    const replay = await c.env.DB.prepare(
      "SELECT id, user_id FROM auth_sessions WHERE previous_refresh_hash = ? AND kind = 'mobile'",
    ).bind(hash).first<{ id: string; user_id: string }>();
    if (replay) {
      await c.env.DB.prepare("DELETE FROM auth_sessions WHERE id = ?").bind(replay.id).run();
      await writeAudit(c.env, replay.user_id, "auth.mobile_refresh_replay", "session", replay.id);
    }
    return c.json({ error: "Your session has expired. Please sign in again.", code: "INVALID_REFRESH" }, 401);
  }

  if (new Date(row.expires_at).getTime() < Date.now() || row.is_suspended) {
    await c.env.DB.prepare("DELETE FROM auth_sessions WHERE id = ?").bind(row.id).run();
    return c.json({ error: "Your session has expired. Please sign in again.", code: "INVALID_REFRESH" }, 401);
  }

  const accessToken = randomToken(32);
  const refreshToken = randomToken(32);
  const accessTokenExpiresAt = accessExpiry().toISOString();
  const refreshTokenExpiresAt = daysFromNow(MOBILE_REFRESH_DAYS).toISOString();

  // Conditional on the old hash: two concurrent refreshes cannot both succeed.
  const updated = await c.env.DB.prepare(
    `UPDATE auth_sessions
        SET token_hash = ?, previous_refresh_hash = ?, access_token_hash = ?,
            access_expires_at = ?, expires_at = ?, last_used_at = ?
      WHERE id = ? AND token_hash = ?`,
  ).bind(
    await sha256Hex(refreshToken), hash, await sha256Hex(accessToken),
    accessTokenExpiresAt, refreshTokenExpiresAt, nowIso(), row.id, hash,
  ).run();

  if (updated.meta.changes !== 1) {
    return c.json({ error: "Your session has expired. Please sign in again.", code: "INVALID_REFRESH" }, 401);
  }

  const user = await c.env.DB.prepare(
    `SELECT u.id, u.email, u.email_verified, p.display_name, p.role,
            p.onboarding_completed, p.leaderboard_visibility
       FROM users u JOIN profiles p ON p.id = u.id WHERE u.id = ?`,
  ).bind(row.user_id).first<{
    id: string; email: string; email_verified: number; display_name: string;
    role: "user" | "admin"; onboarding_completed: number; leaderboard_visibility: "public" | "private";
  }>();
  if (!user) {
    await c.env.DB.prepare("DELETE FROM auth_sessions WHERE id = ?").bind(row.id).run();
    return c.json({ error: "Your session has expired. Please sign in again.", code: "INVALID_REFRESH" }, 401);
  }

  return c.json(tokenResponse(authUserFromRow(user), await isPro(c.env.DB, row.user_id), {
    accessToken, accessTokenExpiresAt, refreshToken, refreshTokenExpiresAt,
  }));
});

mobileRoutes.post("/auth/logout", async (c) => {
  const token = bearerToken(c);
  const user = await getAuthUser(c);
  if (token) {
    await c.env.DB.prepare("DELETE FROM auth_sessions WHERE access_token_hash = ? AND kind = 'mobile'")
      .bind(await sha256Hex(token)).run();
  }
  if (user) await writeAudit(c.env, user.id, "auth.logout_mobile", "user", user.id);
  return c.json({ ok: true });
});

mobileRoutes.get("/auth/session", requireAuth, async (c) => {
  const user = c.get("user");
  const row = await c.env.DB.prepare("SELECT google_sub FROM users WHERE id = ?")
    .bind(user.id).first<{ google_sub: string | null }>();
  return c.json({
    user,
    premium: await isPro(c.env.DB, user.id),
    googleLinked: Boolean(row?.google_sub),
  });
});

/* ------------------------------- Google sign-in ------------------------------ */

const googleTokenBody = z.object({ idToken: z.string().min(20).max(8_000) });

/**
 * One generic answer for every verification failure. The specific reason stays in
 * GoogleAuthError for the server and its tests, so a caller probing the endpoint
 * cannot tell a bad signature from a wrong audience.
 */
function googleTokenFailure(c: AppContext, error: unknown) {
  if (error instanceof GoogleAuthError) {
    if (error.code === "not_configured") {
      return c.json({ error: "Google sign-in is not configured on this server.", code: "GOOGLE_NOT_CONFIGURED" }, 503);
    }
    if (error.code === "expired") {
      return c.json({ error: "Your Google sign-in has expired. Please try again.", code: "INVALID_GOOGLE_TOKEN" }, 401);
    }
    return c.json({ error: "Google could not verify this sign-in. Please try again.", code: "INVALID_GOOGLE_TOKEN" }, 401);
  }
  // Never log the token itself, only the failure.
  console.error("Google token verification failed", error instanceof Error ? error.message : error);
  return c.json({ error: "Google sign-in is temporarily unavailable. Please try again.", code: "GOOGLE_VERIFICATION_FAILED" }, 502);
}

/** A display name derived from the verified Google profile, always schema-valid. */
function googleDisplayName(claims: GoogleClaims): string {
  const fromGoogle = cleanText(claims.name ?? "", 40).trim();
  if (fromGoogle.length >= 2) return fromGoogle;
  const localPart = claims.email.split("@")[0]
    .replace(/[^a-zA-Z0-9 ._-]/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 40);
  return localPart.length >= 2 ? localPart : "Arena member";
}

interface GoogleAccountRow {
  id: string; email: string; email_verified: number; is_suspended: number; google_sub: string | null;
  display_name: string; role: "user" | "admin"; onboarding_completed: number;
  leaderboard_visibility: "public" | "private";
}

async function accountRowByGoogleSub(c: AppContext, sub: string): Promise<GoogleAccountRow | null> {
  return c.env.DB.prepare(
    `SELECT u.id, u.email, u.email_verified, u.is_suspended, u.google_sub,
            p.display_name, p.role, p.onboarding_completed, p.leaderboard_visibility
       FROM users u JOIN profiles p ON p.id = u.id WHERE u.google_sub = ?`,
  ).bind(sub).first<GoogleAccountRow>();
}

async function signInGoogleAccount(c: AppContext, row: GoogleAccountRow) {
  const tokens = await issueSession(c, row.id);
  await c.env.DB.prepare("UPDATE users SET last_login_at = ?, updated_at = ? WHERE id = ?")
    .bind(nowIso(), nowIso(), row.id).run();
  return c.json(tokenResponse(authUserFromRow(row), await isPro(c.env.DB, row.id), tokens));
}

/**
 * "Continue with Google" for the Android app.
 *
 * The ID token is verified server-side first (signature, issuer, audience, expiry,
 * verified email); only then is an account looked up or created. A successful
 * Google sign-in issues the same rotating access/refresh pair as the password
 * flow, and subscription access still comes from D1 - signing in never grants Pro.
 */
mobileRoutes.post("/auth/google", async (c) => {
  const limited = await rateLimit(c.env.DB, clientKey(c, "google-login"), 30, 900);
  if (!limited.ok) return tooMany(c, limited.retryAfter);

  const parsed = googleTokenBody.safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "A Google ID token is required.", code: "MISSING_ID_TOKEN" }, 400);
  if (!googleConfigured(c.env)) {
    return c.json({ error: "Google sign-in is not configured on this server.", code: "GOOGLE_NOT_CONFIGURED" }, 503);
  }

  let claims: GoogleClaims;
  try {
    claims = await verifyGoogleIdToken(c.env, parsed.data.idToken);
  } catch (error) {
    return googleTokenFailure(c, error);
  }

  // 1) This Google account has signed in before: same users row, same account.
  const linked = await accountRowByGoogleSub(c, claims.sub);
  if (linked) {
    if (linked.is_suspended) return c.json({ error: "This account is suspended. Please contact support.", code: "SUSPENDED" }, 403);
    return signInGoogleAccount(c, linked);
  }

  // 2) The email is already on file.
  const existing = await c.env.DB.prepare(
    "SELECT id, email_verified, is_suspended, google_sub FROM users WHERE email = ?",
  ).bind(claims.email).first<{ id: string; email_verified: number; is_suspended: number; google_sub: string | null }>();

  if (existing) {
    if (existing.google_sub && existing.google_sub !== claims.sub) {
      return c.json({
        error: "That email is already connected to a different Google account.",
        code: "GOOGLE_ALREADY_LINKED",
      }, 409);
    }
    if (existing.is_suspended) return c.json({ error: "This account is suspended. Please contact support.", code: "SUSPENDED" }, 403);
    if (!existing.email_verified) {
      // The password account was never verified, so its email proves nothing.
      // Linking it automatically would hand pre-registered accounts to anyone who
      // controls the mailbox - the classic takeover path. Require a password sign-in
      // first, then an explicit link.
      return c.json({
        error: "An account with this email already exists. Sign in with your password once, then connect Google in Settings.",
        code: "ACCOUNT_EXISTS_LINK_REQUIRED",
      }, 409);
    }

    // The account's email was verified, so its owner controls the same mailbox Google
    // just vouched for. Linking is equivalent to a verified magic link.
    const linkedNow = await c.env.DB.prepare(
      "UPDATE users SET google_sub = ?, updated_at = ? WHERE id = ? AND google_sub IS NULL",
    ).bind(claims.sub, nowIso(), existing.id).run();
    if (linkedNow.meta.changes !== 1) {
      return c.json({ error: "This account changed while signing in. Please try again.", code: "ACCOUNT_LINK_CONFLICT" }, 409);
    }
    await writeAudit(c.env, existing.id, "auth.google_autolink", "user", existing.id, { googleSub: claims.sub });
    const row = await accountRowByGoogleSub(c, claims.sub);
    if (!row) return c.json({ error: "Google sign-in could not be completed. Please try again.", code: "ACCOUNT_LINK_FAILED" }, 500);
    return signInGoogleAccount(c, row);
  }

  // 3) New account. The password column stays NOT NULL for the existing schema, but
  // a random non-PBKDF2 sentinel makes password sign-in impossible: this account can
  // only be entered through Google (or a password reset, which the app already has).
  const userId = crypto.randomUUID();
  const now = nowIso();
  const displayName = googleDisplayName(claims);
  try {
    await c.env.DB.batch([
      c.env.DB.prepare(
        `INSERT INTO users (id, email, password_hash, email_verified, google_sub, created_at, updated_at)
         VALUES (?, ?, ?, 1, ?, ?, ?)`,
      ).bind(userId, claims.email, `google-oauth$${randomToken(32)}`, claims.sub, now, now),
      c.env.DB.prepare("INSERT INTO profiles (id, display_name, created_at, updated_at) VALUES (?, ?, ?, ?)")
        .bind(userId, displayName, now, now),
      c.env.DB.prepare("INSERT INTO subscriptions (id, user_id, plan_id, provider, status, created_at, updated_at) VALUES (?, ?, 'free', 'none', 'active', ?, ?)")
        .bind(crypto.randomUUID(), userId, now, now),
    ]);
  } catch {
    // A concurrent request won the race (unique google_sub index). Use its account.
    const raced = await accountRowByGoogleSub(c, claims.sub);
    if (raced) return signInGoogleAccount(c, raced);
    throw new Error("Google account creation failed");
  }

  const tokens = await issueSession(c, userId);
  await writeAudit(c.env, userId, "auth.signup_google", "user", userId, { googleSub: claims.sub });
  return c.json(tokenResponse({
    id: userId, email: claims.email, emailVerified: true, displayName, role: "user",
    onboardingCompleted: false, leaderboardVisibility: "public",
  }, await isPro(c.env.DB, userId), tokens), 201);
});

/**
 * Explicitly connect Google to the signed-in account (Settings -> Connected accounts).
 * Requires a password session, so only the account owner can attach an identity.
 */
mobileRoutes.post("/auth/google/link", requireAuth, async (c) => {
  const user = c.get("user");
  const parsed = googleTokenBody.safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) return c.json({ error: "A Google ID token is required.", code: "MISSING_ID_TOKEN" }, 400);
  if (!googleConfigured(c.env)) {
    return c.json({ error: "Google sign-in is not configured on this server.", code: "GOOGLE_NOT_CONFIGURED" }, 503);
  }

  let claims: GoogleClaims;
  try {
    claims = await verifyGoogleIdToken(c.env, parsed.data.idToken);
  } catch (error) {
    return googleTokenFailure(c, error);
  }

  const owner = await c.env.DB.prepare("SELECT id FROM users WHERE google_sub = ?")
    .bind(claims.sub).first<{ id: string }>();
  if (owner && owner.id !== user.id) {
    return c.json({
      error: "That Google account is already connected to a different Interview Arena account.",
      code: "GOOGLE_ALREADY_LINKED",
    }, 409);
  }

  const updated = await c.env.DB.prepare(
    "UPDATE users SET google_sub = ?, updated_at = ? WHERE id = ? AND (google_sub IS NULL OR google_sub = ?)",
  ).bind(claims.sub, nowIso(), user.id, claims.sub).run();
  if (updated.meta.changes !== 1) {
    return c.json({
      error: "This account is already connected to a different Google account.",
      code: "GOOGLE_ALREADY_LINKED",
    }, 409);
  }

  await writeAudit(c.env, user.id, "auth.google_link", "user", user.id, { googleSub: claims.sub, googleEmail: claims.email });
  return c.json({ ok: true, googleEmail: claims.email, message: "Google is now connected to this account." });
});
