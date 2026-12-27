/**
 * Google Play Billing bridge (expo-iap) plus the small server calls it needs.
 *
 * The app never decides entitlement: a purchase is only "done" once the Worker has
 * verified the Play token with the Google Play Developer API. Until then the local
 * transaction is deliberately left unacknowledged, so Play refunds it if the server
 * cannot confirm it.
 */
import {
  deepLinkToSubscriptions, endConnection, fetchProducts, finishTransaction, getAvailablePurchases,
  initConnection, purchaseErrorListener, purchaseUpdatedListener, requestPurchase,
} from "expo-iap";
import { api } from "./api";
import type { BillingEntitlement, BillingState, BillingPlanOffer } from "./types";

export async function getBillingState(): Promise<BillingState> {
  return api.request<BillingState>("/billing");
}

export async function fetchEntitlement(): Promise<BillingEntitlement> {
  const result = await api.request<{ entitlement: BillingEntitlement }>("/billing/entitlement");
  return result.entitlement;
}

export interface PlayOffer {
  productId: string;
  offerToken: string;
  displayPrice: string;
  basePlanId: string | null;
  offerId: string | null;
}

/** Why the catalog could not be fully read — drives the UI's state messaging. */
export type PlayCatalogStatus =
  | "ok" // every requested product returned a purchasable offer
  | "no_products" // Play returned none/some of the expected products
  | "no_offers" // products exist but no purchasable base plan/offer came back
  | "store_unavailable" // Play Billing did not answer (no Play Store / needs update)
  | "error"; // any other failure

export interface PlayCatalog {
  offers: Record<string, PlayOffer>;
  /** Human-readable reason the store could not be read, or null when status is "ok". */
  error: string | null;
  status: PlayCatalogStatus;
  /** Requested product ids for which Play returned no purchasable offer. */
  missing: string[];
}

function playErrorMessage(error: unknown): string {
  const code = (error as { code?: string } | null)?.code;
  switch (code) {
    case "E_USER_CANCELLED": return "Purchase cancelled. Nothing was charged.";
    case "E_ALREADY_OWNED": return "This Google account already owns an Interview Arena subscription. Use Restore purchases.";
    case "E_ITEM_UNAVAILABLE": return "Google Play has no subscription available to buy for this account right now.";
    case "E_NETWORK_ERROR": return "The Play Store could not be reached. Check your connection and try again.";
    case "E_SERVICE_DISCONNECTED": return "Google Play Billing is unavailable on this device. Update the Play Store app and try again.";
    default:
      return (error as { message?: string } | null)?.message ?? "Google Play could not complete the purchase.";
  }
}

export { playErrorMessage };

/**
 * Reads the subscription products from Play so the UI can show the real localised
 * price and offer eligibility instead of the list price.
 *
 * The diagnosis matters: "no purchasable offer" can mean the products were never
 * published, the base plan is missing, or there is no Play Store at all. Each case
 * gets its own status and message so the screen can tell the user what to fix.
 */
export async function loadPlayCatalog(productIds: string[]): Promise<PlayCatalog> {
  type RawProduct = {
    id: string;
    subscriptionOffers?: Array<{
      offerToken?: string | null;
      displayPrice?: string;
      basePlanIdAndroid?: string | null;
      id?: string;
    }>;
  };

  let products: RawProduct[] = [];
  try {
    await initConnection().catch(() => { /* the SDK reconnects on first request */ });
    const result = await fetchProducts({ skus: productIds, type: "subs" });
    products = (result ?? []) as unknown as RawProduct[];
  } catch (error) {
    const raw = playErrorMessage(error);
    // "Failed to query product" / "billing unavailable" is what the SDK reports on a
    // device without the Play Store, or before the products are published.
    const storeMissing = /query product|not available|service disconnected|billing unavailable|feature not supported/i.test(raw);
    return {
      offers: {},
      missing: productIds,
      status: storeMissing ? "store_unavailable" : "error",
      error: storeMissing
        ? "Google Play Billing is unavailable on this device. Purchases need a real phone with the Google Play Store — an emulator without it, or an out-of-date Play Store, cannot query or complete subscriptions."
        : raw,
    };
  }

  const offers: Record<string, PlayOffer> = {};
  const returnedIds = new Set<string>();
  for (const subscription of products) {
    returnedIds.add(subscription.id);
    // Android subscription products carry the base plans/offers; the first offer is
    // the standard base plan, which is what a new subscriber should see.
    const offer = subscription.subscriptionOffers?.find((item) => item.offerToken);
    if (!offer?.offerToken) continue;
    offers[subscription.id] = {
      productId: subscription.id,
      offerToken: offer.offerToken,
      displayPrice: offer.displayPrice ?? "",
      basePlanId: offer.basePlanIdAndroid ?? null,
      offerId: offer.id ?? null,
    };
  }

  const missing = productIds.filter((id) => !offers[id]);
  if (!missing.length) return { offers, error: null, status: "ok", missing };

  // Split the missing products: not returned at all vs returned with no offer.
  const notReturned = missing.filter((id) => !returnedIds.has(id));
  const returnedNoOffer = missing.filter((id) => returnedIds.has(id));
  const parts: string[] = [];
  if (notReturned.length) {
    parts.push(
      `${notReturned.length} of ${productIds.length} product(s) were not returned by Google Play at all — they may not be created/published in Play Console, the installed app id may not match the Play listing, or this Google account cannot see them.`,
    );
  }
  if (returnedNoOffer.length) {
    parts.push(
      `${returnedNoOffer.length} product(s) were returned but had no purchasable offer — the base plan may be missing, deactivated, or have no offer/price for this account and region.`,
    );
  }
  return {
    offers,
    missing,
    status: notReturned.length ? "no_products" : "no_offers",
    error: parts.join(" "),
  };
}

export interface PlayPurchaseResult {
  productId: string;
  purchaseToken: string;
  /** Present so the caller can acknowledge/finish the transaction. */
  transactionId: string;
  raw: unknown;
}

/**
 * Starts a Play purchase and resolves once Google reports a completed transaction.
 * `requestPurchase` is event based, so the result is read from the purchase
 * listeners; the promise it returns is not the outcome.
 */
export function purchaseSubscription(productId: string, offerToken: string, timeoutMs = 180_000): Promise<PlayPurchaseResult> {
  return new Promise<PlayPurchaseResult>((resolve, reject) => {
    let settled = false;
    const finish = (fn: () => void) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      try { updated.remove(); } catch { /* listener already gone */ }
      try { failed.remove(); } catch { /* listener already gone */ }
      fn();
    };
    const timer = setTimeout(() => finish(() => reject(new Error("Google Play did not answer. No charge was confirmed."))), timeoutMs);

    const updated = purchaseUpdatedListener((purchase) => {
      const record = purchase as unknown as { productId?: string; purchaseToken?: string | null; transactionId?: string };
      if (!record.purchaseToken) return;
      finish(() => resolve({
        productId: record.productId ?? productId,
        purchaseToken: String(record.purchaseToken),
        transactionId: record.transactionId ?? "",
        raw: purchase,
      }));
    });

    const failed = purchaseErrorListener((error) => {
      finish(() => reject(new Error(playErrorMessage(error))));
    });

    void requestPurchase({
      request: {
        google: { skus: [productId], subscriptionOffers: [{ sku: productId, offerToken }] },
        apple: { sku: productId },
      },
      type: "subs",
    }).catch((error: unknown) => finish(() => reject(new Error(playErrorMessage(error)))));
  });
}

/** Sends the token to the Worker, which verifies it with Google before granting Pro. */
export async function verifyPlayPurchase(productId: string, purchaseToken: string): Promise<{
  entitlement: BillingEntitlement;
  message: string;
}> {
  const result = await api.request<{ entitlement: BillingEntitlement; message?: string }>("/billing/verify", {
    method: "POST",
    body: { productId, purchaseToken },
  });
  return { entitlement: result.entitlement, message: result.message ?? "" };
}

/** Acknowledges the Play transaction after the server accepted it. */
export async function acknowledgePurchase(raw: unknown): Promise<void> {
  try {
    await finishTransaction({ purchase: raw as never, isConsumable: false });
  } catch {
    // Play retries unacknowledged purchases; the server side is already correct.
  }
}

/**
 * Restores subscriptions the Play account already owns. Google returns owned
 * purchases; the Worker re-verifies every token, so a stale local record cannot
 * unlock anything.
 */
export async function restorePurchases(): Promise<{ entitlement: BillingEntitlement; message: string }> {
  await restoreConnection();
  const purchases = await getAvailablePurchases();
  const candidates = (purchases ?? [])
    .map((purchase) => purchase as unknown as { productId?: string; purchaseToken?: string | null })
    .filter((purchase) => purchase.productId && purchase.purchaseToken)
    .map((purchase) => ({ productId: String(purchase.productId), purchaseToken: String(purchase.purchaseToken) }));

  if (!candidates.length) {
    const entitlement = await fetchEntitlement();
    return {
      entitlement,
      message: "Google Play did not report any subscription for this account.",
    };
  }
  const result = await api.request<{ entitlement: BillingEntitlement; message?: string }>("/billing/restore", {
    method: "POST",
    body: { purchases: candidates.slice(0, 10) },
  });
  return { entitlement: result.entitlement, message: result.message ?? "" };
}

async function restoreConnection(): Promise<void> {
  // expo-iap connects lazily; a failed connection surfaces as "store unavailable".
  await initConnection().catch(() => { /* reported by getAvailablePurchases */ });
}

/** Opens Google Play's subscription screen so the user can cancel or change plans. */
export async function openPlaySubscriptions(): Promise<void> {
  try {
    await deepLinkToSubscriptions({});
  } catch {
    await endConnection().catch(() => { /* nothing to close */ });
  }
}

export function planLabel(plan: BillingPlanOffer): string {
  return plan.interval === "year" ? "per year" : "per month";
}
