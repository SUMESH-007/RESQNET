/**
 * Subscription billing: Google Play only.
 *
 * Flow (nothing here trusts the client):
 *   1. the Android app finishes a Play Billing purchase and POSTs the purchase
 *      token to /api/billing/verify;
 *   2. the Worker asks the Google Play Developer API what that token actually is
 *      (worker/play.ts), including expiry, renewal state and the product id;
 *   3. only a verified, entitled token writes the D1 entitlement;
 *   4. renewals, holds, cancellations and expiries arrive as Real-time Developer
 *      Notifications on /api/billing/rtdn and are re-verified the same way.
 *
 * The client never sends a price, a plan or a "premium" flag that is believed.
 */
import { Hono } from "hono";
import { z } from "zod";
import {
  type AppContext, type AppEnv, type Env, getConfigNumber, getConfigString, getSubscription,
  isProSubscription, nowIso, sha256Hex, writeAudit,
} from "./lib";
import { requireAuth } from "./auth";
import {
  PlayVerificationError, fakeVerifierEnabled, playConfigured, playPackageName,
  verifyPlaySubscription, type PlaySubscription,
} from "./play";

export const billingRoutes = new Hono<AppEnv>();

const DEFAULT_MONTHLY_PRODUCT = "interview_arena_monthly";
const DEFAULT_YEARLY_PRODUCT = "interview_arena_yearly";

export interface ProductConfig {
  monthly: string;
  yearly: string;
  packageName: string;
}

export async function loadProducts(c: AppContext): Promise<ProductConfig> {
  return {
    monthly: await getConfigString(c.env.DB, "play.monthly_product_id", DEFAULT_MONTHLY_PRODUCT),
    yearly: await getConfigString(c.env.DB, "play.yearly_product_id", DEFAULT_YEARLY_PRODUCT),
    packageName: await getConfigString(c.env.DB, "play.package_name", playPackageName(c.env)),
  };
}

function entitlementPayload(sub: Awaited<ReturnType<typeof getSubscription>>) {
  return {
    premium: isProSubscription(sub),
    plan: sub?.plan_id ?? "free",
    status: sub?.status ?? "inactive",
    productId: sub?.product_id ?? null,
    currentPeriodEnd: sub?.current_period_end ?? null,
    autoRenewing: Boolean(sub?.auto_renewing),
    cancelAtPeriodEnd: Boolean(sub?.cancel_at_period_end),
    lastVerifiedAt: sub?.last_verified_at ?? null,
  };
}

/** Play states map onto the four statuses the rest of the app understands. */
function statusForPlay(subscription: PlaySubscription): "active" | "past_due" | "pending" | "cancelled" | "expired" | "inactive" {
  switch (subscription.status) {
    case "active": return "active";
    case "grace": return "past_due";
    case "pending": return "pending";
    case "cancelled": return "cancelled";
    case "expired": return "expired";
    default: return "inactive";
  }
}

/** Constant-time comparison for the RTDN shared secret. */
async function secretMatches(expected: string, provided: string): Promise<boolean> {
  const a = await sha256Hex(expected);
  const b = await sha256Hex(provided);
  let diff = a.length === b.length ? 0 : 1;
  for (let i = 0; i < Math.min(a.length, b.length); i += 1) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

/**
 * Writes the verified Google state to D1. Idempotent: the same token and period
 * produce the same row, so duplicate callbacks cannot create a second entitlement
 * or extend the period twice.
 */
export async function applyVerifiedPurchase(
  env: Env,
  userId: string,
  verified: PlaySubscription,
  tokenHash: string,
  tokenTail: string,
): Promise<void> {
  const now = nowIso();
  const status = statusForPlay(verified);
  const periodEnd = verified.expiryTime;
  // A cancelled subscription keeps access until Google's period end; Play tells us
  // which state it is in, so record both facts.
  const autoRenewing = verified.autoRenewing ? 1 : 0;
  const cancelAtPeriodEnd = !verified.autoRenewing && status === "cancelled" ? 1 : 0;
  const introApplied = verified.offerId ? 1 : 0;

  await env.DB.prepare(
    `INSERT INTO subscriptions (
       id, user_id, plan_id, provider, provider_subscription_id, status, current_period_start,
       current_period_end, created_at, updated_at, product_id, purchase_token_hash,
       purchase_token_tail, order_id, platform, auto_renewing, cancel_at_period_end,
       intro_offer_applied, last_verified_at
     ) VALUES (?, ?, 'pro', 'google_play', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'android', ?, ?, ?, ?)
     ON CONFLICT(user_id, plan_id) DO UPDATE SET
       provider = excluded.provider,
       provider_subscription_id = excluded.provider_subscription_id,
       status = excluded.status,
       current_period_start = COALESCE(excluded.current_period_start, subscriptions.current_period_start),
       current_period_end = excluded.current_period_end,
       updated_at = excluded.updated_at,
       product_id = excluded.product_id,
       purchase_token_hash = excluded.purchase_token_hash,
       purchase_token_tail = excluded.purchase_token_tail,
       order_id = excluded.order_id,
       platform = excluded.platform,
       auto_renewing = excluded.auto_renewing,
       cancel_at_period_end = excluded.cancel_at_period_end,
       intro_offer_applied = MAX(subscriptions.intro_offer_applied, excluded.intro_offer_applied),
       last_verified_at = excluded.last_verified_at`,
  ).bind(
    crypto.randomUUID(), userId, verified.orderId, status, verified.startTime, periodEnd,
    now, now, verified.productId, tokenHash, tokenTail, verified.orderId,
    autoRenewing, cancelAtPeriodEnd, introApplied, now,
  ).run();
}

/** Verifies a token and refuses to let one Play purchase back two accounts. */
async function verifyAndApply(
  c: AppContext,
  userId: string,
  productId: string,
  purchaseToken: string,
) {
  const products = await loadProducts(c);
  const allowed = [products.monthly, products.yearly];
  if (!allowed.includes(productId)) {
    throw new PlayVerificationError("That product is not sold in this app.", "PRODUCT_MISMATCH");
  }
  const verified = await verifyPlaySubscription(c.env, { productId, purchaseToken, productIds: allowed });
  const tokenHash = await sha256Hex(purchaseToken);
  const tokenTail = purchaseToken.slice(-6);

  const existing = await c.env.DB.prepare(
    "SELECT user_id FROM subscriptions WHERE purchase_token_hash = ? LIMIT 1",
  ).bind(tokenHash).first<{ user_id: string }>();
  if (existing && existing.user_id !== userId) {
    throw new PlayVerificationError(
      "This Google Play purchase is already linked to a different Interview Arena account.",
      "PURCHASE_ALREADY_LINKED",
    );
  }

  if (verified.entitled || verified.status === "cancelled") {
    await applyVerifiedPurchase(c.env, userId, verified, tokenHash, tokenTail);
  }
  await c.env.DB.prepare(
    "INSERT OR IGNORE INTO payment_events (id, provider, provider_event_id, event_type, processing_status, payload_summary, received_at) VALUES (?, 'google_play', ?, 'purchase.verified', ?, ?, ?)",
  ).bind(
    crypto.randomUUID(), `${tokenHash.slice(0, 24)}:${verified.orderId ?? "no-order"}:${verified.expiryTime ?? ""}`,
    verified.entitled ? "processed" : "ignored",
    JSON.stringify({ productId: verified.productId, status: verified.status, source: verified.source }),
    nowIso(),
  ).run();
  return verified;
}

function playErrorResponse(c: AppContext, error: unknown) {
  if (error instanceof PlayVerificationError) {
    const status = error.code === "PURCHASE_ALREADY_LINKED" ? 409
      : error.code === "VERIFICATION_NOT_CONFIGURED" ? 503
        : 400;
    return c.json({ error: error.message, code: error.code }, status as 400 | 409 | 503);
  }
  console.error("Play verification failed", error);
  return c.json({
    error: "Google Play could not confirm the purchase right now. Nothing was changed — try again in a moment.",
    code: "VERIFICATION_UNAVAILABLE",
  }, 502);
}

billingRoutes.get("/", requireAuth, async (c) => {
  const user = c.get("user");
  const products = await loadProducts(c);
  const monthly = await getConfigNumber(c.env.DB, "plan.pro_price_inr", 250);
  const yearly = await getConfigNumber(c.env.DB, "plan.pro_yearly_price_inr", 1999);
  const intro = await getConfigNumber(c.env.DB, "plan.pro_intro_price_inr", 0);
  const introMonths = Number(await getConfigNumber(c.env.DB, "play.intro_offer_months", 0));
  // Arena Pro is ₹250/month recurring. An introductory offer is only surfaced when
  // it is explicitly configured AND actually cheaper than the regular price, so the
  // app never advertises a first-month deal that Play Console does not also offer.
  const hasIntro = intro > 0 && introMonths > 0 && intro < monthly;
  const sub = await getSubscription(c.env.DB, user.id);
  const everSubscribed = await c.env.DB.prepare(
    "SELECT 1 AS found FROM subscriptions WHERE user_id = ? AND plan_id = 'pro' LIMIT 1",
  ).bind(user.id).first<{ found: number }>();
  const entitlement = entitlementPayload(sub);
  const billingReady = playConfigured(c.env) || fakeVerifierEnabled(c.env);

  return c.json({
    plans: [
      {
        id: "monthly",
        productId: products.monthly,
        name: "Arena Pro monthly",
        priceInr: monthly,
        interval: "month",
        introPriceInr: hasIntro ? intro : null,
        introMonths: hasIntro ? introMonths : 0,
        introEligible: hasIntro && !everSubscribed,
        note: "Renews every month in Google Play. Cancel any time.",
      },
      {
        id: "yearly",
        productId: products.yearly,
        name: "Arena Pro yearly",
        priceInr: yearly,
        interval: "year",
        pricePerMonthInr: Math.round(yearly / 12),
        introPriceInr: null,
        introMonths: 0,
        introEligible: false,
        note: "Billed once a year. Works out to about ₹167 per month.",
      },
    ],
    packageName: products.packageName,
    entitlement,
    subscription: entitlement,
    verificationConfigured: billingReady,
    storePricing: {
      note: "Google Play shows the final localised price, taxes and any introductory offer you are eligible for. The amounts here are the configured list prices, not a quote.",
    },
    // Live payment collection depends on Play Console products plus the service
    // account secret; until both exist this stays false and the app must not
    // promise a purchase will complete.
    paymentsLive: playConfigured(c.env) && c.env.ENVIRONMENT === "production",
  });
});

billingRoutes.get("/entitlement", requireAuth, async (c) => {
  const user = c.get("user");
  const entitlement = entitlementPayload(await getSubscription(c.env.DB, user.id));
  return c.json({ entitlement });
});

const verifySchema = z.object({
  productId: z.string().trim().min(1).max(120),
  purchaseToken: z.string().trim().min(4).max(4000),
}).strict();

billingRoutes.post("/verify", requireAuth, async (c) => {
  const user = c.get("user");
  const parsed = verifySchema.safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) {
    return c.json({ error: "Send the Play product id and purchase token.", code: "INVALID_INPUT" }, 400);
  }
  try {
    const verified = await verifyAndApply(c, user.id, parsed.data.productId, parsed.data.purchaseToken);
    const entitlement = entitlementPayload(await getSubscription(c.env.DB, user.id));
    await writeAudit(c.env, user.id, "billing.purchase_verified", "subscription", null, {
      productId: verified.productId, status: verified.status, entitled: verified.entitled,
    });
    return c.json({
      entitlement,
      verified: {
        productId: verified.productId,
        status: verified.status,
        expiryTime: verified.expiryTime,
        orderId: verified.orderId,
        autoRenewing: verified.autoRenewing,
      },
      // A pending purchase (e.g. cash payment awaiting approval) is a success for
      // Play but not an entitlement; say so instead of unlocking early.
      message: verified.entitled
        ? "Subscription verified. Arena Pro is now active."
        : verified.status === "pending"
          ? "Google Play is still processing this payment. Pro unlocks once it completes."
          : "Google Play reports this subscription is not active, so nothing was unlocked.",
    });
  } catch (error) {
    return playErrorResponse(c, error);
  }
});

const restoreSchema = z.object({
  purchases: z.array(z.object({
    productId: z.string().trim().min(1).max(120),
    purchaseToken: z.string().trim().min(4).max(4000),
  })).min(1).max(10),
}).strict();

billingRoutes.post("/restore", requireAuth, async (c) => {
  const user = c.get("user");
  const parsed = restoreSchema.safeParse(await c.req.json().catch(() => null));
  if (!parsed.success) {
    return c.json({ error: "Send the purchases reported by Google Play.", code: "INVALID_INPUT" }, 400);
  }
  const results: Array<{ productId: string; outcome: string; code?: string }> = [];
  for (const purchase of parsed.data.purchases) {
    try {
      const verified = await verifyAndApply(c, user.id, purchase.productId, purchase.purchaseToken);
      results.push({ productId: verified.productId, outcome: verified.entitled ? "restored" : verified.status });
    } catch (error) {
      if (error instanceof PlayVerificationError) {
        // A purchase that belongs to somebody else must not block restoring the rest.
        results.push({ productId: purchase.productId, outcome: "skipped", code: error.code });
        continue;
      }
      return playErrorResponse(c, error);
    }
  }
  const entitlement = entitlementPayload(await getSubscription(c.env.DB, user.id));
  await writeAudit(c.env, user.id, "billing.restore_attempted", "subscription", null, { results });
  return c.json({
    entitlement,
    results,
    message: entitlement.premium
      ? "Your Arena Pro subscription was restored."
      : "Google Play did not report an active subscription for this account.",
  });
});

/**
 * Google Play Real-time Developer Notifications.
 *
 * Pub/Sub push delivers { message: { data: base64(JSON), messageId } }. Every
 * event is re-verified against the Play Developer API before it can change an
 * entitlement, so a forged or replayed message cannot unlock anything; the
 * messageId is recorded so duplicates are ignored.
 */
billingRoutes.post("/rtdn", async (c) => {
  const secret = c.env.RTDN_SHARED_SECRET?.trim();
  if (!secret) {
    return c.json({ error: "Developer notifications are not configured.", code: "RTDN_NOT_CONFIGURED" }, 503);
  }
  const provided = c.req.header("x-rtdn-secret") ?? new URL(c.req.url).searchParams.get("secret") ?? "";
  if (!(await secretMatches(secret, provided))) {
    return c.json({ error: "Unauthorized.", code: "UNAUTHORIZED" }, 401);
  }
  const body = await c.req.json().catch(() => null) as { message?: { data?: string; messageId?: string } } | null;
  const data = body?.message?.data;
  if (!data) return c.json({ error: "Expected a Pub/Sub push envelope.", code: "INVALID_MESSAGE" }, 400);

  let notification: Record<string, unknown>;
  try {
    notification = JSON.parse(atob(data)) as Record<string, unknown>;
  } catch {
    return c.json({ error: "Message payload is not base64 JSON.", code: "INVALID_MESSAGE" }, 400);
  }
  const sub = (notification.subscriptionNotification ?? {}) as {
    purchaseToken?: string; subscriptionId?: string; notificationType?: number;
  };
  const voided = (notification.voidedPurchaseNotification ?? {}) as { purchaseToken?: string };
  const purchaseToken = sub.purchaseToken ?? voided.purchaseToken;
  const eventId = body?.message?.messageId ?? (await sha256Hex(JSON.stringify(notification))).slice(0, 40);

  if (!purchaseToken) return c.json({ error: "Notification has no purchase token.", code: "INVALID_MESSAGE" }, 400);

  const inserted = await c.env.DB.prepare(
    "INSERT OR IGNORE INTO payment_events (id, provider, provider_event_id, event_type, processing_status, payload_summary, received_at) VALUES (?, 'google_play', ?, ?, 'received', ?, ?)",
  ).bind(
    crypto.randomUUID(), eventId,
    sub.notificationType ? `rtdn.${sub.notificationType}` : "rtdn.voided",
    JSON.stringify({ productId: sub.subscriptionId ?? null, voided: Boolean(voided.purchaseToken) }),
    nowIso(),
  ).run();
  if ((inserted.meta?.changes ?? 0) === 0) {
    return c.json({ ok: true, duplicate: true });
  }

  const tokenHash = await sha256Hex(purchaseToken);
  const row = await c.env.DB.prepare(
    "SELECT user_id FROM subscriptions WHERE purchase_token_hash = ? LIMIT 1",
  ).bind(tokenHash).first<{ user_id: string }>();
  if (!row) {
    await c.env.DB.prepare("UPDATE payment_events SET processing_status = 'ignored' WHERE provider_event_id = ?")
      .bind(eventId).run();
    return c.json({ ok: true, ignored: "unknown purchase token" });
  }

  try {
    if (voided.purchaseToken) {
      // A refund or chargeback revokes access immediately.
      await c.env.DB.prepare(
        "UPDATE subscriptions SET status = 'expired', auto_renewing = 0, cancel_at_period_end = 0, current_period_end = ?, updated_at = ?, last_verified_at = ? WHERE purchase_token_hash = ?",
      ).bind(nowIso(), nowIso(), nowIso(), tokenHash).run();
    } else {
      const products = await loadProducts(c);
      const verified = await verifyPlaySubscription(c.env, {
        productId: sub.subscriptionId ?? products.monthly,
        purchaseToken,
        productIds: [products.monthly, products.yearly],
      });
      await applyVerifiedPurchase(c.env, row.user_id, verified, tokenHash, purchaseToken.slice(-6));
    }
    await c.env.DB.prepare("UPDATE payment_events SET processing_status = 'processed' WHERE provider_event_id = ?")
      .bind(eventId).run();
    return c.json({ ok: true });
  } catch (error) {
    await c.env.DB.prepare("UPDATE payment_events SET processing_status = 'failed' WHERE provider_event_id = ?")
      .bind(eventId).run();
    // A 5xx makes Pub/Sub retry; verification failures are worth retrying later.
    console.error("RTDN processing failed", error);
    return c.json({ error: "Could not process the notification.", code: "RTDN_PROCESSING_FAILED" }, 502);
  }
});

billingRoutes.get("/history", requireAuth, async (c) => {
  const user = c.get("user");
  const sub = await getSubscription(c.env.DB, user.id);
  return c.json({
    history: sub
      ? [{
        plan: sub.plan_id, productId: sub.product_id, status: sub.status, provider: sub.provider,
        currentPeriodStart: sub.current_period_start, currentPeriodEnd: sub.current_period_end,
        autoRenewing: Boolean(sub.auto_renewing), lastVerifiedAt: sub.last_verified_at,
      }]
      : [],
    manageUrl: `https://play.google.com/store/account/subscriptions?package=${encodeURIComponent(playPackageName(c.env))}`,
  });
});

billingRoutes.post("/cancel", requireAuth, async (c) => {
  // Google Play owns subscription lifecycle: the user cancels in Play, and the
  // cancellation arrives here as a developer notification. Mutating the local row
  // would show the wrong state the next time Google is asked.
  const products = await loadProducts(c);
  return c.json({
    error: "Subscriptions are managed by Google Play. Cancel or change your plan in the Play Store and access continues until the paid period ends.",
    code: "CANCEL_IN_PLAY_STORE",
    manageUrl: `https://play.google.com/store/account/subscriptions?package=${encodeURIComponent(products.packageName)}`,
  }, 409);
});
