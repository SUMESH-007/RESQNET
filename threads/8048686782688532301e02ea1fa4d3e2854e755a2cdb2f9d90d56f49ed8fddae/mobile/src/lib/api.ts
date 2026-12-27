import { createApiClient } from "./api-core";
import { tokenStorage } from "./token-store";

/**
 * Base URL of the existing Cloudflare Worker API.
 *
 * 10.0.2.2 is the Android emulator's alias for the host machine, so the default
 * works with `npm run worker:dev` on the development computer. Set
 * EXPO_PUBLIC_API_URL for a physical device (LAN IP) or production.
 */
export const API_BASE_URL = (process.env.EXPO_PUBLIC_API_URL ?? "http://10.0.2.2:8787").replace(/\/$/, "");

let subscriptionRequiredHandler: (() => void) | null = null;

/** Registered by AuthProvider so a 402 downgrades the local state to "paywall". */
export function setSubscriptionRequiredHandler(handler: (() => void) | null) {
  subscriptionRequiredHandler = handler;
}

export const api = createApiClient({
  baseUrl: API_BASE_URL,
  storage: tokenStorage,
  onSubscriptionRequired: () => subscriptionRequiredHandler?.(),
});

export { ApiError, errorMessage } from "./api-core";
export type { StoredTokens } from "./api-core";
