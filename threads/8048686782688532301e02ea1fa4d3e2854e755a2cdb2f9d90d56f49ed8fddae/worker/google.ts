/**
 * Google ID-token verification for "Continue with Google".
 *
 * The Android app signs in with the native Google Sign-In SDK and posts the
 * resulting ID token to POST /api/mobile/auth/google. Nothing the client sends is
 * trusted: this module re-checks the token against Google's published signing
 * keys (RS256), then validates issuer, audience, expiry and the identity claims
 * before the route creates, links or signs in an account.
 *
 * The key set is cached per isolate and parsed by `kid`, so normal traffic costs
 * no outbound fetch. An unknown `kid` triggers a single refetch, which is what a
 * Google key rotation looks like.
 */
import type { Env } from "./lib";

const GOOGLE_JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
/** Google issues both spellings; both are the same issuer. */
const GOOGLE_ISSUERS = new Set(["accounts.google.com", "https://accounts.google.com"]);
/** Clock skew tolerated between Google and Cloudflare for exp/iat. */
const CLOCK_SKEW_MS = 60_000;
const MAX_TOKEN_LENGTH = 8_000;
const DEFAULT_CACHE_MS = 3_600_000;
const MIN_CACHE_MS = 60_000;

export interface GoogleClaims {
  /** Stable Google account id. The only value used to identify a returning user. */
  sub: string;
  email: string;
  emailVerified: true;
  name: string | null;
  picture: string | null;
  aud: string;
  iss: string;
  exp: number;
  iat: number;
}

/**
 * Verification failure with a machine-readable reason. The reason is for the
 * server and its tests; routes answer clients with one generic INVALID_GOOGLE_TOKEN
 * so a probe cannot learn which check failed.
 */
export class GoogleAuthError extends Error {
  code: string;
  constructor(code: string, message: string) {
    super(message);
    this.name = "GoogleAuthError";
    this.code = code;
  }
}

interface Jwk {
  kid?: string;
  kty?: string;
  alg?: string;
  use?: string;
  n?: string;
  e?: string;
}

interface JwkSet {
  keys?: Jwk[];
}

let keyCache: { keys: Map<string, CryptoKey>; expiresAt: number } | null = null;
let inFlightFetch: Promise<Map<string, CryptoKey>> | null = null;
/**
 * An unknown `kid` must not turn this endpoint into an outbound-fetch amplifier:
 * forged tokens can name any key id they like, so forced refreshes are rate limited.
 */
let lastForcedRefreshAt = 0;
const FORCED_REFRESH_COOLDOWN_MS = 30_000;

/** True when the deployment has an audience configured for Google ID tokens. */
export function googleConfigured(env: Env): boolean {
  return Boolean(env.GOOGLE_CLIENT_ID?.trim());
}

/** Audiences a Google token may be issued for: the web client (always) plus Android. */
function allowedAudiences(env: Env): string[] {
  return [env.GOOGLE_CLIENT_ID, env.GOOGLE_ANDROID_CLIENT_ID]
    .map((value) => value?.trim() ?? "")
    .filter(Boolean);
}

/**
 * Google's JWKS, unless a local test points GOOGLE_JWKS_URL at a stub. The override
 * is ignored in production so a misconfigured secret can never weaken verification.
 */
function jwksUrl(env: Env): string {
  const override = env.GOOGLE_JWKS_URL?.trim();
  if (env.ENVIRONMENT !== "production" && override) return override;
  return GOOGLE_JWKS_URL;
}

function base64UrlBytes(value: string): Uint8Array {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(value.length / 4) * 4, "=");
  const binary = atob(normalized);
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}

function decodeJsonSegment(segment: string, label: string): Record<string, unknown> {
  let parsed: unknown;
  try {
    parsed = JSON.parse(new TextDecoder().decode(base64UrlBytes(segment)));
  } catch {
    throw new GoogleAuthError("malformed", `Google ID token ${label} is not valid base64url JSON.`);
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new GoogleAuthError("malformed", `Google ID token ${label} is not a JSON object.`);
  }
  return parsed as Record<string, unknown>;
}

function cacheTtlMs(header: string | null): number {
  const match = /max-age=(\d+)/i.exec(header ?? "");
  const seconds = match ? Number(match[1]) : DEFAULT_CACHE_MS / 1000;
  return Math.min(Math.max(seconds * 1000, MIN_CACHE_MS), 12 * 3_600_000);
}

async function fetchKeys(env: Env): Promise<Map<string, CryptoKey>> {
  let response: Response;
  try {
    response = await fetch(jwksUrl(env), { headers: { accept: "application/json" } });
  } catch {
    throw new GoogleAuthError("jwks_unreachable", "Could not reach Google's signing keys.");
  }
  if (!response.ok) {
    throw new GoogleAuthError("jwks_unavailable", `Google's signing keys answered ${response.status}.`);
  }

  const body = (await response.json().catch(() => null)) as JwkSet | null;
  const keys = new Map<string, CryptoKey>();
  for (const jwk of body?.keys ?? []) {
    if (jwk.kty !== "RSA" || !jwk.kid || !jwk.n || !jwk.e) continue;
    if (jwk.use && jwk.use !== "sig") continue;
    if (jwk.alg && jwk.alg !== "RS256") continue;
    const key = await crypto.subtle.importKey(
      "jwk",
      { kty: "RSA", n: jwk.n, e: jwk.e, alg: "RS256", ext: true },
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["verify"],
    );
    keys.set(jwk.kid, key);
  }
  if (keys.size === 0) throw new GoogleAuthError("jwks_empty", "Google's key set contained no usable RSA keys.");

  keyCache = { keys, expiresAt: Date.now() + cacheTtlMs(response.headers.get("cache-control")) };
  return keys;
}

async function signingKeys(env: Env, options: { force?: boolean } = {}): Promise<Map<string, CryptoKey>> {
  if (!options.force && keyCache && keyCache.expiresAt > Date.now()) return keyCache.keys;
  if (!inFlightFetch) {
    inFlightFetch = fetchKeys(env).finally(() => { inFlightFetch = null; });
  }
  return inFlightFetch;
}

function asString(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

function asNumber(value: unknown): number {
  return typeof value === "number" && Number.isFinite(value) ? value : Number.NaN;
}

/**
 * Verifies a Google-issued ID token and returns its identity claims.
 *
 * Throws GoogleAuthError for every failure mode: bad structure, unsupported
 * algorithm, an unknown or forged signature, a wrong issuer/audience, an expired
 * token, or an unverified email. `now` is injectable for tests.
 */
export async function verifyGoogleIdToken(env: Env, idToken: string, now = Date.now()): Promise<GoogleClaims> {
  if (!googleConfigured(env)) {
    throw new GoogleAuthError("not_configured", "Google sign-in is not configured on this server.");
  }
  if (typeof idToken !== "string" || idToken.length === 0 || idToken.length > MAX_TOKEN_LENGTH) {
    throw new GoogleAuthError("malformed", "The Google ID token is missing or too large.");
  }

  const parts = idToken.split(".");
  if (parts.length !== 3) throw new GoogleAuthError("malformed", "The Google ID token is not a signed JWT.");

  const header = decodeJsonSegment(parts[0], "header");
  // Only RS256 is accepted. This is what stops the classic "alg: none" / HS256
  // confusion attacks where the key set is used as an HMAC secret.
  if (header.alg !== "RS256") throw new GoogleAuthError("unsupported_alg", "The token is not signed with RS256.");
  const kid = asString(header.kid);
  if (!kid) throw new GoogleAuthError("missing_kid", "The token header has no key id.");

  const signature = base64UrlBytes(parts[2]);
  const signedBytes = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);

  let key = (await signingKeys(env)).get(kid);
  if (!key && now - lastForcedRefreshAt > FORCED_REFRESH_COOLDOWN_MS) {
    lastForcedRefreshAt = now;
    key = (await signingKeys(env, { force: true })).get(kid);
  }
  if (!key) throw new GoogleAuthError("unknown_key", "The token was signed with a key Google does not publish.");

  const signatureValid = await crypto.subtle.verify(
    { name: "RSASSA-PKCS1-v1_5" },
    key,
    signature,
    signedBytes,
  );
  if (!signatureValid) throw new GoogleAuthError("bad_signature", "The token signature did not verify.");

  const claims = decodeJsonSegment(parts[1], "payload");

  const issuer = asString(claims.iss);
  if (!GOOGLE_ISSUERS.has(issuer)) throw new GoogleAuthError("bad_issuer", "The token was not issued by Google.");

  const expected = allowedAudiences(env);
  const audiences = (Array.isArray(claims.aud) ? claims.aud : [claims.aud]).map(asString).filter(Boolean);
  if (expected.length === 0 || !audiences.some((aud) => expected.includes(aud))) {
    throw new GoogleAuthError("bad_audience", "The token was issued for a different application.");
  }
  // azp names the party the token was actually issued to; it must be one of ours.
  const authorizedParty = asString(claims.azp);
  if (authorizedParty && !expected.includes(authorizedParty)) {
    throw new GoogleAuthError("bad_audience", "The token's authorized party is not this application.");
  }

  const exp = asNumber(claims.exp);
  const iat = asNumber(claims.iat);
  if (Number.isNaN(exp)) throw new GoogleAuthError("missing_exp", "The token has no expiry.");
  if (exp * 1000 + CLOCK_SKEW_MS < now) throw new GoogleAuthError("expired", "The Google session has expired.");
  if (!Number.isNaN(iat) && iat * 1000 - CLOCK_SKEW_MS > now) {
    throw new GoogleAuthError("bad_iat", "The token was issued in the future.");
  }

  const sub = asString(claims.sub);
  const email = asString(claims.email).toLowerCase();
  if (!sub || sub.length > 255) throw new GoogleAuthError("missing_sub", "The token has no Google account id.");
  if (!email || !email.includes("@")) throw new GoogleAuthError("missing_email", "The token has no email address.");

  const emailVerified = claims.email_verified === true || claims.email_verified === "true";
  if (!emailVerified) {
    throw new GoogleAuthError("email_unverified", "Google has not verified this email address.");
  }

  return {
    sub,
    email,
    emailVerified: true,
    name: asString(claims.name) || null,
    picture: asString(claims.picture) || null,
    aud: audiences[0] ?? "",
    iss: issuer,
    exp,
    iat: Number.isNaN(iat) ? now / 1000 : iat,
  };
}
