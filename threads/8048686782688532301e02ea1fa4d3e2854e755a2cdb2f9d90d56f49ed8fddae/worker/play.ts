/**
 * Google Play subscription verification.
 *
 * The Android app never decides whether a user is Pro: it sends the Play purchase
 * token here, this module asks the Google Play Developer API for the subscription
 * state, and only then is the D1 entitlement written.
 *
 * Credentials come from the Worker secret PLAY_SERVICE_ACCOUNT_JSON (a Google Cloud
 * service account that has been granted access in Play Console). Nothing is hard
 * coded, and when the secret is absent verification fails closed.
 *
 * PLAY_FAKE_VERIFIER=true exists for local tests only. It is ignored whenever
 * ENVIRONMENT is "production", so a deployed Worker can never accept a made-up
 * purchase.
 */
import type { Env } from "./lib";

const SCOPE = "https://www.googleapis.com/auth/androidpublisher";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const API_ROOT = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications";

export type PlaySubscriptionStatus =
  | "active"
  | "grace"
  | "pending"
  | "on_hold"
  | "paused"
  | "cancelled"
  | "expired"
  | "unknown";

export interface PlaySubscription {
  productId: string;
  status: PlaySubscriptionStatus;
  /** ISO timestamp of the end of the paid period, when Google reports one. */
  expiryTime: string | null;
  startTime: string | null;
  autoRenewing: boolean;
  orderId: string | null;
  acknowledged: boolean;
  /** Base-plan offer id Google reports for the current period (intro offers). */
  offerId: string | null;
  /** True while the subscription is entitled to premium features. */
  entitled: boolean;
  source: "google_play" | "fake_verifier";
  raw: unknown;
}

interface ServiceAccount {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

export function playConfigured(env: Env): boolean {
  return Boolean(env.PLAY_SERVICE_ACCOUNT_JSON?.trim());
}

export function fakeVerifierEnabled(env: Env): boolean {
  return env.PLAY_FAKE_VERIFIER === "true" && env.ENVIRONMENT !== "production";
}

export function playPackageName(env: Env, fallback = "com.interviewarena.app"): string {
  return env.PLAY_PACKAGE_NAME?.trim() || fallback;
}

function base64ToBytes(b64: string): Uint8Array {
  const normalized = b64.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(b64.length / 4) * 4, "=");
  const binary = atob(normalized);
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}

function bytesToBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToPkcs8(pem: string): Uint8Array {
  const body = pem
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\s+/g, "");
  return base64ToBytes(body);
}

function parseServiceAccount(env: Env): ServiceAccount {
  const raw = env.PLAY_SERVICE_ACCOUNT_JSON?.trim();
  if (!raw) throw new Error("PLAY_SERVICE_ACCOUNT_JSON is not configured");
  let parsed: ServiceAccount;
  try {
    parsed = JSON.parse(raw) as ServiceAccount;
  } catch {
    throw new Error("PLAY_SERVICE_ACCOUNT_JSON is not valid JSON");
  }
  if (!parsed.client_email || !parsed.private_key) {
    throw new Error("PLAY_SERVICE_ACCOUNT_JSON is missing client_email or private_key");
  }
  return parsed;
}

let cachedToken: { value: string; expiresAt: number } | null = null;

async function accessToken(env: Env): Promise<string> {
  if (cachedToken && cachedToken.expiresAt > Date.now() + 30_000) return cachedToken.value;
  const account = parseServiceAccount(env);
  const issuedAt = Math.floor(Date.now() / 1000);
  const header = bytesToBase64Url(new TextEncoder().encode(JSON.stringify({ alg: "RS256", typ: "JWT" })));
  const claims = bytesToBase64Url(new TextEncoder().encode(JSON.stringify({
    iss: account.client_email,
    scope: SCOPE,
    aud: account.token_uri || TOKEN_URL,
    iat: issuedAt,
    exp: issuedAt + 3600,
  })));
  const signingInput = `${header}.${claims}`;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToPkcs8(account.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(signingInput),
  );
  const assertion = `${signingInput}.${bytesToBase64Url(new Uint8Array(signature))}`;

  const response = await fetch(account.token_uri || TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!response.ok) {
    throw new Error(`Google token exchange failed (${response.status})`);
  }
  const payload = await response.json() as { access_token?: string; expires_in?: number };
  if (!payload.access_token) throw new Error("Google token exchange returned no access token");
  cachedToken = {
    value: payload.access_token,
    expiresAt: Date.now() + Math.max(60, Number(payload.expires_in ?? 3600) - 60) * 1000,
  };
  return cachedToken.value;
}

function mapState(state: string | undefined): PlaySubscriptionStatus {
  switch (state) {
    case "SUBSCRIPTION_STATE_ACTIVE": return "active";
    case "SUBSCRIPTION_STATE_IN_GRACE_PERIOD": return "grace";
    case "SUBSCRIPTION_STATE_PENDING": return "pending";
    case "SUBSCRIPTION_STATE_ON_HOLD": return "on_hold";
    case "SUBSCRIPTION_STATE_PAUSED": return "paused";
    case "SUBSCRIPTION_STATE_CANCELED":
    case "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED": return "cancelled";
    case "SUBSCRIPTION_STATE_EXPIRED": return "expired";
    default: return "unknown";
  }
}

interface SubscriptionsV2Response {
  subscriptionState?: string;
  startTime?: string;
  latestOrderId?: string;
  acknowledgementState?: string;
  lineItems?: Array<{
    productId?: string;
    expiryTime?: string;
    offerDetails?: { basePlanId?: string; offerId?: string };
    autoRenewingPlan?: { autoRenewEnabled?: boolean };
  }>;
}

/** Subscriptions that Google still bills and that grant premium access. */
export function isEntitledStatus(status: PlaySubscriptionStatus): boolean {
  return status === "active" || status === "grace";
}

function normalise(
  response: SubscriptionsV2Response,
  requestedProductId: string,
  productIds: string[],
  source: PlaySubscription["source"],
): PlaySubscription {
  const status = mapState(response.subscriptionState);
  const lineItem = (response.lineItems ?? []).find((item) => item.productId === requestedProductId)
    ?? response.lineItems?.[0];
  const productId = lineItem?.productId ?? requestedProductId;
  if (productIds.length && !productIds.includes(productId)) {
    throw new PlayVerificationError("This purchase is for a product that is not sold in this app.", "PRODUCT_MISMATCH");
  }
  const autoRenewing = Boolean(lineItem?.autoRenewingPlan?.autoRenewEnabled);
  return {
    productId,
    status,
    expiryTime: lineItem?.expiryTime ?? null,
    startTime: response.startTime ?? null,
    autoRenewing,
    orderId: response.latestOrderId ?? null,
    acknowledged: response.acknowledgementState === "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
    offerId: lineItem?.offerDetails?.offerId ?? null,
    entitled: isEntitledStatus(status),
    source,
    raw: response,
  };
}

export class PlayVerificationError extends Error {
  code: string;
  constructor(message: string, code: string) {
    super(message);
    this.name = "PlayVerificationError";
    this.code = code;
  }
}

/**
 * Deterministic fake state for local tests. Token prefixes select the scenario:
 * fake-active-monthly, fake-active-yearly, fake-grace, fake-pending, fake-expired,
 * fake-cancelled, fake-on-hold, fake-paused. Unknown tokens are rejected.
 */
function fakeVerify(productId: string, purchaseToken: string): PlaySubscription {
  // An optional suffix keeps each test purchase unique (tokens are unique in D1).
  const match = /^fake-(active|grace|pending|expired|cancelled|on-hold|paused)-(monthly|yearly)(?:-[a-z0-9]+)?$/.exec(purchaseToken);
  if (!match) throw new PlayVerificationError("Unknown test purchase token.", "INVALID_PURCHASE");
  const statusMap: Record<string, PlaySubscriptionStatus> = {
    active: "active", grace: "grace", pending: "pending", expired: "expired",
    cancelled: "cancelled", "on-hold": "on_hold", paused: "paused",
  };
  const status = statusMap[match[1]];
  const monthly = match[2] === "monthly";
  const day = 86_400_000;
  const periodMs = monthly ? 30 * day : 365 * day;
  const entitled = isEntitledStatus(status);
  // Deterministic within a UTC day, so verifying the same token twice returns the
  // same period — exactly like Google, whose expiry does not drift per request.
  const now = new Date();
  const midnight = Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate());
  const expiry = midnight + (entitled ? periodMs : -day);
  return {
    productId,
    status,
    expiryTime: new Date(expiry).toISOString(),
    startTime: new Date(expiry - periodMs).toISOString(),
    autoRenewing: entitled,
    orderId: `GPA.fake-${match[1]}-${match[2]}`,
    acknowledged: true,
    offerId: null,
    entitled,
    source: "fake_verifier",
    raw: { fake: true, scenario: purchaseToken },
  };
}

/**
 * Verifies a purchase token with Google. Throws PlayVerificationError with a stable
 * code for anything the caller must tell the user about, and plain errors for
 * outages so the route can answer 502 instead of "invalid purchase".
 */
export async function verifyPlaySubscription(
  env: Env,
  input: { productId: string; purchaseToken: string; productIds?: string[] },
): Promise<PlaySubscription> {
  const token = input.purchaseToken?.trim();
  if (!token) throw new PlayVerificationError("A purchase token is required.", "MISSING_TOKEN");
  const productIds = input.productIds ?? [];
  if (fakeVerifierEnabled(env)) return fakeVerify(input.productId, token);
  if (!playConfigured(env)) {
    throw new PlayVerificationError(
      "Google Play verification is not configured on this deployment yet, so no purchase can be accepted.",
      "VERIFICATION_NOT_CONFIGURED",
    );
  }

  const tokenPair = await accessToken(env);
  const packageName = playPackageName(env);
  const url = `${API_ROOT}/${encodeURIComponent(packageName)}/purchases/subscriptionsv2/tokens/${encodeURIComponent(token)}`;
  const response = await fetch(url, { headers: { Authorization: `Bearer ${tokenPair}`, Accept: "application/json" } });
  if (response.status === 400 || response.status === 404 || response.status === 410) {
    throw new PlayVerificationError("Google Play does not recognise this purchase.", "PURCHASE_NOT_FOUND");
  }
  if (response.status === 401 || response.status === 403) {
    throw new PlayVerificationError(
      "The server is not authorised to read Google Play purchases for this app.",
      "PLAY_NOT_AUTHORISED",
    );
  }
  if (!response.ok) {
    throw new Error(`Google Play verification failed (${response.status})`);
  }
  const body = await response.json() as SubscriptionsV2Response;
  return normalise(body, input.productId, productIds, "google_play");
}
