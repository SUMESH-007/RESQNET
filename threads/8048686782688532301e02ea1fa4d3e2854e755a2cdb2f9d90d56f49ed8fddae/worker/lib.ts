import type { Context } from "hono";
import { getCookie } from "hono/cookie";
import { levelForXp, istDateKey } from "@shared/scoring";

export interface Env {
  DB: D1Database;
  ASSETS: Fetcher;
  ENVIRONMENT?: string;
  PAYMENTS_ENABLED?: string;
  /** Google Cloud service account JSON with Play Developer API access. */
  PLAY_SERVICE_ACCOUNT_JSON?: string;
  /** Android application id purchases must belong to. */
  PLAY_PACKAGE_NAME?: string;
  /** Local tests only; ignored when ENVIRONMENT is production. */
  PLAY_FAKE_VERIFIER?: string;
  /** Shared secret the Pub/Sub push subscription must present. */
  RTDN_SHARED_SECRET?: string;
  /**
   * Google OAuth *web* client id. It is the audience the Android app requests its
   * ID token for, and the only client id this Worker accepts as proof of identity.
   */
  GOOGLE_CLIENT_ID?: string;
  /** Optional Android OAuth client id, accepted as an additional token audience. */
  GOOGLE_ANDROID_CLIENT_ID?: string;
  /** Local tests only: point verification at a stub key set. Ignored in production. */
  GOOGLE_JWKS_URL?: string;
  /**
   * Development-only subscription bypass for allowlisted test accounts. Disabled
   * unless it is exactly "true", and it can only ever take effect when
   * ENVIRONMENT is also "development" — see devOpenAccessAllowed().
   */
  DEV_OPEN_ACCESS?: string;
  /**
   * Server-side allowlist for DEV_OPEN_ACCESS: comma-separated immutable user
   * ids and/or verified email addresses. Never sent to any client.
   */
  DEV_TEST_ACCOUNTS?: string;
}

export interface AuthUser {
  id: string;
  email: string;
  emailVerified: boolean;
  displayName: string;
  role: "user" | "admin";
  onboardingCompleted: boolean;
  leaderboardVisibility: "public" | "private";
}

export type AppEnv = { Bindings: Env; Variables: { user: AuthUser } };
export type AppContext = Context<AppEnv>;

export const SESSION_COOKIE = "ia_session";
export const SESSION_DAYS = 30;

/**
 * Cloudflare's production Workers runtime refuses any PBKDF2 call above 100,000
 * iterations, throwing `NotSupportedError: Pbkdf2 failed: iteration counts above
 * 100000 are not supported` from `deriveBits`. The rejection happens while hashing,
 * so a higher cost does not just weaken hashing - it aborts every signup and every
 * password login with a 500. 100,000 is the strongest PBKDF2-SHA256 cost this
 * platform accepts, so both constants must stay at or below this ceiling.
 */
export const PBKDF2_MAX_ITERATIONS = 100_000;
export const PBKDF2_ITERATIONS = 100_000;

export function nowIso(): string {
  return new Date().toISOString();
}

export function daysFromNow(days: number): Date {
  return new Date(Date.now() + days * 86_400_000);
}

export async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export function randomToken(bytes = 32): string {
  const data = crypto.getRandomValues(new Uint8Array(bytes));
  let binary = "";
  for (const b of data) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function b64ToBytes(b64: string): Uint8Array {
  const normalized = b64.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(b64.length / 4) * 4, "=");
  const binary = atob(normalized);
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}

function bytesToB64(bytes: Uint8Array): string {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export async function hashPassword(password: string): Promise<string> {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  // Clamped: asking the runtime for more than it supports throws instead of
  // hashing, which would turn every registration into a 500.
  const iterations = Math.min(PBKDF2_ITERATIONS, PBKDF2_MAX_ITERATIONS);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations, hash: "SHA-256" },
    key,
    256,
  );
  return `pbkdf2-sha256$${iterations}$${bytesToB64(salt)}$${bytesToB64(new Uint8Array(bits))}`;
}

export async function verifyPassword(password: string, stored: string): Promise<boolean> {
  try {
    const [scheme, iterationsRaw, saltRaw, hashRaw] = stored.split("$");
    if (scheme !== "pbkdf2-sha256") return false;
    const iterations = Number(iterationsRaw);
    if (!Number.isFinite(iterations) || iterations < 10_000) return false;
    // A stored cost above the runtime ceiling cannot be re-derived here (deriveBits
    // would throw), so it can never match: report a mismatch instead of escaping.
    if (iterations > PBKDF2_MAX_ITERATIONS) return false;
    const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
    const bits = new Uint8Array(await crypto.subtle.deriveBits(
      { name: "PBKDF2", salt: b64ToBytes(saltRaw), iterations, hash: "SHA-256" },
      key,
      256,
    ));
    const expected = b64ToBytes(hashRaw);
    if (bits.length !== expected.length) return false;
    let diff = 0;
    for (let i = 0; i < bits.length; i++) diff |= bits[i] ^ expected[i];
    return diff === 0;
  } catch {
    return false;
  }
}

/** Extracts a well-formed Bearer token. Returns null for any other Authorization form. */
export function bearerToken(c: AppContext): string | null {
  const header = c.req.header("authorization");
  if (!header) return null;
  const match = /^Bearer\s+([A-Za-z0-9_-]{20,200})$/i.exec(header.trim());
  return match ? match[1] : null;
}

async function getMobileAuthUser(c: AppContext, token: string): Promise<AuthUser | null> {
  const tokenHash = await sha256Hex(token);
  const row = await c.env.DB.prepare(
    `SELECT s.expires_at, s.access_expires_at, u.id, u.email, u.email_verified, u.is_suspended,
            p.display_name, p.role, p.onboarding_completed, p.leaderboard_visibility
       FROM auth_sessions s
       JOIN users u ON u.id = s.user_id
       JOIN profiles p ON p.id = u.id
      WHERE s.access_token_hash = ? AND s.kind = 'mobile'`,
  ).bind(tokenHash).first<{
    expires_at: string; access_expires_at: string | null; id: string; email: string;
    email_verified: number; is_suspended: number; display_name: string;
    role: "user" | "admin"; onboarding_completed: number;
    leaderboard_visibility: "public" | "private";
  }>();
  if (!row) return null;
  if (row.is_suspended || new Date(row.expires_at).getTime() < Date.now()) {
    await c.env.DB.prepare("DELETE FROM auth_sessions WHERE access_token_hash = ?").bind(tokenHash).run();
    return null;
  }
  // An expired access token is not an error worth deleting the session for: the
  // client still holds a valid refresh token and is expected to rotate it.
  if (!row.access_expires_at || new Date(row.access_expires_at).getTime() < Date.now()) return null;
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

export async function getAuthUser(c: AppContext): Promise<AuthUser | null> {
  // If the caller sent an Authorization header, authenticate with it only. Never
  // fall back to cookies: the CSRF origin check is skipped for token requests, so
  // a cookie fallback would reopen a cross-site request path.
  if (c.req.header("authorization")) {
    const token = bearerToken(c);
    return token ? getMobileAuthUser(c, token) : null;
  }

  const token = getCookie(c, SESSION_COOKIE);
  if (!token) return null;
  const tokenHash = await sha256Hex(token);
  const row = await c.env.DB.prepare(
    `SELECT s.expires_at, u.id, u.email, u.email_verified, u.is_suspended,
            p.display_name, p.role, p.onboarding_completed, p.leaderboard_visibility
       FROM auth_sessions s
       JOIN users u ON u.id = s.user_id
       JOIN profiles p ON p.id = u.id
      WHERE s.token_hash = ?`,
  ).bind(tokenHash).first<{
    expires_at: string; id: string; email: string; email_verified: number; is_suspended: number;
    display_name: string; role: "user" | "admin"; onboarding_completed: number;
    leaderboard_visibility: "public" | "private";
  }>();
  if (!row) return null;
  if (new Date(row.expires_at).getTime() < Date.now() || row.is_suspended) {
    // Clean up as we reject, so expired and suspended sessions cannot accumulate.
    await c.env.DB.prepare("DELETE FROM auth_sessions WHERE token_hash = ?").bind(tokenHash).run();
    return null;
  }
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

export function getConfigMap(db: D1Database): Promise<Record<string, string>> {
  return db.prepare("SELECT key, value FROM app_config").all<{ key: string; value: string }>()
    .then((res) => Object.fromEntries((res.results ?? []).map((r) => [r.key, r.value])));
}

export async function getConfigNumber(db: D1Database, key: string, fallback: number): Promise<number> {
  const row = await db.prepare("SELECT value FROM app_config WHERE key = ?").bind(key).first<{ value: string }>();
  const n = row ? Number(row.value) : NaN;
  return Number.isFinite(n) ? n : fallback;
}

export async function getConfigString(db: D1Database, key: string, fallback: string): Promise<string> {
  const row = await db.prepare("SELECT value FROM app_config WHERE key = ?").bind(key).first<{ value: string }>();
  const value = row?.value?.trim();
  return value ? value : fallback;
}

export async function getTotalXp(db: D1Database, userId: string): Promise<number> {
  const row = await db.prepare(
    "SELECT COALESCE(SUM(amount), 0) AS total FROM xp_ledger WHERE user_id = ? AND is_valid = 1",
  ).bind(userId).first<{ total: number }>();
  return Number(row?.total ?? 0);
}

export function isPaymentsEnabled(env: Env): boolean {
  return env.PAYMENTS_ENABLED === "true";
}

/**
 * Development-only escape hatch so a test account can exercise the whole app
 * without a Play purchase. It fails closed on every axis:
 *
 * - the flag must be explicitly "true" (absent, "false" or "1" all deny),
 * - ENVIRONMENT must be "development", so a production deployment denies access
 *   even if the flag is mistakenly left enabled,
 * - an authenticated session must already have been verified server-side — no
 *   header, query parameter or client-supplied id is ever consulted, and
 * - the account must appear in the server-side DEV_TEST_ACCOUNTS allowlist,
 *   matched by immutable user id, or by an email that this authenticated account
 *   has actually verified.
 *
 * It is consulted only after the real subscription lookup fails, so genuine
 * premium entitlements and Play verification logic are untouched.
 */
export function devOpenAccessAllowed(env: Env, user: AuthUser | null | undefined): boolean {
  if (env.DEV_OPEN_ACCESS !== "true") return false;
  if (env.ENVIRONMENT !== "development") return false;
  if (!user) return false;
  const entries = (env.DEV_TEST_ACCOUNTS ?? "")
    .split(",")
    .map((entry) => entry.trim().toLowerCase())
    .filter(Boolean);
  if (entries.length === 0) return false;
  if (entries.includes(user.id.trim().toLowerCase())) return true;
  const email = user.email.trim().toLowerCase();
  return email.length > 0 && entries.includes(email) && user.emailVerified;
}

/**
 * The single definition of premium access used by every endpoint.
 *
 * "cancelled" keeps access until the paid period ends (Google Play semantics: the
 * subscription is cancelled but not expired), while pending, on-hold, paused and
 * expired states never grant access. The server clock decides, so a client cannot
 * extend its own entitlement.
 */
export function isProSubscription(row: { plan_id: string; status: string; current_period_end: string | null } | null): boolean {
  if (!row) return false;
  if (row.plan_id !== "pro") return false;
  if (!["active", "past_due", "cancelled"].includes(row.status)) return false;
  if (!row.current_period_end) return row.status === "active" || row.status === "past_due";
  const ends = new Date(row.current_period_end).getTime();
  if (Number.isNaN(ends)) return false;
  return ends > Date.now();
}

export async function getSubscription(db: D1Database, userId: string) {
  return db.prepare(
    `SELECT s.plan_id, s.status, s.provider, s.product_id, s.current_period_start, s.current_period_end,
            s.auto_renewing, s.cancel_at_period_end, s.last_verified_at, p.name, p.price_inr
       FROM subscriptions s JOIN plans p ON p.id = s.plan_id
      WHERE s.user_id = ? AND s.plan_id = 'pro'
      ORDER BY s.updated_at DESC LIMIT 1`,
  ).bind(userId).first<{
    plan_id: string; status: string; provider: string; product_id: string | null;
    current_period_start: string | null; current_period_end: string | null;
    auto_renewing: number; cancel_at_period_end: number; last_verified_at: string | null;
    name: string; price_inr: number;
  }>();
}

export async function isPro(db: D1Database, userId: string): Promise<boolean> {
  return isProSubscription(await getSubscription(db, userId));
}

export async function writeAudit(
  env: Env,
  actorId: string | null,
  action: string,
  entityType: string | null = null,
  entityId: string | null = null,
  metadata: Record<string, unknown> | null = null,
): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO audit_logs (id, actor_id, action, entity_type, entity_id, metadata, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
  ).bind(crypto.randomUUID(), actorId, action, entityType, entityId, metadata ? JSON.stringify(metadata) : null, nowIso()).run();
}

export function clientKey(c: AppContext, scope: string): string {
  const ip = c.req.header("cf-connecting-ip") ?? c.req.header("x-forwarded-for")?.split(",")[0]?.trim() ?? "local";
  return `${scope}:${ip}`;
}

/** Fixed-window rate limit backed by D1. Returns ok=false when the limit is exceeded. */
export async function rateLimit(
  db: D1Database,
  key: string,
  limit: number,
  windowSeconds: number,
): Promise<{ ok: boolean; retryAfter: number }> {
  const nowSec = Math.floor(Date.now() / 1000);
  const row = await db.prepare("SELECT count, window_start FROM rate_limits WHERE key = ?").bind(key).first<{
    count: number; window_start: number;
  }>();
  if (!row || nowSec - row.window_start >= windowSeconds) {
    await db.prepare(
      "INSERT INTO rate_limits (key, count, window_start) VALUES (?, 1, ?) ON CONFLICT(key) DO UPDATE SET count = 1, window_start = excluded.window_start",
    ).bind(key, nowSec).run();
    return { ok: true, retryAfter: 0 };
  }
  if (row.count >= limit) {
    return { ok: false, retryAfter: Math.max(1, windowSeconds - (nowSec - row.window_start)) };
  }
  await db.prepare("UPDATE rate_limits SET count = count + 1 WHERE key = ?").bind(key).run();
  return { ok: true, retryAfter: 0 };
}

export function tooMany(c: AppContext, retryAfter: number) {
  c.header("Retry-After", String(retryAfter));
  return c.json({ error: "Too many attempts. Please wait a moment and try again.", code: "RATE_LIMITED" }, 429);
}

export function cleanText(value: string, max: number): string {
  return value.replace(/\u0000/g, "").trim().slice(0, max);
}

export function parseJsonArray<T>(raw: string | null | undefined, fallback: T[]): T[] {
  if (!raw) return fallback;
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed as T[] : fallback;
  } catch {
    return fallback;
  }
}

export function istDateFromTimestamp(ts: string): string {
  return istDateKey(new Date(ts));
}

export function levelInfo(totalXp: number) {
  return { level: levelForXp(totalXp), totalXp };
}
